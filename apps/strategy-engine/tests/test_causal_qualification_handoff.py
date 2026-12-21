"""Regenerate the causal qualification and signal fixtures for Java paper replay."""

import argparse
import hashlib
import json
from datetime import UTC, datetime, timedelta
from decimal import Decimal
from pathlib import Path
from uuid import NAMESPACE_URL, uuid5

from test_high_signal_backtest import positive_control_datasets, session_prices
from test_phase14 import tariff

from strategy_engine.backtest.dataset import NSE, digest, instant_text
from strategy_engine.phase14.engine import FIVE, Candle, Series, Session, Settings
from strategy_engine.phase1415.execution import EXECUTION_VERSION, execute
from strategy_engine.phase1415.hardening import bind_result, family_binding, frozen_policy
from strategy_engine.phase1415.research import Dataset, evaluate
from strategy_engine.phase1415.strategies import entry_signal, registry
from strategy_engine.phase1417.paper import Risk
from strategy_engine.phase1417.qualification import row, software_hash
from strategy_engine.phase1460b.causal import ROUTE_VERSION
from strategy_engine.phase1460f.signals import export_fixture_signal, synthetic_instrument

FIXTURE = "synthetic-causal-qualification-control.v1"
FIXTURE_PATH = (
    Path(__file__).resolve().parents[3]
    / "contracts/fixtures/v1/paper-causal-qualification.synthetic.json"
)
WINDOW_END = datetime(2026, 11, 26, tzinfo=NSE).astimezone(UTC)
SIGNAL_FIXTURE_PATH = FIXTURE_PATH.with_name("paper-signal.causal-qualification.synthetic.json")


def monday_control(dataset: Dataset) -> Dataset:
    base = dataset.series
    sessions = tuple(
        session for session in base.sessions if session.start.astimezone(NSE).weekday() == 0
    )
    open_days = {session.start.astimezone(NSE).date() for session in sessions}
    extra_closed = {session.start.astimezone(NSE).date() for session in base.sessions} - open_days
    bars = tuple(bar for bar in base.bars if bar.start.astimezone(NSE).date() in open_days)
    series = Series.model_validate(
        {
            **base.model_dump(exclude={"sessions", "bars"}),
            "symbol": "TCS",
            "instrument_token": "990002",
            "source": FIXTURE,
            "source_hash": digest("\n".join(bar.model_dump_json() for bar in bars)),
            "master_hash": digest(f"{FIXTURE}:TCS"),
            "calendar_hash": digest("\n".join(session.model_dump_json() for session in sessions)),
            "sessions": sessions,
            "bars": bars,
            "non_trading_days": tuple(sorted(set(base.non_trading_days) | extra_closed)),
        }
    )
    return Dataset.model_validate(
        {
            **dataset.model_dump(exclude={"series"}),
            "series": series,
            "dataset_sha256": digest(series.model_dump_json()),
            "calendar_version": FIXTURE,
            "calendar_source": "FABRICATED_MONDAY_SESSIONS",
        }
    )


def causal_qualification_fixture() -> dict[str, object]:
    settings, costs, policy = Settings(), tariff(), frozen_policy()
    family = family_binding(WINDOW_END, settings, costs, policy)
    definition = next(item for item in registry() if item.identifier == "S06")
    datasets = tuple(positive_control_datasets(family))
    run_id = digest(FIXTURE + family.run_id)
    risk_hash, fingerprint = Risk(fixture_only=True).fingerprint, software_hash()
    results = []
    for passing in (True, False):
        for window, positive in datasets:
            dataset = positive if passing else monday_control(positive)
            symbol = dataset.series.symbol
            result = bind_result(
                evaluate(symbol, definition, window, dataset, settings, costs, policy), family
            )
            execution = execute(dataset.series, definition, settings, costs)
            assert execution.input_hash == dataset.dataset_sha256
            assert execution.trades == result.trades
            proof = row(result, family, dataset, run_id, risk_hash, settings.capital, fingerprint)
            numerical_gate = proof.numerical_gate()
            assert result.synthetic is True and result.data_status == "SYNTHETIC"
            assert not result.qualified and proof.status == "INSUFFICIENT_EVIDENCE"
            assert numerical_gate is passing, (symbol, window.months, result.reasons)
            qualification = result.qualification
            assert qualification is not None
            if not passing:
                assert "INSUFFICIENT_OOS_TRADES" in result.reasons
            results.append(
                {
                    "symbol": symbol,
                    "strategy": result.strategy_id,
                    "strategy_version": result.strategy_version,
                    "strategy_hash": result.strategy_hash,
                    "months": window.months,
                    "period_start": instant_text(window.start),
                    "period_end": instant_text(window.end),
                    "holdout_start": instant_text(window.holdout_start),
                    "fold_boundaries": [instant_text(boundary) for boundary in window.folds],
                    "dataset_hash": result.dataset_hash,
                    "result_hash": digest(result.model_dump_json()),
                    "synthetic": result.synthetic,
                    "data_status": result.data_status,
                    "qualified": result.qualified,
                    "reasons": list(result.reasons),
                    "numerical_gate": numerical_gate,
                    "holdout": qualification.out_of_sample.model_dump(mode="json"),
                    "folds": [fold.model_dump(mode="json") for fold in qualification.folds],
                    "adjusted_wilson_lower": str(qualification.adjusted_wilson_lower),
                    "marked_drawdown": str(execution.marked_drawdown),
                    "cost_model": costs.version,
                    "slippage_bps": str(settings.slippage_bps),
                }
            )
    return {
        "fixture": FIXTURE,
        "policy_hash": family.policy_hash,
        "universe_hash": family.universe_hash,
        "family_size": family.hypotheses,
        "route_version": ROUTE_VERSION,
        "execution_version": EXECUTION_VERSION,
        "results": results,
    }


def test_causal_research_aggregates_reproduce_java_fixture() -> None:
    assert causal_qualification_fixture() == json.loads(FIXTURE_PATH.read_text(encoding="utf-8"))


def causal_signal_fixture(fingerprints: dict[tuple[str, int], str]) -> dict[str, object]:
    start = datetime(2026, 11, 27, 3, 45, tzinfo=UTC)
    prices = session_prices()
    end = start + len(prices) * FIVE
    bars = tuple(
        Candle(
            start=start + index * FIVE,
            open=price,
            close=price,
            high=price + Decimal("0.05") if index < 3 else price * Decimal("1.03"),
            low=price - Decimal("0.05"),
            volume=10_000,
            open_interest=None,
        )
        for index, price in enumerate(prices)
    )
    definition = next(item for item in registry() if item.identifier == "S06")
    decision_bar = next(
        bar for index, bar in enumerate(bars[:-1], 1) if entry_signal(bars[:index], definition)
    )
    signals = []
    for months in (6, 12):
        for symbol, token in (("INFY", "990001"), ("TCS", "990002")):
            series = Series(
                symbol=symbol,
                instrument_token=token,
                source="synthetic-causal-qualification-signal",
                synthetic=True,
                source_hash=digest("\n".join(bar.model_dump_json() for bar in bars)),
                master_hash=digest(f"{FIXTURE}:{symbol}"),
                calendar_hash=digest(instant_text(start)),
                as_of=end,
                from_inclusive=start,
                to_exclusive=end,
                corporate_actions_reviewed=True,
                sessions=(Session(start=start, end=end),),
                bars=bars,
            )
            fixture_id = f"{FIXTURE}:signal:{symbol}:{months}"
            envelope = export_fixture_signal(
                series,
                definition.identifier,
                account_id="f1460f00-0000-4000-8000-000000000001",
                scenario="signal-workflow-fixture",
                signal_id=str(uuid5(NAMESPACE_URL, f"{fixture_id}:signal")),
                event_id=str(uuid5(NAMESPACE_URL, f"{fixture_id}:event")),
                quantity=1,
                now=decision_bar.end,
                expires_at=decision_bar.end + timedelta(seconds=5),
                cash_bound=decision_bar.close * Decimal("1.005") + Decimal(1),
                history_months=months,
                qualification_fingerprint=fingerprints[symbol, months],
            )
            assert envelope is not None
            signals.append(envelope)
    return {
        "qualification_capture_sha256": hashlib.sha256(FIXTURE_PATH.read_bytes()).hexdigest(),
        "signals": signals,
    }


def export_causal_signal_fixture() -> dict[str, object]:
    fixture = json.loads(SIGNAL_FIXTURE_PATH.read_text(encoding="utf-8"))
    # The Java replay independently projects the backtester metrics and checks each fingerprint.
    symbols = {synthetic_instrument(symbol): symbol for symbol in ("INFY", "TCS")}
    fingerprints = {
        (
            symbols[envelope["signal_event"]["payload"]["instrument_id"]],
            envelope["research"]["history_window_months"],
        ): envelope["qualification_fingerprint"]
        for envelope in fixture["signals"]
    }
    return causal_signal_fixture(fingerprints)


def test_causal_signal_fixture_matches_actual_exporter_output() -> None:
    reviewed = json.loads(SIGNAL_FIXTURE_PATH.read_text(encoding="utf-8"))
    assert export_causal_signal_fixture() == reviewed


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Export synthetic signals for Java PAPER replay.")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    signals = export_causal_signal_fixture()
    with args.output.open("x", encoding="utf-8", newline="\n") as output:
        json.dump(signals, output, separators=(",", ":"))
        output.write("\n")
