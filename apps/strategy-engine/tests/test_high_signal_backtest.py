"""End-to-end numerical qualification positive control on fabricated OHLCV."""

import json
from collections.abc import Callable, Iterator
from datetime import UTC, datetime, time, timedelta
from decimal import Decimal

from test_phase14 import tariff

from strategy_engine.backtest.dataset import NSE, digest
from strategy_engine.phase14.engine import FIVE, Candle, Series, Session, Settings
from strategy_engine.phase1415.hardening import (
    FamilyBinding,
    bind_result,
    family_binding,
    frozen_policy,
)
from strategy_engine.phase1415.research import Dataset, ResearchWindow, evaluate
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1417.paper import Risk
from strategy_engine.phase1417.qualification import row, software_hash
from strategy_engine.phase1460b.historical_runner import WINDOW_END

D = Decimal
FIXTURE = "SYNTHETIC_HIGH_SIGNAL_POSITIVE_CONTROL_V1"
SYMBOL = "INFY"
BARS_PER_SESSION = 75


def session_prices() -> tuple[Decimal, ...]:
    """Steepening selloffs and four rebounds exercise the frozen indicators."""
    levels = [D(100)] * 3
    for rebound_index, trough, rebound in (
        (24, 71, 116),
        (41, 49, 131),
        (57, 34, 108),
        (72, 26, 134),
    ):
        previous = levels[-1]
        span = rebound_index - len(levels)
        levels.extend(
            (previous + (D(trough) - previous) * D(i**3) / span**3).quantize(D("0.01"))
            for i in range(1, span + 1)
        )
        levels.append(D(rebound))
    return tuple(levels + [levels[-1]] * (BARS_PER_SESSION - len(levels)))


def positive_control_datasets(
    family: FamilyBinding,
) -> Iterator[tuple[ResearchWindow, Dataset]]:
    longest = family.windows[-1]
    first = longest.start.astimezone(NSE).date()
    days = tuple(first + timedelta(days=i) for i in range((longest.end - longest.start).days))
    sessions = []
    candles = []
    prices = session_prices()
    for day in days:
        if day.weekday() >= 5:
            continue
        at = datetime.combine(day, time(9, 15), NSE).astimezone(UTC)
        sessions.append(Session(start=at, end=at + BARS_PER_SESSION * FIVE))
        offset = D(day.toordinal() % 7 - 3)
        for i, level in enumerate(prices):
            price = level + offset
            candles.append(
                Candle(
                    start=at + i * FIVE,
                    open=price,
                    close=price,
                    high=price + D("0.05") if i < 3 else price * D("1.03"),
                    # One fabricated weekday lets both barriers touch to exercise stop-first.
                    low=price * D("0.97") if i >= 3 and day.weekday() == 2 else price - D("0.05"),
                    volume=10_000,
                    open_interest=None,
                )
            )

    for window in family.windows:
        active = tuple(s for s in sessions if window.start <= s.start < window.end)
        bars = tuple(b for b in candles if window.start <= b.start < window.end)
        closed = tuple(
            day for day in days if day >= window.start.astimezone(NSE).date() and day.weekday() >= 5
        )
        series = Series(
            symbol=SYMBOL,
            instrument_token="990001",
            source=FIXTURE,
            synthetic=True,
            source_hash=digest("\n".join(bar.model_dump_json() for bar in bars)),
            master_hash=digest(f"{FIXTURE}:{SYMBOL}"),
            calendar_hash=digest("\n".join(s.model_dump_json() for s in active)),
            as_of=window.end,
            from_inclusive=window.start,
            to_exclusive=window.end,
            corporate_actions_reviewed=True,
            sessions=active,
            non_trading_days=closed,
            bars=bars,
        )
        yield (
            window,
            Dataset(
                series=series,
                dataset_sha256=digest(series.model_dump_json()),
                acquired_at=window.end,
                calendar_version=FIXTURE,
                calendar_source="FABRICATED_WEEKDAYS",
                calendar_verified=True,
                corporate_action_evidence="SYNTHETIC_NO_ACTIONS",
                missing_sessions=0,
                duplicate_candles=0,
                out_of_order=0,
                quarantined=False,
                mapping_verified=True,
            ),
        )


def test_high_signal_backtest_passes_numerical_gates_in_both_windows(
    record_property: Callable[[str, object], None],
) -> None:
    settings, costs, policy = Settings(), tariff(), frozen_policy()
    family = family_binding(WINDOW_END, settings, costs, policy)
    definitions = registry()
    datasets = tuple(positive_control_datasets(family))
    (six, short), (twelve, long) = datasets
    assert (six.months, twelve.months) == (6, 12)
    assert (len(short.series.bars), len(long.series.bars)) == (9825, 19575)
    assert short.series.bars == tuple(b for b in long.series.bars if b.start >= six.start)

    run_id = digest(FIXTURE + family.run_id)
    fingerprint = software_hash()
    risk_hash = Risk(fixture_only=True).fingerprint
    aggregates = []
    for window, dataset in datasets:
        assert dataset.series.quality() == ((), ())
        for definition in definitions:
            result = bind_result(
                evaluate(SYMBOL, definition, window, dataset, settings, costs, policy), family
            )
            proof = row(result, family, dataset, run_id, risk_hash, settings.capital, fingerprint)
            key = (window.months, definition.identifier)
            assert result.reasons == ("SYNTHETIC_NOT_HISTORICAL_PERFORMANCE",), (
                key,
                result.reasons,
                result.qualification,
            )
            assert proof.numerical_gate(), key
            assert result.synthetic and result.data_status == "SYNTHETIC"
            assert not result.qualified and proof.status == "INSUFFICIENT_EVIDENCE"
            qualification = result.qualification
            assert qualification is not None and qualification.qualified
            holdout = qualification.out_of_sample
            assert holdout.wins > 0 and holdout.losses > 0, key
            aggregates.append(
                {
                    "months": window.months,
                    "strategy": definition.identifier,
                    "holdout_trades": holdout.trades,
                    "wins": holdout.wins,
                    "losses": holdout.losses,
                    "win_rate": str(holdout.win_rate),
                    "net": str(holdout.net),
                    "expectancy": str(holdout.expectancy),
                    "realized_drawdown": str(holdout.drawdown),
                    "fold_trade_counts": [fold.trades for fold in qualification.folds],
                    "adjusted_wilson_lower": qualification.adjusted_wilson_lower,
                    "numerical_gates_passed": True,
                    "status": proof.status,
                }
            )

    assert len(aggregates) == 12
    record_property(
        "synthetic_positive_control",
        json.dumps(
            {
                "fixture": FIXTURE,
                "symbol_label": SYMBOL,
                "synthetic": True,
                "genuine_qualifications": 0,
                "family_policy_hash": family.policy_hash,
                "dataset_hashes": {w.months: data.dataset_sha256 for w, data in datasets},
                "rows": aggregates,
            },
            sort_keys=True,
        ),
    )
