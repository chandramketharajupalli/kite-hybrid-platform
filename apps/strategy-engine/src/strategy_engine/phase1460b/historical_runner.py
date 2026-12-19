"""Plan the NSE historical study and rehearse it with fabricated candles only."""

import argparse
import csv
import io
import json
import sys
from collections import Counter
from collections.abc import Iterable, Iterator, Sequence
from datetime import UTC, date, datetime, time, timedelta
from decimal import Decimal
from pathlib import Path
from typing import Any

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import NSE, digest
from strategy_engine.phase14.engine import FIVE, Candle, Series, Session, Settings
from strategy_engine.phase14.universe import normalize, records
from strategy_engine.phase1415.hardening import (
    SYMBOL_COUNT,
    UNIVERSE,
    FamilyBinding,
    bind_result,
    family_binding,
    family_size,
    frozen_policy,
)
from strategy_engine.phase1415.research import (
    Dataset,
    ResearchWindow,
    Result,
    evaluate,
    standard_window,
)
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1416.imports import canonical, external, publish, read_json, sha
from strategy_engine.phase1417.paper import Risk
from strategy_engine.phase1417.qualification import row, software_hash

WINDOW_END = datetime(2026, 12, 1, tzinfo=NSE).astimezone(UTC)
MAXIMUM_DAYS_PER_REQUEST = 100
MAXIMUM_REQUESTS_PER_SECOND = 3
FIXTURE_DAYS = (date(2026, 3, 16), date(2026, 11, 16))
FIXTURE_PRICES = (100, 100, 100, 104, 104, 104)
FIELDS = (
    "symbol",
    "strategy_id",
    "months",
    "dataset_status",
    "synthetic",
    "status",
    "trade_count",
    "wins",
    "losses",
    "breakevens",
    "win_rate",
    "net",
    "expectancy",
    "profit_factor",
    "drawdown",
)


def plan_requests() -> dict[str, object]:
    """Count candidate historical requests without using a broker or instrument tokens."""
    members, duplicates = normalize(records(UNIVERSE))
    symbols = len(members)
    if duplicates or symbols != SYMBOL_COUNT:
        raise ValueError("CANONICAL_UNIVERSE_REQUIRED")
    windows = (standard_window(WINDOW_END, 6), standard_window(WINDOW_END, 12))
    first = min(window.start for window in windows).astimezone(NSE).date()
    end = WINDOW_END.astimezone(NSE).date()
    chunks = []
    chunk_size = timedelta(days=MAXIMUM_DAYS_PER_REQUEST)
    for offset in range(0, (end - first).days, MAXIMUM_DAYS_PER_REQUEST):
        start = first + timedelta(days=offset)
        chunks.append(
            {
                "from_date_inclusive_ist": start.isoformat(),
                "to_date_exclusive_ist": min(start + chunk_size, end).isoformat(),
            }
        )

    request_count = symbols * len(chunks)
    # Round up so four evenly spaced starts cannot fit in any one-second window.
    spacing_ns = (1_000_000_000 + MAXIMUM_REQUESTS_PER_SECOND - 1) // MAXIMUM_REQUESTS_PER_SECOND
    return {
        "schema_version": "HistoricalRequestPlan.v1",
        "mode": "OFFLINE_PLAN",
        "genuine_acquisition": "BLOCKED",
        "permitted_historical_requests": 0,
        "instrument_mapping": "DAILY_VERIFICATION_REQUIRED",
        "interval": "5minute",
        "symbols": symbols,
        "universe_hash": sha(UNIVERSE.read_bytes()),
        "strategies": [definition.identifier for definition in registry()],
        "windows": [
            {
                "months": window.months,
                "from_date_inclusive_ist": window.start.astimezone(NSE).date().isoformat(),
                "to_date_exclusive_ist": window.end.astimezone(NSE).date().isoformat(),
            }
            for window in windows
        ],
        "evaluations": family_size(),
        "ranges_per_mapped_symbol": chunks,
        "historical_requests_if_all_symbols_map": request_count,
        "maximum_days_per_request": MAXIMUM_DAYS_PER_REQUEST,
        "maximum_requests_per_second": MAXIMUM_REQUESTS_PER_SECOND,
        "evenly_paced_start_spacing_ns": spacing_ns,
        "first_to_last_start_ns_at_even_spacing": (request_count - 1) * spacing_ns,
    }


def fixture_datasets(
    symbol: str, instrument_token: str, family: FamilyBinding, master_hash: str
) -> Iterator[tuple[ResearchWindow, Dataset]]:
    starts = (datetime.combine(day, time(9, 15), NSE).astimezone(UTC) for day in FIXTURE_DAYS)
    sessions = tuple(
        Session(start=start, end=start + len(FIXTURE_PRICES) * FIVE) for start in starts
    )
    candles = tuple(
        Candle(
            start=session.start + index * FIVE,
            open=Decimal(price),
            high=Decimal(price),
            low=Decimal(price),
            close=Decimal(price),
            volume=10000,
            open_interest=None,
        )
        for session in sessions
        for index, price in enumerate(FIXTURE_PRICES)
    )
    for window in family.windows:
        selected = tuple(
            session for session in sessions if window.start <= session.start < window.end
        )
        bars = tuple(bar for bar in candles if window.start <= bar.start < window.end)
        active = {session.start.astimezone(NSE).date() for session in selected}
        first = window.start.astimezone(NSE).date()
        days = tuple(first + timedelta(days=i) for i in range((window.end - window.start).days))
        closed = tuple(day for day in days if day not in active)
        series = Series(
            symbol=symbol,
            instrument_token=instrument_token,
            source="SYNTHETIC_FIXTURE",
            synthetic=True,
            source_hash=sha(canonical([bar.model_dump(mode="json") for bar in bars])),
            master_hash=master_hash,
            calendar_hash=sha(canonical([str(day) for day in days if day in active])),
            as_of=window.end,
            from_inclusive=window.start,
            to_exclusive=window.end,
            corporate_actions_reviewed=True,
            sessions=selected,
            non_trading_days=closed,
            bars=bars,
        )
        yield (
            window,
            Dataset(
                series=series,
                dataset_sha256=digest(series.model_dump_json()),
                acquired_at=window.end,
                calendar_version="SPARSE_SYNTHETIC_SESSIONS_V1",
                calendar_source="SYNTHETIC_FIXTURE",
                calendar_verified=True,
                corporate_action_evidence="SYNTHETIC_NO_ACTIONS",
                missing_sessions=0,
                duplicate_candles=0,
                out_of_order=0,
                quarantined=False,
                mapping_verified=True,
            ),
        )


def aggregate_result(
    result: Result,
    family: FamilyBinding,
    data: Dataset,
    run_id: str,
    risk_hash: str,
    capital: Decimal,
    fingerprint: str,
) -> tuple[dict[str, Any], int]:
    """Project one bound synthetic result to the permitted aggregate fields."""
    if result.data_status != "SYNTHETIC" or result.total is None or result.coverage != 1:
        raise ValueError("SYNTHETIC_REHEARSAL_INCOMPLETE")
    record = row(result, family, data, run_id, risk_hash, capital, fingerprint).record()
    return {field: record[field] for field in FIELDS}, result.total.basic.trades


def publish_aggregates(
    output: Path,
    family: FamilyBinding,
    run_id: str,
    results: Iterable[tuple[dict[str, Any], int]],
    *,
    fixture_sessions: Sequence[str],
    fixture_bars_per_session: int,
    provenance: dict[str, object] | None = None,
) -> dict[str, Any]:
    """Publish a complete canonical family of synthetic aggregates."""
    directory = external(output)
    directory.mkdir(parents=True)
    strategies = [definition.identifier for definition in registry()]
    expected = (
        (symbol, window.months, strategy)
        for symbol in family.symbols
        for window in family.windows
        for strategy in strategies
    )
    rows = []
    windows: Counter[int] = Counter()
    trades: Counter[int] = Counter()
    for key, (record, count) in zip(expected, results, strict=True):
        if (
            set(record) != set(FIELDS)
            or (record["symbol"], record["months"], record["strategy_id"]) != key
            or record["synthetic"] is not True
            or record["dataset_status"] != "SYNTHETIC"
            or record["status"] != "INSUFFICIENT_EVIDENCE"
            or type(count) is not int
            or count < 0
        ):
            raise ValueError("INVALID_SYNTHETIC_AGGREGATE")
        rows.append(record)
        windows[key[1]] += 1
        trades[key[1]] += count
    if len(rows) != family.hypotheses or windows != {6: 6690, 12: 6690}:
        raise ValueError("INCOMPLETE_QUALIFICATION_FAMILY")

    ledger = io.StringIO(newline="")
    writer = csv.DictWriter(ledger, FIELDS, lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    reports = {
        "qualification-ledger.csv": ledger.getvalue().encode(),
        "qualification-ledger.json": canonical(rows),
    }
    for name, payload in reports.items():
        publish(directory / name, payload)
    summary = dict(
        schema_version="OfflineHistoricalRehearsal.v1",
        complete=True,
        mode="SYNTHETIC_ONLY",
        genuine_acquisition="BLOCKED",
        genuine_qualifications=0,
        run_id=run_id,
        family_run_id=family.run_id,
        policy_hash=family.policy_hash,
        universe_hash=family.universe_hash,
        symbols=len(family.symbols),
        strategies=strategies,
        windows=[window.model_dump(mode="json") for window in family.windows],
        rows=len(rows),
        rows_by_month=dict(windows),
        closed_simulated_trades=dict(trades),
        fixture_sessions=list(fixture_sessions),
        fixture_bars_per_session=fixture_bars_per_session,
        aggregate_metrics="HOLDOUT_ONLY",
        reports={name: sha(payload) for name, payload in reports.items()},
    )
    if provenance is not None:
        summary["provenance"] = provenance
    publish(directory / "run-summary.json", canonical(summary))
    return summary


def run_offline(output: Path, costs: IntradayCostSchedule) -> dict[str, Any]:
    """Evaluate the frozen family with sparse fabricated sessions."""
    settings, policy = Settings(), frozen_policy()
    family = family_binding(WINDOW_END, settings, costs, policy)
    definitions = registry()
    risk_hash = Risk(fixture_only=True).fingerprint
    fingerprint = software_hash()
    run_id = sha(
        canonical(
            dict(
                family=family.run_id,
                risk=risk_hash,
                software=fingerprint,
                runner=sha(Path(__file__).read_bytes()),
            )
        )
    )
    master_hash = digest("FABRICATED_IDENTITIES:" + family.universe_hash)
    for day in FIXTURE_DAYS:
        costs.check_date(costs.as_of or day)

    def results() -> Iterator[tuple[dict[str, Any], int]]:
        for index, symbol in enumerate(family.symbols, 900001):
            for window, data in fixture_datasets(symbol, str(index), family, master_hash):
                for definition in definitions:
                    result = bind_result(
                        evaluate(symbol, definition, window, data, settings, costs, policy), family
                    )
                    yield aggregate_result(
                        result, family, data, run_id, risk_hash, settings.capital, fingerprint
                    )

    return publish_aggregates(
        output,
        family,
        run_id,
        results(),
        fixture_sessions=[str(day) for day in FIXTURE_DAYS],
        fixture_bars_per_session=len(FIXTURE_PRICES),
    )


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--mode",
        choices=("offline", "plan", "upstox-plan", "genuine"),
        default="offline",
    )
    parser.add_argument("--costs", type=Path, help="Local JSON cost schedule for the rehearsal")
    parser.add_argument("--output", type=Path, help="Fresh report directory outside the checkout")
    args = parser.parse_args(argv)
    if args.mode == "genuine":
        print("GENUINE_RESEARCH_NOT_AUTHORIZED", file=sys.stderr)
        return 2
    if args.mode in ("plan", "upstox-plan"):
        if args.costs is not None or args.output is not None:
            parser.error("plan mode does not accept --costs or --output")
        try:
            if args.mode == "upstox-plan":
                from strategy_engine.phase1460b.upstox_history import plan_upstox

                plan = plan_upstox(WINDOW_END)
            else:
                plan = plan_requests()
        except (OSError, ValueError):
            print("HISTORICAL_REQUEST_PLAN_REJECTED", file=sys.stderr)
            return 2
        print(json.dumps(plan, sort_keys=True))
        return 0
    if args.costs is None or args.output is None:
        parser.error("offline mode requires --costs and --output")
    try:
        _, value = read_json(args.costs, 4096)
        costs = IntradayCostSchedule.model_validate(value)
        summary = run_offline(args.output, costs)
    except (ArithmeticError, OSError, ValueError):
        print("OFFLINE_HISTORICAL_RUN_REJECTED", file=sys.stderr)
        return 2
    print(json.dumps(summary, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
