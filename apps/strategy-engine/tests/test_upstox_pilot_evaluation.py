"""Verify the private evaluator with fabricated bars and a fixture tariff."""

from datetime import UTC, date, datetime, time, timedelta
from decimal import Decimal
from unittest import TestCase
from unittest.mock import patch

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import NSE
from strategy_engine.phase14.engine import FIVE, Candle, Series, Session, Settings
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1460b.causal import simulate
from strategy_engine.phase1460b.upstox_pilot_evaluation import check_pilot_costs, evaluate_pilot


def _sample() -> Series:
    days = [date(2026, 11, day) for day in range(16, 21)]
    sessions = tuple(
        Session(
            start=datetime.combine(day, time(9, 15), NSE).astimezone(UTC),
            end=datetime.combine(day, time(15, 15), NSE).astimezone(UTC),
        )
        for day in days
    )
    bars = []
    for session in sessions:
        for index in range(72):
            price = Decimal(100 if index < 3 else 103)
            bars.append(
                Candle(
                    start=session.start + index * FIVE,
                    open=price,
                    high=price + Decimal("0.1"),
                    low=price - Decimal("0.1"),
                    close=price,
                    volume=10000,
                    open_interest=None,
                )
            )
    return Series(
        symbol="INFY",
        instrument_token="1594",
        source="UPSTOX_V3_INFY_PILOT",
        synthetic=False,
        source_hash="1" * 64,
        master_hash="2" * 64,
        calendar_hash="3" * 64,
        as_of=sessions[-1].end + timedelta(days=1),
        from_inclusive=sessions[0].start,
        to_exclusive=sessions[-1].end,
        corporate_actions_reviewed=True,
        sessions=sessions,
        bars=tuple(bars),
    )


def _costs() -> IntradayCostSchedule:
    return IntradayCostSchedule(
        version="test-fixture-v1",
        source_version="FABRICATED_TEST_COSTS",
        effective_from=date(2026, 11, 1),
        effective_to=date(2026, 12, 1),
        basis="FIXED_AS_OF",
        as_of=date(2026, 11, 25),
        scope="NSE_CASH_SHARES_RESIDENT_RETAIL_FULL_CASH",
        rounding="EXACT_ACCRUAL_NOT_CONTRACT_NOTE",
        stt_basis="FLAT_ROUND_TRIP_AVERAGE",
        brokerage_rate=Decimal("0.0003"),
        brokerage_cap=Decimal(20),
        stt_rate=Decimal("0.00025"),
        exchange_rate=Decimal("0.00003"),
        ipft_rate=Decimal(0),
        sebi_rate=Decimal("0.000001"),
        gst_rate=Decimal("0.18"),
        stamp_rate=Decimal("0.00003"),
    )


class UpstoxPilotEvaluationTest(TestCase):
    def test_complete_series_runs_all_six_without_emitting_trade_details(self) -> None:
        result = evaluate_pilot(_sample(), _costs())
        self.assertEqual((result["sessions"], result["bar_count"]), (5, 360))
        self.assertFalse(result["genuine_qualification"])
        strategies = result["strategies"]
        self.assertEqual([row["strategy"] for row in strategies], [f"S{i:02}" for i in range(1, 7)])
        self.assertTrue(all(row.keys() == {"strategy", "trades", "wins"} for row in strategies))
        self.assertEqual(strategies[-1]["trades"], 5)
        self.assertEqual(result["cost_basis"], "FIXED_AS_OF")
        self.assertEqual(len(result["cost_sha256"]), 64)

    def test_invalid_scope_grid_or_costs_never_runs_a_strategy(self) -> None:
        series, costs = _sample(), _costs()
        with patch("strategy_engine.phase1460b.upstox_pilot_evaluation.execute") as run:
            for changes in (
                {"symbol": "SBIN"},
                {"synthetic": True},
                {"source": "UNKNOWN"},
                {"corporate_actions_reviewed": False},
                {"sessions": series.sessions[:-1]},
                {"bars": series.bars[1:]},
            ):
                with self.subTest(changes=tuple(changes)), self.assertRaises(ValueError):
                    evaluate_pilot(series.model_copy(update=changes), costs)
            with self.assertRaisesRegex(ValueError, "UPSTOX_PILOT_COST_SNAPSHOT_REQUIRED"):
                evaluate_pilot(series, costs.model_copy(update={"as_of": None}))
            run.assert_not_called()

    def test_cost_snapshot_and_original_synthetic_gate_remain_strict(self) -> None:
        costs = _costs()
        with self.assertRaisesRegex(ValueError, "COST_SCHEDULE_NOT_EFFECTIVE"):
            check_pilot_costs(costs.model_copy(update={"effective_to": costs.as_of}))
        with self.assertRaisesRegex(ValueError, "GENUINE_RESEARCH_NOT_AUTHORIZED"):
            simulate(_sample(), registry()[0], Settings(), costs)
