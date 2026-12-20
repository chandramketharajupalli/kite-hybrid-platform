"""Evaluate every frozen pair from a mock or permission-bound private corpus."""

import csv
import io
import re
from collections import Counter
from collections.abc import Callable
from pathlib import Path
from typing import Any, Protocol

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.phase14.engine import Policy, Settings, qualify
from strategy_engine.phase1415.hardening import bind_result, family_binding, frozen_policy
from strategy_engine.phase1415.research import Dataset, ResearchWindow, Result, evaluate
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1416.imports import canonical, external, publish, sha
from strategy_engine.phase1417.paper import Risk
from strategy_engine.phase1417.qualification import primary, row, software_hash
from strategy_engine.phase1460b.historical_runner import WINDOW_END
from strategy_engine.phase1460b.upstox_corpus import Corpus

SCHEMA = "UpstoxQualificationRehearsal.v1"
PRIVATE_SCHEMA = "UpstoxPrivateResearchQualification.v1"
PRIVATE_SOURCE = "UPSTOX_V3_PRIVATE_RESEARCH"
PRIVATE_QUALIFIED = "PRIVATE_RESEARCH_QUALIFIED"
_COVERAGE_FAILURES = frozenset(
    {"UPSTOX_INCOMPLETE_RESEARCH_WINDOW", "UPSTOX_MISSING_OR_UNEXPECTED_CANDLES"}
)


class SymbolHistory(Protocol):
    """The two windows select data from the same symbol corpus."""

    def dataset(self, window: ResearchWindow) -> Dataset: ...


def run_upstox_qualification(
    output: Path,
    costs: IntradayCostSchedule,
    read_symbol: Callable[[str], SymbolHistory | None],
    *,
    corpus_sha256: str,
) -> dict[str, Any]:
    """Publish the complete frozen ledger with synthetic or explicitly unavailable evidence."""
    return _run(output, costs, read_symbol, corpus_sha256=corpus_sha256)


def run_private_upstox_qualification(
    output: Path, costs: IntradayCostSchedule, corpus: Corpus
) -> dict[str, Any]:
    """Evaluate an admitted corpus. The report is restricted to private research."""
    if not isinstance(corpus, Corpus) or corpus.data_is_synthetic:
        raise ValueError("UPSTOX_PRIVATE_QUALIFICATION_CORPUS_REQUIRED")
    return _run(
        corpus.private_output(output),
        costs,
        corpus.history,
        corpus_sha256=corpus.corpus_sha256,
        private_access=corpus.require_private_access,
    )


def _private_record(
    result: Result, data: Dataset | None, settings: Settings, policy: Policy, run_id: str
) -> dict[str, Any]:
    if result.dataset_hash != (data.dataset_sha256 if data else None):
        raise ValueError("UPSTOX_QUALIFICATION_DATASET_MISMATCH")
    status = primary(result)
    if result.qualified:
        expected = qualify(
            result.trades,
            settings.capital,
            result.window.holdout_start,
            result.window.folds,
            policy,
        )
        if (
            data is None
            or result.synthetic is not False
            or result.data_status != "LOCAL_VERIFIED"
            or result.coverage != 1
            or result.reasons
            or status != "QUALIFIED"
            or result.qualification != expected
            or not expected.qualified
        ):
            raise ValueError("UPSTOX_INCONSISTENT_PRIVATE_QUALIFICATION")
        status = PRIVATE_QUALIFIED
    return {
        **result.model_dump(mode="json", exclude={"schema_version", "mode", "trades", "qualified"}),
        "months": result.window.months,
        "status": status,
        "run_id": run_id,
        "use": "PRIVATE_HISTORICAL_RESEARCH_ONLY",
        "provider": data.series.source if data else None,
        "calendar_hash": data.series.calendar_hash if data else None,
        "corporate_action_evidence": data.corporate_action_evidence if data else None,
    }


def _run(
    output: Path,
    costs: IntradayCostSchedule,
    read_symbol: Callable[[str], SymbolHistory | None],
    *,
    corpus_sha256: str,
    private_access: Callable[[], None] | None = None,
) -> dict[str, Any]:
    if not re.fullmatch(r"[a-f0-9]{64}", corpus_sha256):
        raise ValueError("UPSTOX_CORPUS_HASH_REQUIRED")
    settings, policy = Settings(), frozen_policy()
    family = family_binding(WINDOW_END, settings, costs, policy)
    definitions = registry()
    fingerprint = software_hash()
    risk = None if private_access is not None else Risk(fixture_only=True).fingerprint
    binding = {
        "schema_version": PRIVATE_SCHEMA if private_access is not None else SCHEMA,
        "corpus_sha256": corpus_sha256,
        "family_run_id": family.run_id,
        "software_hash": fingerprint,
        "runner_hash": sha(Path(__file__).read_bytes()),
    }
    if risk is not None:
        binding["risk_policy_hash"] = risk
    run_id = sha(canonical(binding))
    directory = external(output)
    directory.mkdir(parents=True)  # Exclusive run directory and final completion marker.

    rows = []
    statuses: Counter[str] = Counter()
    windows: Counter[int] = Counter()
    for symbol in family.symbols:
        history = read_symbol(symbol)
        for window in family.windows:
            data = None
            reason = None
            if history is not None:
                try:
                    data = history.dataset(window)
                except ValueError as error:
                    if str(error) not in _COVERAGE_FAILURES:
                        raise
                    reason = str(error)
            if data is not None:
                if private_access is None and not data.series.synthetic:
                    raise ValueError("GENUINE_RESEARCH_NOT_AUTHORIZED")
                if private_access is not None and (
                    data.series.synthetic or data.series.source != PRIVATE_SOURCE
                ):
                    raise ValueError("UPSTOX_PRIVATE_QUALIFICATION_SOURCE_MISMATCH")
            for definition in definitions:
                result = evaluate(symbol, definition, window, data, settings, costs, policy)
                if reason is not None:
                    result = result.model_copy(
                        update={"data_status": "QUARANTINED", "reasons": (reason,)}
                    )
                result = bind_result(result, family)
                record = (
                    _private_record(result, data, settings, policy, run_id)
                    if risk is None
                    else row(
                        result, family, data, run_id, risk, settings.capital, fingerprint
                    ).record()
                )
                rows.append(record)
                statuses[record["status"]] += 1
                windows[window.months] += 1
    if len(rows) != family.hypotheses or windows != {6: 6690, 12: 6690}:
        raise ValueError("INCOMPLETE_QUALIFICATION_FAMILY")

    ledger = io.StringIO(newline="")
    writer = csv.DictWriter(ledger, list(rows[0]), lineterminator="\n")
    writer.writeheader()
    for record in rows:
        writer.writerow(
            {
                key: canonical(value).decode() if isinstance(value, (dict, list)) else value
                for key, value in record.items()
            }
        )
    reports = {
        "qualification-ledger.csv": ledger.getvalue().encode(),
        "qualification-ledger.json": canonical(rows),
    }
    for name, payload in reports.items():
        if private_access is not None:
            private_access()
        publish(directory / name, payload)
    summary = {
        **binding,
        "run_id": run_id,
        "mode": "PRIVATE_HISTORICAL_RESEARCH_ONLY"
        if private_access is not None
        else "SYNTHETIC_ONLY",
        "complete": True,
        "genuine_qualifications": statuses[PRIVATE_QUALIFIED],
        "universe_hash": family.universe_hash,
        "symbols": len(family.symbols),
        "strategies": [definition.identifier for definition in definitions],
        "policy_hash": family.policy_hash,
        "policy": policy.model_dump(mode="json"),
        "windows": [window.model_dump(mode="json") for window in family.windows],
        "rows": len(rows),
        "rows_by_month": dict(windows),
        "statuses": dict(statuses),
        "reports": {name: sha(payload) for name, payload in reports.items()},
    }
    if private_access is not None:
        private_access()
    publish(directory / "qualification-summary.json", canonical(summary))
    return summary
