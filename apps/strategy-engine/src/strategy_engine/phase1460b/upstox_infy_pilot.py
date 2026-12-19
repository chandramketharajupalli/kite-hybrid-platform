"""One owner-attended, private Upstox Historical V3 pilot on existing research code."""

import json
import os
import subprocess
import sys
import warnings
from collections.abc import Callable
from datetime import UTC, datetime, time, timedelta
from getpass import GetPassWarning, getpass
from pathlib import Path
from urllib.parse import urlsplit

from pydantic import SecretStr

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import NSE
from strategy_engine.phase14.engine import Series, Session
from strategy_engine.phase1415.hardening import ROOT
from strategy_engine.phase1416.imports import canonical, publish, sha
from strategy_engine.phase1460b.upstox_history import (
    MAX_RESPONSE,
    USAGE_POLICY,
    AnalyticsToken,
    CandleRequest,
    DateRange,
    normalize_candles,
)
from strategy_engine.phase1460b.upstox_instruments import CashIdentity, bind_instrument
from strategy_engine.phase1460b.upstox_pilot_evaluation import (
    PILOT_CLOSE,
    PILOT_DATES,
    PILOT_OPEN,
    PILOT_SOURCE,
    check_pilot_costs,
    evaluate_pilot,
)

MASTER_URL = "https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz"
MASTER_LIMIT = 32 * 1024 * 1024
INFY = CashIdentity("INFY", "NSE", "INE009A01021", "INFY")
SPAN = DateRange(PILOT_DATES[0], PILOT_DATES[-1] + timedelta(days=1))
STATE = ROOT / "target" / "upstox-infy-private-pilot-20261116-20"
CALENDAR_SOURCE = "NSE_CMTR71775_CAS_V3_FAOP77239"
CAS_PRINT_STARTS = frozenset({time(15, 25), time(15, 30)})
EXIT_CONSOLE = 10
EXIT_MASKED_INPUT = 11
EXIT_CLAIM = 12

# Published fixed-as-of research costs. The combined exchange rate already includes IPFT.
PILOT_COSTS = IntradayCostSchedule.model_validate(
    {
        "version": "ZERODHA_NSE_EQ_INTRADAY_PILOT_20261220",
        "source_version": "ZERODHA_PUBLIC_CHARGES_20261220",
        "effective_from": "2026-12-20",
        "effective_to": "2026-12-21",
        "basis": "FIXED_AS_OF",
        "as_of": "2026-12-20",
        "scope": "NSE_CASH_SHARES_RESIDENT_RETAIL_FULL_CASH",
        "rounding": "EXACT_ACCRUAL_NOT_CONTRACT_NOTE",
        "stt_basis": "FLAT_ROUND_TRIP_AVERAGE",
        "brokerage_rate": "0.0003",
        "brokerage_cap": "20",
        "stt_rate": "0.00025",
        "exchange_rate": "0.0000307",
        "ipft_rate": "0",
        "sebi_rate": "0.000001",
        "gst_rate": "0.18",
        "stamp_rate": "0.00003",
    }
)

Read = Callable[[str, dict[str, str], int], bytes]


def _read_https(url: str, headers: dict[str, str], limit: int) -> bytes:
    target = urlsplit(url)
    if target.scheme != "https" or target.netloc not in ("assets.upstox.com", "api.upstox.com"):
        raise ValueError("PILOT_ENDPOINT_INVALID")
    system_root = os.environ.get("SystemRoot", "")
    if not system_root:
        raise ValueError("PILOT_WINDOWS_RUNTIME_REQUIRED")
    curl = Path(system_root) / "System32" / "curl.exe"
    # Keep the bearer out of the command line and curl's configuration files.
    config = "".join(
        f"header = {json.dumps(f'{key}: {value}')}\n" for key, value in headers.items()
    )
    response = subprocess.run(
        [
            str(curl),
            "-q",
            "--silent",
            "--proto",
            "=https",
            "--noproxy",
            "*",
            "--request",
            "GET",
            "--retry",
            "0",
            "--max-redirs",
            "0",
            "--connect-timeout",
            "10",
            "--max-time",
            "20",
            "--max-filesize",
            str(limit),
            "--write-out",
            r"\n%{http_code}",
            "--url",
            url,
            "--config",
            "-",
        ],
        input=config.encode("ascii"),
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
        env={"SystemRoot": system_root},
        timeout=25,
        check=False,
    )
    raw, _, status = response.stdout.rpartition(b"\n")
    if response.returncode != 0 or status != b"200":
        raise ValueError("PILOT_RESPONSE_REJECTED")
    if not 0 < len(raw) <= limit:
        raise ValueError("PILOT_RESPONSE_SIZE")
    return raw


def _sessions() -> tuple[Session, ...]:
    return tuple(
        Session(
            start=datetime.combine(day, PILOT_OPEN, NSE).astimezone(UTC),
            end=datetime.combine(day, PILOT_CLOSE, NSE).astimezone(UTC),
        )
        for day in PILOT_DATES
    )


def _pilot(
    token: AnalyticsToken,
    now: datetime,
    read: Read,
    receipt: dict[str, object],
) -> None:
    receipt["stage"] = "INSTRUMENT_MASTER"
    master = read(MASTER_URL, {"Accept-Encoding": "identity"}, MASTER_LIMIT)
    binding = bind_instrument(INFY, master)
    receipt["master_sha256"] = binding.master_sha256
    receipt["instrument_key"] = binding.instrument_key
    request = CandleRequest(binding, SPAN)

    receipt["stage"] = "HISTORICAL_RESPONSE"
    receipt["historical_requests_attempted"] = 1
    raw = read(request.url, request.headers(token) | {"Accept-Encoding": "identity"}, MAX_RESPONSE)
    receipt["response_sha256"] = sha(raw)
    receipt["stage"] = "COVERAGE"
    candles = normalize_candles(raw, SPAN)
    # Separate possible auction execution/reporting buckets from continuous trading.
    bars = tuple(bar for bar in candles if bar.start.astimezone(NSE).time() not in CAS_PRINT_STARTS)
    sessions = _sessions()
    start, end = SPAN.bounds()
    series = Series(
        symbol="INFY",
        instrument_token=binding.exchange_token,
        source=PILOT_SOURCE,
        synthetic=False,
        source_hash=sha(raw),
        master_hash=binding.master_sha256,
        calendar_hash=sha(
            canonical(
                {
                    "source": CALENDAR_SOURCE,
                    "sessions": [session.model_dump(mode="json") for session in sessions],
                }
            )
        ),
        as_of=now,
        from_inclusive=start,
        to_exclusive=end,
        # The issuer's filings and NSE's November adjustment circular were reviewed for this span.
        corporate_actions_reviewed=True,
        sessions=sessions,
        bars=bars,
    )
    missing, unexpected = series.quality()
    receipt.update(
        {
            "calendar": CALENDAR_SOURCE,
            "calendar_sha256": series.calendar_hash,
            "auction_buckets_excluded": len(candles) - len(bars),
            "continuous_bars": len(bars),
            "missing_bars": len(missing),
            "unexpected_bars": len(unexpected),
        }
    )
    if missing or unexpected:
        raise ValueError("PILOT_CANDLE_GRID_MISMATCH")
    receipt["stage"] = "STRATEGY_EVALUATION"
    receipt.update(evaluate_pilot(series, PILOT_COSTS))


def _masked_token() -> AnalyticsToken:
    with warnings.catch_warnings():
        warnings.simplefilter("error", GetPassWarning)
        return AnalyticsToken(SecretStr(getpass("Upstox Analytics Token (hidden): ")))


def _reject(code: str, exit_code: int = 2) -> int:
    print(f"UPSTOX_INFY_PILOT_{code}", file=sys.stderr, flush=True)
    return exit_code


def main() -> int:
    if len(sys.argv) != 1:
        return _reject("ARGS_REJECTED")
    try:
        interactive = all(
            stream is not None and stream.isatty() for stream in (sys.stdin, sys.stdout, sys.stderr)
        )
    except (OSError, ValueError):
        interactive = False
    if not interactive:
        return _reject("INTERACTIVE_CONSOLE_REQUIRED", EXIT_CONSOLE)

    try:
        check_pilot_costs(PILOT_COSTS)
    except ValueError:
        return _reject("COST_PRECHECK_REJECTED")
    if datetime.now(UTC) < SPAN.bounds()[1]:
        return _reject("SESSIONS_NOT_COMPLETE")

    claim = STATE / "attempt.json"
    result = STATE / "result.json"
    pending = result.with_suffix(".json.pending")
    try:
        STATE.mkdir(parents=True, exist_ok=True)
        if any(path.exists() or path.is_symlink() for path in (claim, result, pending)):
            return _reject("ALREADY_CLAIMED", EXIT_CLAIM)
    except OSError:
        return _reject("CLAIM_STORAGE_UNAVAILABLE", EXIT_CLAIM)

    print("UPSTOX_INFY_PILOT_BEGIN NSE:INFY 2026-11-16 through 2026-11-20 IST", flush=True)
    try:
        token = _masked_token()
    except (GetPassWarning, OSError):
        return _reject("MASKED_INPUT_UNAVAILABLE", EXIT_MASKED_INPUT)
    except (EOFError, KeyboardInterrupt):
        return _reject("MASKED_INPUT_INTERRUPTED", EXIT_MASKED_INPUT)
    except ValueError:
        return _reject("MASKED_INPUT_INVALID", EXIT_MASKED_INPUT)

    claimed_at = datetime.now(UTC)
    try:
        with claim.open("xb") as stream:
            stream.write(
                canonical({"claimed_at_utc": claimed_at.isoformat(), "source": PILOT_SOURCE})
            )
    except FileExistsError:
        return _reject("ALREADY_CLAIMED", EXIT_CLAIM)
    except (KeyboardInterrupt, OSError):
        return _reject("CLAIM_WRITE_FAILED", EXIT_CLAIM)

    receipt: dict[str, object] = {
        "schema_version": "UpstoxInfyPrivatePilot.v1",
        "status": "UNVERIFIED",
        "from_date_ist": SPAN.start.isoformat(),
        "to_date_ist": PILOT_DATES[-1].isoformat(),
        "usage_policy": USAGE_POLICY,
        "historical_requests_attempted": 0,
        "synthetic": False,
        "genuine_qualification": False,
    }
    try:
        _pilot(token, claimed_at, _read_https, receipt)
        receipt.update({"stage": "COMPLETE", "status": "PASS"})
    except (
        ArithmeticError,
        KeyboardInterrupt,
        OSError,
        RecursionError,
        subprocess.TimeoutExpired,
        ValueError,
    ):
        pass  # Only fixed stage names enter the receipt. Never print provider errors or payloads.
    finally:
        del token
    evidence = canonical(receipt)
    try:
        publish(result, evidence)
    except (OSError, ValueError):
        return _reject("RECEIPT_WRITE_FAILED")
    print(f"UPSTOX_INFY_PILOT_RECEIPT Status={receipt['status']} SHA256={sha(evidence)}")
    return 0 if receipt["status"] == "PASS" else 2


if __name__ == "__main__":
    raise SystemExit(main())
