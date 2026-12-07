"""Regenerate the aggregate fixture consumed by the Java synthetic paper replay."""

import json
from datetime import UTC, datetime
from pathlib import Path

from test_high_signal_backtest import positive_control_datasets
from test_phase14 import tariff

from strategy_engine.backtest.dataset import NSE, digest, instant_text
from strategy_engine.phase14.engine import Series, Settings
from strategy_engine.phase1415.execution import EXECUTION_VERSION, execute
from strategy_engine.phase1415.hardening import bind_result, family_binding, frozen_policy
from strategy_engine.phase1415.research import Dataset, evaluate
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1417.paper import Risk
from strategy_engine.phase1417.qualification import row, software_hash
from strategy_engine.phase1460b.causal import ROUTE_VERSION

FIXTURE = "synthetic-causal-qualification-control.v1"
FIXTURE_PATH = (
    Path(__file__).resolve().parents[3]
    / "contracts/fixtures/v1/paper-causal-qualification.synthetic.json"
)
WINDOW_END = datetime(2026, 11, 26, tzinfo=NSE).astimezone(UTC)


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
