"""Approved synthetic research entry point. No legacy simulator or persistence capability."""

import hashlib
import time
import tracemalloc
from collections.abc import Callable, Iterator
from typing import Literal

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import Frozen, Hash
from strategy_engine.phase14.engine import Series, Settings
from strategy_engine.phase14.universe import normalize, records
from strategy_engine.phase1415.execution import (
    Execution,
    execute,
    execution_fingerprint,
)
from strategy_engine.phase1415.hardening import MONTHS, UNIVERSE, frozen_policy
from strategy_engine.phase1415.strategies import Definition, registry

ROUTE_VERSION: Literal["Phase1460BSyntheticCausalRoute.v1"] = "Phase1460BSyntheticCausalRoute.v1"


class CausalResult(Frozen):
    route_version: Literal["Phase1460BSyntheticCausalRoute.v1"] = ROUTE_VERSION
    execution_version: Literal["Phase1418BCausalExecution.v1"] = "Phase1418BCausalExecution.v1"
    execution_policy_hash: Hash
    hypothesis_family_size: Literal[13380] = 13380
    genuine_qualification: Literal[False] = False
    result: Execution


def simulate(
    series: Series,
    definition: Definition,
    settings: Settings,
    costs: IntradayCostSchedule,
    *,
    expected_route: str = ROUTE_VERSION,
) -> CausalResult:
    """A new result lineage; callers cannot select the legacy opening-volume model."""
    if expected_route != ROUTE_VERSION:
        raise ValueError("INCOMPATIBLE_RESEARCH_ROUTE")
    if not series.synthetic:
        raise ValueError("GENUINE_RESEARCH_NOT_AUTHORIZED")
    result = execute(series, definition, settings, costs)
    return CausalResult(execution_policy_hash=execution_fingerprint(), result=result)


def family_keys() -> Iterator[tuple[str, int, str]]:
    members, duplicates = normalize(records(UNIVERSE))
    symbols = tuple(member["symbol"] for member in members)
    if duplicates or len(symbols) != 1115 or len(set(symbols)) != 1115:
        raise ValueError("CANONICAL_UNIVERSE_REQUIRED")
    if frozen_policy().family_size != 13380:
        raise ValueError("FROZEN_FAMILY_REQUIRED")
    for symbol in symbols:
        for months in MONTHS:
            for definition in registry():
                yield symbol, months, definition.identifier


def synthetic_scale_probe(
    fixture: Series,
    settings: Settings,
    costs: IntradayCostSchedule,
    *,
    cancelled: Callable[[], bool] | None = None,
    deadline_seconds: int = 120,
) -> dict[str, object]:
    """Execute all keys on a short fabricated fixture; no six-month coverage claim.

    One fixture-sized Series is in flight. This probes routing/strategy throughput,
    not historical coverage, performance qualification or portfolio capacity.
    """
    if not fixture.synthetic:
        raise ValueError("GENUINE_RESEARCH_NOT_AUTHORIZED")
    if len(fixture.bars) > 40 or not 1 <= deadline_seconds <= 600:
        raise ValueError("SYNTHETIC_SCALE_RESOURCE_LIMIT")
    if tracemalloc.is_tracing():
        raise ValueError("EXISTING_MEMORY_PROBE")
    definitions: dict[str, Definition] = {
        definition.identifier: definition for definition in registry()
    }
    count = 0
    key_digest = hashlib.sha256()
    started = time.monotonic()
    tracemalloc.start()
    try:
        for symbol, months, strategy in family_keys():
            if cancelled is not None and cancelled():
                raise ValueError("SYNTHETIC_SCALE_CANCELLED")
            if time.monotonic() - started >= deadline_seconds:
                raise ValueError("SYNTHETIC_SCALE_DEADLINE")
            series = fixture.model_copy(update={"symbol": symbol})
            simulate(series, definitions[strategy], settings, costs)
            key_digest.update(f"{symbol}|{months}|{strategy}\n".encode())
            count += 1
        _, peak = tracemalloc.get_traced_memory()
    finally:
        tracemalloc.stop()
    if count != 13380:
        raise ValueError("INCOMPLETE_FAMILY")
    return dict(
        route_version=ROUTE_VERSION,
        mode="SYNTHETIC_SHORT_FIXTURE_SCALE_ONLY",
        completed_keys=count,
        ordered_keys_sha256=key_digest.hexdigest(),
        fixture_bars=len(fixture.bars),
        max_in_flight_datasets=1,
        elapsed_seconds=time.monotonic() - started,
        peak_traced_python_bytes=peak,
        genuine_qualified_pairs=0,
    )
