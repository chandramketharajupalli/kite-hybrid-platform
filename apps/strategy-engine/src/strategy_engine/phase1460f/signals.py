"""Frozen research definitions -> existing SignalEvent.v1 -> Java paper admission wrapper."""

import hashlib
import json
import re
from datetime import UTC, datetime
from decimal import Decimal
from uuid import UUID

from strategy_engine.backtest.dataset import NSE, digest
from strategy_engine.domain import SignalEvent
from strategy_engine.phase14.engine import FIVE, Series
from strategy_engine.phase14.universe import normalize, records
from strategy_engine.phase1415.hardening import ROOT, frozen_policy
from strategy_engine.phase1415.strategies import entry_signal, registry
from strategy_engine.phase1460b.causal import ROUTE_VERSION

UNIVERSE_HASH = "1f5846c7caa4a0d7c265d054b90e292b16f2d1e0159ee87e27281878b2c2e16d"
POLICY_HASH = "aaf9b9eeebf23816728174b99a8dec2584205a9d12b9d7bf131c645df9ffedde"
# A separately preserved metadata asset avoids changing historical CSV checkout normalization.
PAPER_UNIVERSE = ROOT / "apps/trading-core/src/main/resources/paper/frozen-universe.csv"


def synthetic_instrument(symbol: str) -> str:
    """Matches Java UUID.nameUUIDFromBytes; MD5 here assigns an ID, not integrity/authentication."""
    raw = hashlib.md5(f"SYNTHETIC_ONLY:NSE:{symbol}".encode(), usedforsecurity=False).digest()
    return str(UUID(bytes=raw, version=3))


def export_fixture_signal(
    series: Series,
    strategy_id: str,
    *,
    account_id: str,
    scenario: str,
    signal_id: str,
    event_id: str,
    quantity: int,
    now: datetime,
    expires_at: datetime,
    cash_bound: Decimal,
    history_months: int,
    qualification_fingerprint: str,
) -> dict[str, object] | None:
    """Export only; the caller supplies separate reviewed qualification evidence."""
    if not series.synthetic:
        raise ValueError("SYNTHETIC_SIGNALS_ONLY")
    if now.tzinfo != UTC or expires_at.tzinfo != UTC or expires_at <= now:
        raise ValueError("UTC_AND_FUTURE_EXPIRY_REQUIRED")
    if history_months not in (6, 12):
        raise ValueError("FROZEN_WINDOWS_REQUIRED")
    if re.fullmatch(r"[0-9a-f]{64}", qualification_fingerprint) is None:
        raise ValueError("EXTERNAL_QUALIFICATION_BINDING_REQUIRED")
    if re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}", scenario) is None:
        raise ValueError("BOUNDED_SCENARIO_REQUIRED")
    if not cash_bound.is_finite() or cash_bound < 0:
        raise ValueError("INVALID_RESERVATION_CONTRACT")
    exponent = cash_bound.as_tuple().exponent
    if (
        not isinstance(exponent, int)
        or len(cash_bound.as_tuple().digits) > 36
        or abs(exponent) > 18
    ):
        raise ValueError("INVALID_RESERVATION_CONTRACT")
    definitions = {definition.identifier: definition for definition in registry()}
    if strategy_id not in definitions:
        raise ValueError("FROZEN_STRATEGY_REQUIRED")
    definition = definitions[strategy_id]
    members, duplicates = normalize(records(PAPER_UNIVERSE))
    if (
        hashlib.sha256(PAPER_UNIVERSE.read_bytes()).hexdigest() != UNIVERSE_HASH
        or duplicates
        or len(members) != 1115
        or series.symbol not in {member["symbol"] for member in members}
        or digest(frozen_policy().model_dump_json()) != POLICY_HASH
    ):
        raise ValueError("FROZEN_RESEARCH_BINDING_REQUIRED")
    # Select only information already complete at now, and never mix sessions or bridge gaps.
    completed = tuple(bar for bar in series.bars if bar.end <= now)
    if not completed:
        return None
    last = completed[-1]
    sessions = tuple(
        session for session in series.sessions if session.start <= last.start < session.end
    )
    if len(sessions) != 1:
        raise ValueError("EXPLICIT_SESSION_REQUIRED")
    session = sessions[0]
    if now >= session.end:
        return None
    if strategy_id == "S06" and (
        session.start.astimezone(NSE).strftime("%H:%M") != "09:15"
        or session.end - session.start < 4 * FIVE
    ):
        raise ValueError("OPENING_RANGE_REQUIRES_REGULAR_SESSION")
    bars = tuple(bar for bar in completed if session.start <= bar.start and bar.end <= session.end)
    if (
        bars[0].start != session.start
        or now - last.end >= FIVE
        or any(left.end != right.start for left, right in zip(bars, bars[1:], strict=False))
    ):
        raise ValueError("CONTIGUOUS_COMPLETED_BARS_REQUIRED")
    if not entry_signal(bars, definition):
        return None
    event = SignalEvent.model_validate(
        {
            "schema_version": 1,
            "event_id": event_id,
            "event_type": "SignalEvent",
            "event_timestamp": last.end.isoformat().replace("+00:00", "Z"),
            "payload": {
                "signal_id": signal_id,
                "strategy_id": definition.identifier,
                "instrument_id": synthetic_instrument(series.symbol),
                "side": "BUY",
                "quantity": quantity,
                "reference_price": format(last.close, "f"),
            },
        }
    )
    return {
        "schema_version": 1,
        "event_type": "PaperSignalRequest",
        "scope": "SYNTHETIC_ONLY",
        "account_id": str(UUID(account_id)),
        "scenario": scenario,
        "signal_event": json.loads(event.to_wire_json()),
        "strategy_version": definition.version,
        "strategy_fingerprint": definition.fingerprint,
        "expires_at": expires_at.isoformat().replace("+00:00", "Z"),
        "cash_bound": format(cash_bound, "f"),
        "indicator_warmup_complete": True,
        "research": {
            "route_version": ROUTE_VERSION,
            "execution_version": "Phase1418BCausalExecution.v1",
            "universe_fingerprint": UNIVERSE_HASH,
            "policy_fingerprint": POLICY_HASH,
            "hypothesis_family_size": 13380,
            "history_window_months": history_months,
        },
        "qualification_fingerprint": qualification_fingerprint,
    }
