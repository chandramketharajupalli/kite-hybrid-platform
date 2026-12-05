"""Read a tariff JSON line and one fabricated INFY envelope from stdin."""

import json
import sys
from collections.abc import Sequence
from datetime import time
from typing import BinaryIO, TextIO, TypedDict

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import NSE, decimal_text
from strategy_engine.phase14.engine import Series, Settings
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1460b.causal import simulate

REQUEST_VERSION = "InfyInMemoryBacktest.v1"
SUMMARY_VERSION = "InfyInMemoryBacktestSummary.v1"
INPUT_LIMIT = 32 * 1024
COST_LIMIT = 4 * 1024
SESSION_BARS = 75


class StrategyAggregate(TypedDict):
    strategy: str
    trades: int
    wins: int
    net_pnl_inr: str


class SampleSummary(TypedDict):
    schema_version: str
    symbol: str
    synthetic: bool
    bars: int
    genuine_qualification: bool
    strategies: list[StrategyAggregate]


def _unique_object(items: list[tuple[str, object]]) -> dict[str, object]:
    result = dict(items)
    if len(result) != len(items):
        raise ValueError("DUPLICATE_FIELD")
    return result


def _reject_constant(_: str) -> None:
    raise ValueError("NON_FINITE_JSON_NUMBER")


def _decode(data: bytes, limit: int) -> object:
    if len(data) > limit:
        raise ValueError("INPUT_LIMIT_EXCEEDED")
    return json.loads(
        data.decode("utf-8"), object_pairs_hook=_unique_object, parse_constant=_reject_constant
    )


def _sample_series(data: bytes) -> Series:
    envelope = _decode(data, INPUT_LIMIT)
    if (
        not isinstance(envelope, dict)
        or envelope.keys() != {"schema_version", "series"}
        or envelope["schema_version"] != REQUEST_VERSION
    ):
        raise ValueError("INVALID_SAMPLE_ENVELOPE")
    payload = envelope["series"]
    if (
        not isinstance(payload, dict)
        or payload.get("synthetic") is not True
        or payload.get("source") != "SYNTHETIC_FIXTURE"
    ):
        raise ValueError("GENUINE_RESEARCH_NOT_AUTHORIZED")
    if (
        payload.get("exchange") != "NSE"
        or payload.get("symbol") != "INFY"
        or payload.get("interval") != "5minute"
        or payload.get("corporate_actions_reviewed") is not True
    ):
        raise ValueError("INVALID_SAMPLE_SCOPE")
    series = Series.model_validate(payload)
    if len(series.sessions) != 1 or len(series.bars) != SESSION_BARS:
        raise ValueError("ONE_COMPLETE_INFY_SESSION_REQUIRED")
    session = series.sessions[0]
    if (
        session.start != series.from_inclusive
        or session.end != series.to_exclusive
        or session.start.astimezone(NSE).time() != time(9, 15)
        or session.end.astimezone(NSE).time() != time(15, 30)
        or series.non_trading_days
        or any(bar.open_interest is not None for bar in series.bars)
        or series.quality() != ((), ())
    ):
        raise ValueError("ONE_COMPLETE_INFY_SESSION_REQUIRED")
    return series


def summarize(data: bytes, costs: IntradayCostSchedule) -> SampleSummary:
    """Run the frozen six definitions on the validated sample without retaining details."""
    series = _sample_series(data)
    costs.check_date(costs.as_of or series.from_inclusive.astimezone(NSE).date())
    settings = Settings()
    aggregates: list[StrategyAggregate] = []
    for definition in registry():
        result = simulate(series, definition, settings, costs).result
        if result.unresolved:
            raise ValueError("UNRESOLVED_SAMPLE_EXIT")
        aggregates.append(
            {
                "strategy": definition.identifier,
                "trades": result.metrics.trades,
                "wins": result.metrics.wins,
                "net_pnl_inr": decimal_text(result.metrics.net),
            }
        )
    return {
        "schema_version": SUMMARY_VERSION,
        "symbol": "NSE:INFY",
        "synthetic": True,
        "bars": len(series.bars),
        "genuine_qualification": False,
        "strategies": aggregates,
    }


def main(argv: Sequence[str], stdin: BinaryIO, stdout: TextIO, stderr: TextIO) -> int:
    try:
        if argv:
            raise ValueError("STDIN_ONLY")
        cost_line = stdin.readline(COST_LIMIT + 2)
        if not cost_line.endswith(b"\n"):
            raise ValueError("EXPLICIT_COST_SCHEDULE_REQUIRED")
        costs = IntradayCostSchedule.model_validate(_decode(cost_line[:-1], COST_LIMIT))
        result = summarize(stdin.read(INPUT_LIMIT + 1), costs)
    except (ArithmeticError, OSError, RecursionError, ValueError):
        stderr.write("INFY_SAMPLE_REJECTED\n")
        return 2
    stdout.write(json.dumps(result, separators=(",", ":")) + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:], sys.stdin.buffer, sys.stdout, sys.stderr))
