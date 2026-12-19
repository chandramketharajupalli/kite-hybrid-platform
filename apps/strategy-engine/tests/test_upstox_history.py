import json
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import Mock

from pydantic import SecretStr

from strategy_engine.backtest.dataset import NSE, Calendar, digest
from strategy_engine.phase1415.research import standard_window
from strategy_engine.phase1460b.upstox_history import (
    AnalyticsToken,
    CandleRequest,
    DateRange,
    StartPacer,
    acquire_mock_history,
    calendar_months,
    normalize_candles,
    plan_upstox,
)
from strategy_engine.phase1460b.upstox_instruments import CashIdentity, InstrumentBinding

END = datetime(2026, 12, 1, tzinfo=NSE).astimezone(UTC)
NOW = END + timedelta(minutes=15)
BINDING = InstrumentBinding(
    CashIdentity("INFY", "NSE", "INE009A01021", "INFY"),
    instrument_key="NSE_EQ|INE009A01021",
    exchange_token="900001",
    master_sha256="a" * 64,
)


def candle(stamp: str = "2024-02-29T09:15:00+05:30") -> list[object]:
    return [stamp, 100.1234567891, 102.25, 99.75, 101.50, 325, 0]


def response(*rows: list[object]) -> bytes:
    return json.dumps({"status": "success", "data": {"candles": rows}}).encode("utf-8")


def fixture_calendar(span: DateRange, *, known: bool = True) -> Calendar:
    version, source = "upstox-fixture-v1", "Fabricated Upstox test calendar"
    status = "EXPECTED_SESSION" if known else "UNKNOWN_SESSION"
    active = [{"open": "09:15", "close": "09:20"}] if known else []
    session_text = "Session[open=09:15, close=09:20]" if known else ""
    days = [{"date": span.start, "status": status, "sessions": active}]
    detail = [f"{span.start}=Day[status={status}, sessions=[{session_text}]]\n"]
    for day in span.days()[1:]:
        days.append({"date": day, "status": "NON_TRADING_DAY", "sessions": []})
        detail.append(f"{day}=Day[status=NON_TRADING_DAY, sessions=[]]\n")
    return Calendar.model_validate(
        {
            "version": version,
            "source": source,
            "fingerprint": digest(f"{version}\n{source}\n" + "".join(detail)),
            "days": days,
        }
    )


class FakeClock:
    def __init__(self) -> None:
        self.seconds = 0.0
        self.sleeps: list[float] = []

    def monotonic(self) -> float:
        return self.seconds

    def sleep(self, seconds: float) -> None:
        self.sleeps.append(seconds)
        self.seconds += seconds


class UpstoxHistoryTests(TestCase):
    def test_calendar_months_cover_each_date_once_through_leap_day(self) -> None:
        span = DateRange(date(2024, 1, 17), date(2024, 4, 2))
        chunks = tuple(calendar_months(span))
        self.assertEqual(
            chunks,
            (
                DateRange(date(2024, 1, 17), date(2024, 2, 1)),
                DateRange(date(2024, 2, 1), date(2024, 3, 1)),
                DateRange(date(2024, 3, 1), date(2024, 4, 1)),
                DateRange(date(2024, 4, 1), date(2024, 4, 2)),
            ),
        )
        covered = [
            chunk.start + timedelta(days=offset)
            for chunk in chunks
            for offset in range((chunk.end - chunk.start).days)
        ]
        self.assertEqual(
            covered,
            [span.start + timedelta(days=offset) for offset in range((span.end - span.start).days)],
        )

    def test_frozen_plan_counts_months_once_for_both_windows(self) -> None:
        plan = plan_upstox(END)
        self.assertEqual(plan["mode"], "OFFLINE_PLAN")
        self.assertEqual(plan["permitted_historical_requests"], 0)
        self.assertEqual(plan["interval"], "minutes/5")
        self.assertEqual(plan["symbols"], 1_115)
        self.assertEqual(plan["evaluations"], 13_380)
        self.assertEqual(plan["historical_requests_if_all_symbols_map"], 13_380)
        self.assertEqual(
            plan["windows"],
            [
                {
                    "months": 6,
                    "from_date_inclusive_ist": "2026-06-01",
                    "to_date_inclusive_ist": "2026-11-30",
                },
                {
                    "months": 12,
                    "from_date_inclusive_ist": "2025-12-01",
                    "to_date_inclusive_ist": "2026-11-30",
                },
            ],
        )
        partitions = plan["partitions"]
        self.assertIsInstance(partitions, list)
        assert isinstance(partitions, list)
        self.assertEqual(len(partitions), 12)
        self.assertEqual(partitions[0]["from_date_inclusive_ist"], "2025-12-01")
        self.assertEqual(partitions[-1]["to_date_inclusive_ist"], "2026-11-30")

    def test_request_encodes_key_then_interval_then_inclusive_to_and_from_dates(self) -> None:
        request = CandleRequest(BINDING, DateRange(date(2024, 2, 1), date(2024, 3, 1)))
        token_text = "TEST_ONLY_ANALYTICS_TOKEN"
        token = AnalyticsToken(SecretStr(token_text))
        self.assertEqual(
            request.url,
            "https://api.upstox.com/v3/historical-candle/"
            "NSE_EQ%7CINE009A01021/minutes/5/2024-02-29/2024-02-01",
        )
        self.assertEqual(
            request.headers(token),
            {"Accept": "application/json", "Authorization": f"Bearer {token_text}"},
        )
        self.assertNotIn(token_text, repr(token))
        self.assertNotIn(token_text, request.url)
        with self.assertRaises(ValueError):
            CandleRequest(BINDING, DateRange(date(2024, 2, 29), date(2024, 3, 2)))
        with self.assertRaises(ValueError):
            AnalyticsToken(SecretStr("fixture\r\nInjected-Header"))

    def test_descending_provider_rows_become_ascending_utc_decimal_candles(self) -> None:
        span = DateRange(date(2024, 2, 29), date(2024, 3, 1))
        later = candle("2024-02-29T09:20:00+05:30")
        bars = normalize_candles(response(later, candle()), span)

        self.assertEqual(
            tuple(bar.start for bar in bars),
            (datetime(2024, 2, 29, 3, 45, tzinfo=UTC), datetime(2024, 2, 29, 3, 50, tzinfo=UTC)),
        )
        self.assertIs(bars[0].start.tzinfo, UTC)
        self.assertEqual(bars[0].open, Decimal("100.1234567891"))
        self.assertIsInstance(bars[0].open, Decimal)
        self.assertEqual(bars[0].high, Decimal("102.25"))
        self.assertEqual(bars[0].low, Decimal("99.75"))
        self.assertEqual(bars[0].close, Decimal("101.50"))
        self.assertEqual(bars[0].volume, 325)
        self.assertEqual(bars[0].end, bars[1].start)

    def test_bad_shape_duplicate_and_out_of_range_evidence_fail_closed(self) -> None:
        span = DateRange(date(2024, 2, 29), date(2024, 3, 1))
        row = candle()
        examples = {
            "malformed-body": b"{",
            "duplicate-key": b'{"status":"error","status":"success","data":{"candles":[]}}',
            "provider-error": b'{"status":"error","errors":[{"message":"fixture-error-sentinel"}]}',
            "missing-column": response(row[:-1]),
            "duplicate-candle": response(row, row.copy()),
            "duplicate-equivalent-instant": response(row, candle("2024-02-29T03:45:00Z")),
            "before-range": response(candle("2024-02-28T09:15:00+05:30")),
            "exclusive-end": response(candle("2024-03-01T09:15:00+05:30")),
            "misaligned": response(candle("2024-02-29T09:16:00+05:30")),
            "no-timezone": response(candle("2024-02-29T09:15:00")),
            "invalid-ohlc": response([*row[:2], 98, *row[3:]]),
            "boolean-volume": response([*row[:5], True, row[6]]),
            "cash-open-interest": response([*row[:6], 7]),
            "non-finite-price": response([row[0], float("nan"), *row[2:]]),
        }
        for reason, payload in examples.items():
            with self.subTest(reason=reason):
                with self.assertRaises(ValueError) as caught:
                    normalize_candles(payload, span)
                self.assertNotIn("fixture-error-sentinel", str(caught.exception))

    def test_fake_pacer_enforces_a_rolling_start_limit(self) -> None:
        clock = FakeClock()
        pacer = StartPacer(clock.monotonic, clock.sleep)
        starts = []
        for _ in range(9):
            pacer.wait()
            starts.append(clock.seconds)

        self.assertEqual(starts[0], 0)
        self.assertTrue(clock.sleeps)
        self.assertTrue(all(delay > 0 for delay in clock.sleeps))
        for first, second in zip(starts, starts[1:], strict=False):
            self.assertGreaterEqual(second - first, 1.0)

        prior_sleep_count = len(clock.sleeps)
        clock.seconds += 1_801
        pacer.wait()
        self.assertEqual(len(clock.sleeps), prior_sleep_count)

    def test_two_windows_share_monthly_acquisition_and_checkpoints(self) -> None:
        span = DateRange(date(2025, 12, 1), date(2026, 12, 1))
        months = tuple(calendar_months(span))
        calendars = tuple(fixture_calendar(month) for month in months)
        clock = FakeClock()
        reads: list[tuple[DateRange, float]] = []

        def read(request: CandleRequest) -> bytes:
            reads.append((request.span, clock.seconds))
            return response(candle(f"{request.span.start.isoformat()}T09:15:00+05:30"))

        with TemporaryDirectory() as temporary:
            destination = Path(temporary) / "normalized"
            history = acquire_mock_history(
                BINDING,
                span,
                calendars,
                destination,
                read,
                now=NOW,
                pacer=StartPacer(clock.monotonic, clock.sleep),
            )
            self.assertEqual([month for month, _ in reads], list(months))
            self.assertEqual(len(reads), 12)
            self.assertEqual([started for _, started in reads], list(range(12)))
            self.assertEqual(len(tuple(destination.glob("*.json"))), 12)
            self.assertEqual(len(tuple(destination.iterdir())), 12)
            self.assertTrue(all(chunk.series.synthetic for chunk in history.chunks))

            short = history.dataset(standard_window(END, 6))
            long = history.dataset(standard_window(END, 12))
            self.assertEqual(len(long.series.bars), 12)
            self.assertEqual(len(short.series.bars), 6)
            self.assertEqual(short.series.bars, long.series.bars[6:])
            self.assertTrue(
                all(
                    left is right
                    for left, right in zip(
                        short.series.bars,
                        long.series.bars[6:],
                        strict=True,
                    )
                )
            )
            self.assertEqual(long.series.quality(), ((), ()))
            self.assertEqual(short.series.quality(), ((), ()))
            self.assertEqual(short.series.symbol, "INFY")
            self.assertEqual(short.series.master_hash, BINDING.master_sha256)
            self.assertTrue(short.series.synthetic and long.series.synthetic)

            never_read = Mock(side_effect=AssertionError("checkpoint must supply the candles"))
            never_sleep = Mock(side_effect=AssertionError("checkpoint replay must not pace a read"))
            replay = acquire_mock_history(
                BINDING,
                span,
                calendars,
                destination,
                never_read,
                now=NOW + timedelta(minutes=5),
                pacer=StartPacer(clock.monotonic, never_sleep),
            )
            self.assertEqual(replay, history)
            self.assertEqual(replay.dataset(standard_window(END, 6)), short)
            never_read.assert_not_called()
            never_sleep.assert_not_called()

    def test_missing_candle_creates_no_accepted_chunk_and_bad_calendar_reads_nothing(self) -> None:
        span = DateRange(date(2026, 11, 1), date(2026, 12, 1))
        read = Mock(return_value=response())
        clock = FakeClock()
        with TemporaryDirectory() as temporary:
            destination = Path(temporary) / "normalized"
            with self.assertRaises(ValueError):
                acquire_mock_history(
                    BINDING,
                    span,
                    (fixture_calendar(span, known=False),),
                    destination,
                    read,
                    now=NOW,
                    pacer=StartPacer(clock.monotonic, clock.sleep),
                )
            read.assert_not_called()
            self.assertFalse(destination.exists())

            with self.assertRaises(ValueError):
                acquire_mock_history(
                    BINDING,
                    span,
                    (fixture_calendar(span),),
                    destination,
                    read,
                    now=NOW,
                    pacer=StartPacer(clock.monotonic, clock.sleep),
                )
            read.assert_called_once()
            self.assertEqual(tuple(destination.iterdir()), ())

    def test_resume_reuses_completed_chunk_after_the_next_fixture_read_fails(self) -> None:
        span = DateRange(date(2026, 10, 1), date(2026, 12, 1))
        october, november = calendar_months(span)
        calendars = (fixture_calendar(october), fixture_calendar(november))
        october_body = response(candle("2026-10-01T09:15:00+05:30"))
        november_body = response(candle("2026-11-01T09:15:00+05:30"))
        interrupted_read = Mock(side_effect=(october_body, OSError("fixture interrupted")))
        clock = FakeClock()
        with TemporaryDirectory() as temporary:
            destination = Path(temporary) / "normalized"
            with self.assertRaises(OSError):
                acquire_mock_history(
                    BINDING,
                    span,
                    calendars,
                    destination,
                    interrupted_read,
                    now=NOW,
                    pacer=StartPacer(clock.monotonic, clock.sleep),
                )
            self.assertEqual(
                [call.args[0].span for call in interrupted_read.call_args_list],
                [october, november],
            )
            (first_checkpoint,) = destination.iterdir()
            before = first_checkpoint.read_bytes()
            resumed_read = Mock(return_value=november_body)
            resumed = acquire_mock_history(
                BINDING,
                span,
                calendars,
                destination,
                resumed_read,
                now=NOW,
                pacer=StartPacer(clock.monotonic, clock.sleep),
            )

            resumed_read.assert_called_once_with(CandleRequest(BINDING, november))
            self.assertEqual(first_checkpoint.read_bytes(), before)
            self.assertEqual(len(tuple(destination.iterdir())), 2)
            self.assertEqual(
                [chunk.series.from_inclusive for chunk in resumed.chunks],
                [october.bounds()[0], november.bounds()[0]],
            )
