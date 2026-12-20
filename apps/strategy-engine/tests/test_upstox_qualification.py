"""Offline acceptance of frozen-window reporting with mocked corpus inputs."""

import csv
import json
from collections import Counter
from datetime import timedelta
from decimal import Decimal
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import Mock, patch

from strategy_engine.backtest.dataset import digest
from strategy_engine.phase14.engine import Settings, Trade, qualify
from strategy_engine.phase1415.hardening import family_binding, frozen_policy
from strategy_engine.phase1415.research import Dataset, ResearchWindow, evaluate
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1416.imports import sha
from strategy_engine.phase1460b.historical_runner import WINDOW_END, fixture_datasets
from strategy_engine.phase1460b.upstox_corpus import Corpus
from strategy_engine.phase1460b.upstox_infy_pilot import PILOT_COSTS
from strategy_engine.phase1460b.upstox_qualification import (
    PRIVATE_QUALIFIED,
    PRIVATE_SOURCE,
    SymbolHistory,
    _private_record,
    run_private_upstox_qualification,
    run_upstox_qualification,
)

_CORPUS = "a" * 64


class UpstoxQualificationTests(TestCase):
    def setUp(self) -> None:
        self.directory = Path(self.enterContext(TemporaryDirectory())) / "qualification"
        self.family = family_binding(WINDOW_END, Settings(), PILOT_COSTS)
        self.datasets = dict(fixture_datasets("INFY", "900001", self.family, "b" * 64))

    def private_data(self, window: ResearchWindow) -> Dataset:
        fixture = self.datasets[window]
        series = fixture.series.model_copy(update={"synthetic": False, "source": PRIVATE_SOURCE})
        return fixture.model_copy(
            update={
                "series": series,
                "dataset_sha256": digest(series.model_dump_json()),
                "corporate_action_evidence": "b" * 64,
            }
        )

    def private_corpus(self) -> Mock:
        return Mock(
            spec=Corpus,
            corpus_sha256=_CORPUS,
            data_is_synthetic=False,
            private_output=Mock(return_value=self.directory),
        )

    def test_complete_frozen_report_distinguishes_fixture_missing_and_partial_history(self) -> None:
        visits = []
        windows = []
        samples = self.datasets
        short_window, short_data = next(
            fixture_datasets("RELIANCE", "900002", self.family, "b" * 64)
        )

        class Sample:
            def dataset(self, window: ResearchWindow) -> Dataset:
                windows.append(window.months)
                return samples[window]

        class Partial:
            def dataset(self, window: ResearchWindow) -> Dataset:
                if window == short_window:
                    return short_data
                raise ValueError("UPSTOX_INCOMPLETE_RESEARCH_WINDOW")

        def read(symbol: str) -> SymbolHistory | None:
            visits.append(symbol)
            if symbol == "INFY":
                return Sample()
            if symbol == "RELIANCE":
                return Partial()
            return None

        summary = run_upstox_qualification(self.directory, PILOT_COSTS, read, corpus_sha256=_CORPUS)
        self.assertEqual(tuple(visits), self.family.symbols)
        self.assertEqual(windows, [6, 12])
        self.assertEqual(summary["genuine_qualifications"], 0)
        self.assertEqual(summary["corpus_sha256"], _CORPUS)
        self.assertEqual(summary["rows"], 13380)
        self.assertEqual(summary["rows_by_month"], {6: 6690, 12: 6690})
        self.assertEqual(summary["policy"], frozen_policy().model_dump(mode="json"))
        self.assertEqual(Decimal(summary["policy"]["min_win_rate"]), Decimal("0.70"))
        self.assertEqual(
            summary["statuses"],
            {"INSUFFICIENT_EVIDENCE": 18, "DATA_QUARANTINED": 6, "DATA_UNAVAILABLE": 13356},
        )
        for name, expected in summary["reports"].items():
            self.assertEqual(sha((self.directory / name).read_bytes()), expected)
        saved = json.loads((self.directory / "qualification-summary.json").read_bytes())
        self.assertTrue(saved["complete"])
        self.assertEqual(saved["run_id"], summary["run_id"])

        ledger = json.loads((self.directory / "qualification-ledger.json").read_bytes())
        keys = [(r["symbol"], r["months"], r["strategy_id"]) for r in ledger]
        self.assertEqual(
            keys,
            [
                (symbol, window, f"S{i:02d}")
                for symbol in self.family.symbols
                for window in (6, 12)
                for i in range(1, 7)
            ],
        )
        self.assertEqual(
            Counter(r["status"] for r in ledger if r["symbol"] == "NSDL BSE"),
            {"DATA_UNAVAILABLE": 12},
        )
        self.assertEqual(
            Counter((r["months"], r["status"]) for r in ledger if r["symbol"] == "RELIANCE"),
            {(6, "INSUFFICIENT_EVIDENCE"): 6, (12, "DATA_QUARANTINED"): 6},
        )
        tagged = [r for r in ledger if r["symbol"] == "INFY"]
        self.assertTrue(all(r["synthetic"] is True and r["holdout"] is not None for r in tagged))
        self.assertTrue(all("trades" not in r and "bars" not in r for r in ledger))
        with (self.directory / "qualification-ledger.csv").open(encoding="utf-8") as stream:
            self.assertEqual(sum(1 for _ in csv.DictReader(stream)), len(ledger))

    def test_reject_non_fixture_input_before_any_strategy_evaluation(self) -> None:
        window = self.family.windows[0]
        series = self.datasets[window].series.model_copy(update={"synthetic": False})
        data = self.datasets[window].model_copy(
            update={"series": series, "dataset_sha256": digest(series.model_dump_json())}
        )

        class NonFixture:
            def dataset(self, window: ResearchWindow) -> Dataset:
                return data

        with (
            patch("strategy_engine.phase1460b.upstox_qualification.evaluate") as evaluate,
            self.assertRaisesRegex(ValueError, "GENUINE_RESEARCH_NOT_AUTHORIZED"),
        ):
            run_upstox_qualification(
                self.directory, PILOT_COSTS, lambda _: NonFixture(), corpus_sha256=_CORPUS
            )
        evaluate.assert_not_called()
        self.assertEqual(list(self.directory.iterdir()), [])

    def test_bad_provenance_or_unexpected_loader_failure_cannot_publish_completion(self) -> None:
        def fail(_: str) -> SymbolHistory | None:
            raise ValueError("MOCK_CORPUS_INTEGRITY_FAILURE")

        with self.assertRaisesRegex(ValueError, "UPSTOX_CORPUS_HASH_REQUIRED"):
            run_upstox_qualification(self.directory, PILOT_COSTS, fail, corpus_sha256="unknown")
        self.assertFalse(self.directory.exists())
        with self.assertRaisesRegex(ValueError, "MOCK_CORPUS_INTEGRITY_FAILURE"):
            run_upstox_qualification(self.directory, PILOT_COSTS, fail, corpus_sha256=_CORPUS)
        self.assertEqual(list(self.directory.iterdir()), [])

    def test_private_report_has_an_independent_schema_and_no_approval_binding(self) -> None:
        corpus = self.private_corpus()
        history = Mock()
        history.dataset.side_effect = self.private_data
        corpus.history.side_effect = lambda symbol: history if symbol == "INFY" else None
        summary = run_private_upstox_qualification(self.directory, PILOT_COSTS, corpus)
        self.assertEqual(summary["schema_version"], "UpstoxPrivateResearchQualification.v1")
        self.assertEqual(summary["mode"], "PRIVATE_HISTORICAL_RESEARCH_ONLY")
        self.assertEqual(summary["rows"], 13380)
        self.assertEqual(summary["genuine_qualifications"], 0)
        self.assertNotIn("risk_policy_hash", summary)
        ledger = json.loads((self.directory / "qualification-ledger.json").read_bytes())
        infy = [record for record in ledger if record["symbol"] == "INFY"]
        self.assertEqual(Counter(record["status"] for record in infy), {"REJECTED_TRADE_COUNT": 12})
        self.assertTrue(all(record["use"] == "PRIVATE_HISTORICAL_RESEARCH_ONLY" for record in infy))
        self.assertTrue(all(record["provider"] == PRIVATE_SOURCE for record in infy))
        self.assertTrue(
            all("trades" not in record and "risk_policy_hash" not in record for record in infy)
        )
        corpus.private_output.assert_called_once_with(self.directory)
        self.assertEqual(corpus.require_private_access.call_count, 3)

    def test_private_report_denies_fixture_corpus_or_mixed_provenance(self) -> None:
        corpus = self.private_corpus()
        corpus.data_is_synthetic = True
        with self.assertRaisesRegex(ValueError, "UPSTOX_PRIVATE_QUALIFICATION_CORPUS_REQUIRED"):
            run_private_upstox_qualification(self.directory, PILOT_COSTS, corpus)
        corpus.private_output.assert_not_called()
        corpus.history.assert_not_called()

        corpus.data_is_synthetic = False
        history = Mock()
        history.dataset.side_effect = self.datasets.__getitem__
        corpus.history.return_value = history
        with (
            patch("strategy_engine.phase1460b.upstox_qualification.evaluate") as evaluate,
            self.assertRaisesRegex(ValueError, "UPSTOX_PRIVATE_QUALIFICATION_SOURCE_MISMATCH"),
        ):
            run_private_upstox_qualification(self.directory, PILOT_COSTS, corpus)
        evaluate.assert_not_called()
        self.assertEqual(list(self.directory.iterdir()), [])

    def test_private_qualified_status_recomputes_the_frozen_policy(self) -> None:
        window = self.family.windows[0]
        settings, policy = Settings(), frozen_policy()
        trades = []
        for fold in window.folds[:-1]:
            for index in range(40):
                entry = fold + timedelta(minutes=index * 3 + 1)
                trades.append(
                    Trade(
                        signal_at=entry - timedelta(minutes=1),
                        entry_at=entry,
                        exit_at=entry + timedelta(minutes=1),
                        entry=Decimal(100),
                        exit=Decimal(105),
                        quantity=1,
                        reason="TARGET",
                        gross=Decimal(5),
                        fees=Decimal(1),
                        net=Decimal(4),
                    )
                )
        claim = qualify(tuple(trades), settings.capital, window.holdout_start, window.folds, policy)
        self.assertTrue(claim.qualified)
        data = self.private_data(window)
        result = evaluate("INFY", registry()[0], window, None, settings, PILOT_COSTS, policy)
        result = result.model_copy(
            update={
                "dataset_hash": data.dataset_sha256,
                "synthetic": False,
                "data_status": "LOCAL_VERIFIED",
                "coverage": Decimal(1),
                "qualified": True,
                "qualification": claim,
                "reasons": (),
                "trades": tuple(trades),
            }
        )
        accepted = _private_record(result, data, settings, policy, _CORPUS)
        self.assertEqual(accepted["status"], PRIVATE_QUALIFIED)
        self.assertNotIn("trades", accepted)
        with self.assertRaisesRegex(ValueError, "UPSTOX_INCONSISTENT_PRIVATE_QUALIFICATION"):
            _private_record(
                result.model_copy(update={"trades": tuple(trades[:80])}),
                data,
                settings,
                policy,
                _CORPUS,
            )
