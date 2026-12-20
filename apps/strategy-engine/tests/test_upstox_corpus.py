"""Offline full-family planning, resumed acquisition and authorized-storage boundaries."""

import json
from dataclasses import replace
from datetime import datetime, timedelta
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import Mock

from pydantic import SecretStr
from test_upstox_history import END, NOW, FakeClock, candle, fixture_calendar, response

from strategy_engine.phase1415.research import standard_window
from strategy_engine.phase1460b.upstox_corpus import (
    MONTHS,
    PrivateResearchGrant,
    SymbolReview,
    _corpus_lock,
    acquire_private_corpus,
    prepare_corpus,
    rehearse_corpus,
)
from strategy_engine.phase1460b.upstox_history import AnalyticsToken, CandleRequest, StartPacer
from strategy_engine.phase1460b.upstox_instruments import CashIdentity, frozen_members


def master(*identities: CashIdentity) -> bytes:
    return json.dumps(
        [
            {
                "instrument_key": f"{item.exchange}_EQ|{item.isin}",
                "exchange": item.exchange,
                "segment": f"{item.exchange}_EQ",
                "trading_symbol": item.trading_symbol,
                "isin": item.isin,
                "instrument_type": "EQ" if item.exchange == "NSE" else "B",
                "exchange_token": str(number),
            }
            for number, item in enumerate(identities, 1)
        ]
    ).encode()


INFY = CashIdentity("INFY", "NSE", "INE009A01021", "INFY")
RELIANCE = CashIdentity("RELIANCE", "NSE", "INE002A01018", "RELIANCE")
REVIEW = SymbolReview("a" * 64, tuple(fixture_calendar(span) for span in MONTHS))


def fixture(request: CandleRequest) -> bytes:
    return response(candle(f"{request.span.start}T09:15:00+05:30"))


def pacer() -> StartPacer:
    clock = FakeClock()
    return StartPacer(clock.monotonic, clock.sleep)


class UpstoxCorpusTest(TestCase):
    def test_full_schedule_preserves_all_labels_and_both_windows(self) -> None:
        identities = tuple(
            CashIdentity(label, exchange, f"IN{number:010d}", label)
            for number, (label, exchange) in enumerate(frozen_members(), 1)
        )
        plan = prepare_corpus(
            identities, master(*identities), {x.label: REVIEW for x in identities}
        )
        self.assertEqual(plan.request_count, 13_380)
        self.assertEqual(tuple(x.label for x in plan.symbols), tuple(x.label for x in identities))

    def test_missing_identity_or_review_keeps_denominator_without_substitution(self) -> None:
        nsdl_bse = CashIdentity("NSDL BSE", "BSE", "INE301O01023", "NSDL")
        plan = prepare_corpus(
            (INFY, RELIANCE, nsdl_bse), master(INFY, RELIANCE, nsdl_bse), {"INFY": REVIEW}
        )
        rows = {row.label: row.reason for row in plan.symbols}
        self.assertEqual(len(rows), 1115)
        self.assertEqual(rows["NSDL BSE"], "UPSTOX_FROZEN_IDENTITY_MISMATCH")
        self.assertEqual(rows["RELIANCE"], "UPSTOX_DATED_REVIEW_MISSING")
        self.assertEqual(plan.request_count, 12)

    def test_resume_reuses_persisted_chunks_and_quarantines_only_the_bad_month(self) -> None:
        plan = prepare_corpus((INFY,), master(INFY), {"INFY": REVIEW})
        dates = []
        fail = True

        def read(request: CandleRequest) -> bytes:
            dates.append(request.span.start)
            if request.span == MONTHS[0]:
                return response()
            if request.span == MONTHS[3] and fail:
                raise OSError("MOCK_TRANSPORT_UNAVAILABLE")
            return fixture(request)

        with TemporaryDirectory() as temp:
            root = Path(temp) / "corpus"
            with self.assertRaisesRegex(OSError, "MOCK_TRANSPORT_UNAVAILABLE"):
                rehearse_corpus(plan, root, read, clock=lambda: NOW, pacer=pacer())
            self.assertEqual(dates, [span.start for span in MONTHS[:4]])
            self.assertFalse((root / "corpus.json").exists())
            fail = False
            dates.clear()
            corpus = rehearse_corpus(plan, root, read, clock=lambda: NOW, pacer=pacer())
            self.assertEqual(dates, [span.start for span in MONTHS[3:]])
            self.assertEqual(len(corpus.rows), 1115)
            history = corpus.history("INFY")
            assert history is not None
            self.assertEqual(len(history.dataset(standard_window(END, 6)).series.bars), 6)
            with self.assertRaisesRegex(ValueError, "UPSTOX_INCOMPLETE_RESEARCH_WINDOW"):
                history.dataset(standard_window(END, 12))
            self.assertIsNone(corpus.history("NSDL BSE"))
            self.assertTrue(corpus.data_is_synthetic)
            dates.clear()
            again = rehearse_corpus(plan, root, read, clock=lambda: NOW, pacer=pacer())
            self.assertEqual(dates, [])
            self.assertEqual(again.corpus_sha256, corpus.corpus_sha256)

    def test_private_acquisition_denies_unverified_scope_before_token_or_storage(self) -> None:
        plan = prepare_corpus((INFY,), master(INFY), {"INFY": REVIEW})
        get_token, transport = Mock(), Mock()
        with TemporaryDirectory() as temp:
            root = (Path(temp) / "private").resolve()
            permit = PrivateResearchGrant(
                plan.sha256,
                "b" * 64,
                root,
                NOW,
                NOW + timedelta(days=1),
                "PRIVATE_HISTORICAL_RESEARCH",
            )
            for offered in (
                None,
                replace(permit, plan_sha256="0" * 64),
                replace(permit, retention_until=NOW),
                replace(permit, directory=root.parent / "elsewhere"),
            ):
                with self.assertRaisesRegex(ValueError, "UPSTOX_PRIVATE_ACCESS_DENIED"):
                    acquire_private_corpus(
                        plan,
                        root,
                        Mock(return_value=offered),
                        get_token,
                        transport,
                        clock=lambda: NOW,
                        pacer=pacer(),
                    )
            self.assertFalse(root.exists())
        get_token.assert_not_called()
        transport.assert_not_called()

    def test_mock_private_corpus_binds_permission_and_never_persists_bearer(self) -> None:
        plan = prepare_corpus((INFY,), master(INFY), {"INFY": REVIEW})
        token_text = "test-private-analytics-token"
        get_token = Mock(return_value=AnalyticsToken(SecretStr(token_text)))

        def reply(url: str, headers: dict[str, str], limit: int) -> bytes:
            self.assertIn("/NSE_EQ%7CINE009A01021/minutes/5/", url)
            self.assertEqual(headers["Authorization"], f"Bearer {token_text}")
            first = url.rsplit("/", 1)[1]
            self.assertGreater(limit, 0)
            return response(candle(f"{first}T09:15:00+05:30"))

        transport = Mock(side_effect=reply)
        with TemporaryDirectory() as temp:
            root = (Path(temp) / "private").resolve()
            grant = PrivateResearchGrant(
                plan.sha256,
                "b" * 64,
                root,
                NOW,
                NOW + timedelta(days=1),
                "PRIVATE_HISTORICAL_RESEARCH",
            )
            authority = Mock(return_value=grant)
            corpus = acquire_private_corpus(
                plan,
                root,
                authority,
                get_token,
                transport,
                clock=lambda: NOW,
                pacer=pacer(),
            )
            self.assertFalse(corpus.data_is_synthetic)
            history = corpus.history("INFY")
            assert history is not None
            self.assertEqual(len(history.dataset(standard_window(END, 12)).series.bars), 12)
            self.assertEqual(len(history.dataset(standard_window(END, 6)).series.bars), 6)
            self.assertEqual(corpus.private_output(root / "reports"), root / "reports")
            with self.assertRaisesRegex(ValueError, "UPSTOX_OUTPUT_OUTSIDE_PRIVATE_CORPUS"):
                corpus.private_output(root.parent / "reports")
            self.assertTrue(
                all(token_text.encode() not in path.read_bytes() for path in root.glob("*.json"))
            )
            authority.return_value = None
            with self.assertRaisesRegex(ValueError, "UPSTOX_PRIVATE_ACCESS_DENIED"):
                corpus.history("INFY")
        self.assertEqual(transport.call_count, 12)
        get_token.assert_called_once()

    def test_explicit_auction_exclusions_cannot_remove_continuous_candles(self) -> None:
        continuous = datetime.fromisoformat(f"{MONTHS[0].start}T09:15:00+05:30").astimezone(
            NOW.tzinfo
        )
        with self.assertRaisesRegex(ValueError, "UPSTOX_AUCTION_SCOPE_MISMATCH"):
            replace(REVIEW, auction_starts=(continuous,))

    def test_running_corpus_blocks_competing_requests_then_releases_on_close(self) -> None:
        plan = prepare_corpus((INFY,), master(INFY), {"INFY": REVIEW})
        read = Mock(side_effect=fixture)
        with TemporaryDirectory() as temp:
            root = Path(temp).resolve()
            with _corpus_lock(root):
                with self.assertRaisesRegex(ValueError, "UPSTOX_CORPUS_IN_USE"):
                    rehearse_corpus(plan, root, read, clock=lambda: NOW, pacer=pacer())
                read.assert_not_called()
            rehearse_corpus(plan, root, read, clock=lambda: NOW, pacer=pacer())
            self.assertEqual(read.call_count, 12)

    def test_withdrawal_during_provider_read_prevents_gap_and_completion_writes(self) -> None:
        plan = prepare_corpus((INFY,), master(INFY), {"INFY": REVIEW})
        with TemporaryDirectory() as temp:
            root = (Path(temp) / "private").resolve()
            grant = PrivateResearchGrant(
                plan.sha256,
                "b" * 64,
                root,
                NOW,
                NOW + timedelta(days=1),
                "PRIVATE_HISTORICAL_RESEARCH",
            )
            authority = Mock(return_value=grant)

            def reply(_url: str, _headers: dict[str, str], _limit: int) -> bytes:
                authority.return_value = None
                return response()

            with self.assertRaisesRegex(ValueError, "UPSTOX_PRIVATE_ACCESS_DENIED"):
                acquire_private_corpus(
                    plan,
                    root,
                    authority,
                    lambda: AnalyticsToken(SecretStr("mock")),
                    reply,
                    clock=lambda: NOW,
                    pacer=pacer(),
                )
            self.assertEqual({path.name for path in root.glob("*.json")}, {"plan.json"})
