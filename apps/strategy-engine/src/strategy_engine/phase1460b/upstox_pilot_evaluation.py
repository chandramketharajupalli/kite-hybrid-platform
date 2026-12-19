"""Evaluate the one private INFY pilot with the existing causal executor."""

from datetime import date, time
from typing import Literal, TypedDict

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import NSE, digest
from strategy_engine.phase14.engine import Series, Settings
from strategy_engine.phase1415.execution import execute
from strategy_engine.phase1415.strategies import registry

PILOT_SOURCE = "UPSTOX_V3_INFY_PILOT"
PILOT_DATES = tuple(date(2026, 11, day) for day in range(16, 21))
PILOT_OPEN = time(9, 15)
PILOT_CLOSE = time(15, 15)
_STRATEGY_IDS = tuple(f"S{index:02}" for index in range(1, 7))


class StrategyCount(TypedDict):
    strategy: str
    trades: int
    wins: int


class PilotEvaluation(TypedDict):
    sessions: int
    bar_count: int
    genuine_qualification: Literal[False]
    strategies: list[StrategyCount]
    cost_version: str
    cost_basis: Literal["FIXED_AS_OF"]
    cost_sha256: str


def check_pilot_costs(costs: IntradayCostSchedule) -> None:
    """Require the explicit fixed-as-of research tariff for this pilot."""
    if costs.basis != "FIXED_AS_OF" or costs.as_of is None or costs.as_of < PILOT_DATES[-1]:
        raise ValueError("UPSTOX_PILOT_COST_SNAPSHOT_REQUIRED")
    costs.check_date(costs.as_of)


def evaluate_pilot(series: Series, costs: IntradayCostSchedule) -> PilotEvaluation:
    """Run every frozen strategy and return only bounded review aggregates."""
    if (
        series.synthetic
        or series.source != PILOT_SOURCE
        or series.exchange != "NSE"
        or series.symbol != "INFY"
        or series.interval != "5minute"
        or not series.corporate_actions_reviewed
    ):
        raise ValueError("UPSTOX_PILOT_EVALUATION_SCOPE")
    sessions = tuple(
        (session.start.astimezone(NSE), session.end.astimezone(NSE)) for session in series.sessions
    )
    if (
        tuple(start.date() for start, _ in sessions) != PILOT_DATES
        or any(start.time() != PILOT_OPEN or end.time() != PILOT_CLOSE for start, end in sessions)
        or series.non_trading_days
        or series.quality() != ((), ())
        or any(bar.open_interest is not None for bar in series.bars)
    ):
        raise ValueError("UPSTOX_PILOT_COMPLETE_SESSIONS_REQUIRED")
    check_pilot_costs(costs)
    settings = Settings()
    definitions = registry()
    if tuple(definition.identifier for definition in definitions) != _STRATEGY_IDS:
        raise ValueError("UPSTOX_PILOT_FROZEN_STRATEGIES_REQUIRED")
    results: list[StrategyCount] = []
    for definition in definitions:
        result = execute(series, definition, settings, costs)
        if result.unresolved:
            raise ValueError("UPSTOX_PILOT_UNRESOLVED_EXIT")
        results.append(
            {
                "strategy": definition.identifier,
                "trades": result.metrics.trades,
                "wins": result.metrics.wins,
            }
        )
    return {
        "sessions": len(sessions),
        "bar_count": len(series.bars),
        "genuine_qualification": False,
        "strategies": results,
        "cost_version": costs.version,
        "cost_basis": "FIXED_AS_OF",
        "cost_sha256": digest(costs.model_dump_json()),
    }
