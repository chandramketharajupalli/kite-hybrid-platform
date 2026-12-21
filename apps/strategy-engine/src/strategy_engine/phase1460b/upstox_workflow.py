"""Run Upstox corpus planning and stock-wise qualification from local inputs."""

import argparse
import json
import sys
from collections import Counter
from collections.abc import Sequence
from datetime import UTC, datetime
from getpass import GetPassWarning
from itertools import count
from pathlib import Path
from time import sleep
from typing import Any, Literal

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import Calendar, Frozen, Hash, Instant
from strategy_engine.phase1416.imports import external, read_json
from strategy_engine.phase1460b.historical_runner import WINDOW_END
from strategy_engine.phase1460b.upstox_corpus import (
    Authority,
    CorpusPlan,
    SymbolReview,
    acquire_from_owner_console,
    prepare_corpus,
    rehearse_corpus,
)
from strategy_engine.phase1460b.upstox_history import (
    MAX_RESPONSE,
    MIN_START_SPACING,
    CandleRequest,
    StartPacer,
)
from strategy_engine.phase1460b.upstox_history import plan_upstox as request_plan
from strategy_engine.phase1460b.upstox_instruments import _MAX_MASTER_BYTES, CashIdentity
from strategy_engine.phase1460b.upstox_qualification import (
    run_private_upstox_qualification,
    run_upstox_qualification,
)


class _Identity(Frozen):
    label: str
    exchange: str
    isin: str
    trading_symbol: str


class _Review(Frozen):
    evidence_sha256: Hash
    calendar_profile: str
    auction_starts: tuple[Instant, ...] = ()


class _ReviewedInputs(Frozen):
    schema_version: Literal["UpstoxReviewedCorpusInputs.v1"]
    identities: tuple[_Identity, ...]
    calendar_profiles: dict[str, tuple[Calendar, ...]]
    reviews: dict[str, _Review]


def _read_bytes(path: Path, limit: int) -> bytes:
    if path.is_symlink() or path.is_junction() or not path.is_file():
        raise ValueError("UPSTOX_INPUT_FILE_REQUIRED")
    with path.open("rb") as stream:
        payload = stream.read(limit + 1)
    if not 0 < len(payload) <= limit:
        raise ValueError("UPSTOX_INPUT_SIZE")
    return payload


def load_plan(reviewed_inputs: Path, master: Path) -> CorpusPlan:
    """Bind owner-supplied identity and calendar reviews to the local instrument master."""
    _, document = read_json(reviewed_inputs)
    inputs = _ReviewedInputs.model_validate(document)
    reviews = {}
    for label, review in inputs.reviews.items():
        calendars = inputs.calendar_profiles.get(review.calendar_profile)
        if calendars is None:
            raise ValueError("UPSTOX_CALENDAR_PROFILE_REQUIRED")
        reviews[label] = SymbolReview(review.evidence_sha256, calendars, review.auction_starts)
    identities = (
        CashIdentity(row.label, row.exchange, row.isin, row.trading_symbol)
        for row in inputs.identities
    )
    return prepare_corpus(identities, _read_bytes(master, _MAX_MASTER_BYTES), reviews)


def _plan_summary(plan: CorpusPlan) -> dict[str, object]:
    coverage = Counter(item.reason or "READY" for item in plan.symbols)
    return {
        **request_plan(WINDOW_END),
        "plan_sha256": plan.sha256,
        "reviewed_request_count": plan.request_count,
        "coverage": dict(coverage),
    }


def _new_report(report: Path) -> Path:
    if report.is_symlink() or report.exists():
        raise ValueError("UPSTOX_FRESH_REPORT_DIRECTORY_REQUIRED")
    return external(report)


def run_rehearsal(
    plan: CorpusPlan,
    costs: IntradayCostSchedule,
    corpus_directory: Path,
    report: Path,
    fixture_directory: Path,
) -> dict[str, Any]:
    """Read local synthetic response fixtures named by frozen label and IST month start."""
    output = _new_report(report)
    root = fixture_directory.resolve(strict=True)
    if not root.is_dir():
        raise ValueError("UPSTOX_FIXTURE_DIRECTORY_REQUIRED")
    directory = external(corpus_directory)
    if any(
        root == path or root in path.parents or path in root.parents for path in (directory, output)
    ):
        raise ValueError("UPSTOX_FIXTURE_STORAGE_MUST_BE_SEPARATE")

    def read_fixture(request: CandleRequest) -> bytes:
        path = root / request.binding.identity.label / f"{request.span.start.isoformat()}.json"
        if path.parent.is_symlink() or path.parent.is_junction():
            raise ValueError("UPSTOX_FIXTURE_SCOPE_MISMATCH")
        return _read_bytes(path, MAX_RESPONSE)

    # Local fixture reads exercise the shared checkpoint path without introducing request sleeps.
    starts = count(step=MIN_START_SPACING)
    corpus = rehearse_corpus(
        plan,
        corpus_directory,
        read_fixture,
        clock=lambda: datetime.now(UTC),
        pacer=StartPacer(lambda: float(next(starts)), sleep),
    )
    return run_upstox_qualification(
        output, costs, corpus.history, corpus_sha256=corpus.corpus_sha256
    )


def run_private(
    plan: CorpusPlan,
    costs: IntradayCostSchedule,
    corpus_directory: Path,
    report: Path,
    authority: Authority,
) -> dict[str, Any]:
    """Acquire and qualify under the existing owner-console and exact-plan access checks."""
    directory = external(corpus_directory)
    output = _new_report(report)
    if directory not in output.parents:
        raise ValueError("UPSTOX_OUTPUT_OUTSIDE_PRIVATE_CORPUS")
    corpus = acquire_from_owner_console(plan, directory, authority)
    return run_private_upstox_qualification(output, costs, corpus)


def main(argv: Sequence[str] | None = None, *, authority: Authority | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("plan", "rehearse", "private"))
    parser.add_argument(
        "--reviewed-inputs",
        required=True,
        type=Path,
        help="Local UpstoxReviewedCorpusInputs.v1 JSON",
    )
    parser.add_argument(
        "--master", required=True, type=Path, help="Local Upstox instrument master JSON or gzip"
    )
    parser.add_argument("--costs", type=Path, help="Reviewed local intraday cost schedule JSON")
    parser.add_argument(
        "--corpus", type=Path, help="External corpus destination or existing matching corpus"
    )
    parser.add_argument("--report", type=Path, help="Fresh report directory outside the checkout")
    parser.add_argument(
        "--fixtures", type=Path, help="Synthetic response folder with SYMBOL/YYYY-MM-DD.json files"
    )
    args = parser.parse_args(argv)
    if args.mode == "private" and authority is None:
        print("UPSTOX_PRIVATE_ACCESS_DENIED", file=sys.stderr)
        return 2
    if args.mode == "plan":
        if any((args.costs, args.corpus, args.report, args.fixtures)):
            parser.error("plan accepts only --reviewed-inputs and --master")
    elif not all((args.costs, args.corpus, args.report)):
        parser.error("rehearse and private require --costs, --corpus and --report")
    if args.mode == "rehearse" and args.fixtures is None:
        parser.error("rehearse requires --fixtures")
    if args.mode == "private" and args.fixtures:
        parser.error("private does not accept --fixtures")

    stage = "PLAN"
    try:
        plan = load_plan(args.reviewed_inputs, args.master)
        if args.mode == "plan":
            summary = _plan_summary(plan)
        else:
            stage = "COSTS"
            _, value = read_json(args.costs, 4096)
            costs = IntradayCostSchedule.model_validate(value)
            stage = "REHEARSAL" if args.mode == "rehearse" else "PRIVATE"
            if args.mode == "rehearse":
                summary = run_rehearsal(plan, costs, args.corpus, args.report, args.fixtures)
            else:
                assert authority is not None
                summary = run_private(plan, costs, args.corpus, args.report, authority)
    except (ArithmeticError, EOFError, GetPassWarning, KeyboardInterrupt, OSError, ValueError):
        # Do not include credentials, provider responses or private input paths in CLI errors.
        print(f"UPSTOX_WORKFLOW_{stage}_REJECTED", file=sys.stderr)
        return 2
    print(json.dumps(summary, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
