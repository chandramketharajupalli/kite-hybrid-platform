"""Offline test of the bounded private pilot with invented candles and a fake token."""

import json
import unittest
from datetime import UTC, datetime, time, timedelta
from unittest.mock import MagicMock, patch

from pydantic import SecretStr

from strategy_engine.backtest.dataset import NSE
from strategy_engine.phase1460b.upstox_history import AnalyticsToken
from strategy_engine.phase1460b.upstox_infy_pilot import (
    MASTER_URL,
    _pilot,
    _read_https,
    _sessions,
)
from strategy_engine.phase1460b.upstox_pilot_evaluation import PILOT_DATES

MASTER = json.dumps(
    [
        {
            "instrument_key": "NSE_EQ|INE009A01021",
            "trading_symbol": "INFY",
            "exchange": "NSE",
            "segment": "NSE_EQ",
            "instrument_type": "EQ",
            "isin": "INE009A01021",
            "exchange_token": "1594",
        }
    ]
).encode()
NOW = datetime(2026, 12, 20, tzinfo=UTC)


def _response(missing: bool = False, unexpected: bool = False) -> bytes:
    starts = [
        session.start.astimezone(NSE) + timedelta(minutes=5 * i)
        for session in _sessions()
        for i in range(72)
    ]
    if missing:
        starts.pop(12)
    extra = time(9, 10) if unexpected else time(15, 30)
    starts.append(datetime.combine(PILOT_DATES[-1], extra, NSE))
    bars = [[t.isoformat(), 100, 102, 98, 99, 1000, 0] for t in reversed(starts)]
    return json.dumps({"status": "success", "data": {"candles": bars}}).encode()


class UpstoxInfyPilotTest(unittest.TestCase):
    def test_bounded_mock_evaluates_all_six_without_raw_data_in_receipt(self) -> None:
        calls = []

        def read(url: str, headers: dict[str, str], limit: int) -> bytes:
            self.assertGreater(limit, 0)
            calls.append(url)
            if url == MASTER_URL:
                self.assertNotIn("Authorization", headers)
                return MASTER
            self.assertEqual(headers["Authorization"], "Bearer fake-analytics-token")
            return _response()

        receipt: dict[str, object] = {}
        _pilot(AnalyticsToken(SecretStr("fake-analytics-token")), NOW, read, receipt)
        self.assertEqual(
            calls,
            [
                MASTER_URL,
                "https://api.upstox.com/v3/historical-candle/"
                "NSE_EQ%7CINE009A01021/minutes/5/2026-11-20/2026-11-16",
            ],
        )
        self.assertEqual(receipt["continuous_bars"], 360)
        self.assertEqual(receipt["auction_buckets_excluded"], 1)
        strategies = receipt["strategies"]
        assert isinstance(strategies, list)
        self.assertEqual([row["strategy"] for row in strategies], [f"S{i:02}" for i in range(1, 7)])
        self.assertIs(receipt["genuine_qualification"], False)
        self.assertNotIn("fake-analytics-token", json.dumps(receipt))
        self.assertNotIn("candles", receipt)

    def test_missing_and_unexpected_coverage_never_run_strategies(self) -> None:
        for missing, unexpected in ((True, False), (False, True)):
            with self.subTest(missing=missing, unexpected=unexpected):
                receipt: dict[str, object] = {}
                payload = _response(missing, unexpected)

                def read(
                    url: str, _headers: dict[str, str], _limit: int, body: bytes = payload
                ) -> bytes:
                    return MASTER if url == MASTER_URL else body

                with self.assertRaisesRegex(ValueError, "PILOT_CANDLE_GRID_MISMATCH"):
                    _pilot(AnalyticsToken(SecretStr("fake-analytics-token")), NOW, read, receipt)
                self.assertEqual(receipt["stage"], "COVERAGE")
                self.assertEqual(receipt["historical_requests_attempted"], 1)
                self.assertNotIn("strategies", receipt)

    def test_master_mismatch_blocks_historical_read(self) -> None:
        calls = []

        def read(url: str, _headers: dict[str, str], _limit: int) -> bytes:
            calls.append(url)
            return MASTER.replace(b"INFY", b"OTHER")

        with self.assertRaisesRegex(ValueError, "UPSTOX_CASH_IDENTITY_MISMATCH"):
            _pilot(AnalyticsToken(SecretStr("fake-analytics-token")), NOW, read, {})
        self.assertEqual(calls, [MASTER_URL])

    @patch("strategy_engine.phase1460b.upstox_infy_pilot.subprocess.run")
    def test_redirect_is_rejected_and_bearer_stays_in_local_stdin(self, run: MagicMock) -> None:
        run.return_value = MagicMock(returncode=0, stdout=b"\n302")
        headers = {"Authorization": "Bearer fake-analytics-token"}
        with (
            patch.dict("os.environ", {"SystemRoot": r"C:\Windows"}),
            self.assertRaisesRegex(
                ValueError,
                "PILOT_RESPONSE_REJECTED",
            ),
        ):
            _read_https("https://api.upstox.com/mock-history", headers, 1024)
        run.assert_called_once()
        args, kwargs = run.call_args
        self.assertNotIn("fake-analytics-token", repr(args))
        self.assertIn(b"fake-analytics-token", kwargs["input"])
        self.assertEqual(kwargs["env"], {"SystemRoot": r"C:\Windows"})


if __name__ == "__main__":
    unittest.main()
