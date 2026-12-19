"""Offline test of the bounded private pilot with invented candles and a fake token."""

import json
import sys
import unittest
import warnings
from datetime import UTC, datetime, time, timedelta
from getpass import GetPassWarning
from hashlib import sha256
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import MagicMock, patch

from pydantic import SecretStr

from strategy_engine.backtest.dataset import NSE
from strategy_engine.phase1460b import upstox_infy_pilot as pilot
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
    def test_console_publishes_complete_mock_pilot_receipt(self) -> None:
        stdout, stderr = _Console(), _Console()
        with TemporaryDirectory() as directory:
            state = Path(directory) / "pilot"
            with (
                patch.object(pilot, "STATE", state),
                patch.multiple(
                    sys, argv=["upstox_infy_pilot"], stdin=_Console(), stdout=stdout, stderr=stderr
                ),
                patch.object(pilot, "datetime", wraps=datetime) as clock,
                patch.object(pilot, "getpass", autospec=True, return_value="fake-analytics-token"),
                patch.object(
                    pilot, "_read_https", autospec=True, side_effect=[MASTER, _response()]
                ) as read,
                patch(
                    "strategy_engine.phase1460b.upstox_infy_pilot.subprocess.run", autospec=True
                ) as native,
            ):
                clock.now.return_value = NOW
                exit_code = pilot.main()

            native.assert_not_called()
            self.assertEqual(read.call_count, 2)
            self.assertEqual(exit_code, 0, stderr.getvalue())
            self.assertEqual(stderr.getvalue(), "")
            self.assertEqual(
                {path.name for path in state.iterdir()}, {"attempt.json", "result.json"}
            )
            claim = json.loads((state / "attempt.json").read_bytes())
            self.assertEqual(
                claim, {"claimed_at_utc": NOW.isoformat(), "source": "UPSTOX_V3_INFY_PILOT"}
            )
            raw = (state / "result.json").read_bytes()

        receipt = json.loads(raw)
        self.assertEqual((receipt["status"], receipt["stage"]), ("PASS", "COMPLETE"))
        self.assertEqual((receipt["sessions"], receipt["bar_count"]), (5, 360))
        self.assertEqual(receipt["historical_requests_attempted"], 1)
        self.assertFalse(receipt["genuine_qualification"])
        self.assertEqual(
            [row["strategy"] for row in receipt["strategies"]], [f"S{i:02}" for i in range(1, 7)]
        )
        self.assertIn(
            f"UPSTOX_INFY_PILOT_RECEIPT Status=PASS SHA256={sha256(raw).hexdigest()}",
            stdout.getvalue().splitlines(),
        )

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


class _Console(StringIO):
    def isatty(self) -> bool:
        return True


class UpstoxInfyPilotDiagnosticTest(unittest.TestCase):
    def setUp(self) -> None:
        self.state = Path(self.enterContext(TemporaryDirectory())) / "pilot"
        self.stdin, self.stdout, self.stderr = _Console(), _Console(), _Console()
        self.enterContext(patch.object(pilot, "STATE", self.state))
        self.enterContext(
            patch.multiple(
                sys,
                argv=["upstox_infy_pilot"],
                stdin=self.stdin,
                stdout=self.stdout,
                stderr=self.stderr,
            )
        )
        self.enterContext(patch.object(pilot, "datetime", wraps=datetime)).now.return_value = NOW
        self.getpass = self.enterContext(
            patch.object(pilot, "getpass", autospec=True, return_value="fake-analytics-token")
        )
        self.run_pilot = self.enterContext(patch.object(pilot, "_pilot", autospec=True))
        self.read_https = self.enterContext(patch.object(pilot, "_read_https", autospec=True))

    def assert_failure(self, code: int, label: str) -> None:
        self.stderr.seek(0)
        self.stderr.truncate()
        self.assertEqual(pilot.main(), code)
        self.assertEqual(self.stderr.getvalue(), f"UPSTOX_INFY_PILOT_{label}\n")
        self.assertNotIn("fake-analytics-token", self.stdout.getvalue())
        self.run_pilot.assert_not_called()
        self.read_https.assert_not_called()

    def test_any_redirected_console_stream_is_rejected_before_setup(self) -> None:
        for stream in (self.stdin, self.stdout, self.stderr):
            with self.subTest(stream=stream), patch.object(stream, "isatty", return_value=False):
                self.assert_failure(10, "INTERACTIVE_CONSOLE_REQUIRED")
        self.assertFalse(self.state.exists())
        self.getpass.assert_not_called()

    def test_arguments_are_rejected_before_requesting_masked_input(self) -> None:
        with patch.object(sys, "argv", ["upstox_infy_pilot", "extra-argument"]):
            self.assert_failure(2, "ARGS_REJECTED")
        self.assertFalse(self.state.exists())
        self.getpass.assert_not_called()

    def test_masking_warning_stops_fallback_before_claim(self) -> None:
        def warn_on_fallback(_: str) -> str:
            warnings.warn("mock prompt cannot mask input", GetPassWarning, stacklevel=2)
            self.fail("getpass fallback would read from unmasked input")

        self.getpass.side_effect = warn_on_fallback
        self.assert_failure(11, "MASKED_INPUT_UNAVAILABLE")
        self.getpass.assert_called_once()
        self.assertFalse((self.state / "attempt.json").exists())

    def test_masked_read_interruptions_errors_and_invalid_tokens(self) -> None:
        cases = (
            (EOFError("fake-analytics-token"), "MASKED_INPUT_INTERRUPTED"),
            (KeyboardInterrupt(), "MASKED_INPUT_INTERRUPTED"),
            (OSError("fake-analytics-token"), "MASKED_INPUT_UNAVAILABLE"),
            ("", "MASKED_INPUT_INVALID"),
            ("fake-analytics-token\n", "MASKED_INPUT_INVALID"),
        )
        for outcome, label in cases:
            with self.subTest(label=label):
                self.getpass.side_effect = outcome if isinstance(outcome, BaseException) else None
                self.getpass.return_value = outcome if isinstance(outcome, str) else "unused"
                self.assert_failure(11, label)
                self.assertFalse((self.state / "attempt.json").exists())
        self.assertEqual(self.getpass.call_count, len(cases))

    def test_any_existing_claim_result_or_pending_result_is_untouched(self) -> None:
        for index, name in enumerate(("attempt.json", "result.json", "result.json.pending")):
            state = self.state / str(index)
            state.mkdir(parents=True)
            evidence = state / name
            evidence.write_bytes(b"preserved evidence")
            with self.subTest(name=name), patch.object(pilot, "STATE", state):
                self.assert_failure(12, "ALREADY_CLAIMED")
            self.assertEqual(evidence.read_bytes(), b"preserved evidence")
            self.assertEqual(list(state.iterdir()), [evidence])
        self.getpass.assert_not_called()

    def test_claim_directory_creation_failure_prevents_prompt(self) -> None:
        self.state.write_bytes(b"existing blocking file")
        self.assert_failure(12, "CLAIM_STORAGE_UNAVAILABLE")
        self.assertEqual(self.state.read_bytes(), b"existing blocking file")
        self.getpass.assert_not_called()

    def test_exclusive_claim_race_preserves_the_other_claim(self) -> None:
        claim = self.state / "attempt.json"
        open_file = Path.open

        def competing_claim(path: Path, mode: str) -> None:
            self.assertEqual((path, mode), (claim, "xb"))
            with open_file(path, mode) as stream:
                stream.write(b"other claimant")
            raise FileExistsError("fake-analytics-token")

        with patch.object(Path, "open", autospec=True, side_effect=competing_claim):
            self.assert_failure(12, "ALREADY_CLAIMED")
        self.getpass.assert_called_once()
        self.assertEqual(claim.read_bytes(), b"other claimant")
        self.assertEqual(list(self.state.iterdir()), [claim])

    def test_claim_write_failure_stops_before_pilot(self) -> None:
        claim = self.state / "attempt.json"
        with patch.object(Path, "open", autospec=True) as open_claim:
            stream = open_claim.return_value.__enter__.return_value
            stream.write.side_effect = OSError("fake-analytics-token")
            self.assert_failure(12, "CLAIM_WRITE_FAILED")
            open_claim.assert_called_once_with(claim, "xb")
        self.getpass.assert_called_once()
        self.assertFalse((self.state / "result.json").exists())


if __name__ == "__main__":
    unittest.main()
