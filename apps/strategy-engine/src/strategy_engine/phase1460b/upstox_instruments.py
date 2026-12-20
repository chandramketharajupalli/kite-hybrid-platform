"""Exact offline binding to a supplied Upstox BOD instrument master."""

import gzip
import hashlib
import io
import json
import re
import zlib
from collections import Counter
from collections.abc import Iterable
from dataclasses import dataclass

from strategy_engine.phase14.universe import normalize, records
from strategy_engine.phase1415.hardening import SYMBOL_COUNT, UNIVERSE

_CASH_TYPES = {"NSE": frozenset({"EQ"}), "BSE": frozenset({"A", "B"})}
_SYMBOL = re.compile(r"[A-Z0-9&._-]+(?: [A-Z0-9&._-]+)*")
_ISIN = re.compile(r"IN[A-Z0-9]{9}[0-9]")
_TOKEN = re.compile(r"[1-9][0-9]{0,9}")
_SHA256 = re.compile(r"[0-9a-f]{64}")
_MAX_MASTER_BYTES = 128 * 1024 * 1024
_FROZEN_UNIVERSE_SHA256 = "1f5846c7caa4a0d7c265d054b90e292b16f2d1e0159ee87e27281878b2c2e16d"


@dataclass(frozen=True)
class CashIdentity:
    label: str
    exchange: str
    isin: str
    trading_symbol: str

    def __post_init__(self) -> None:
        if (
            self.exchange not in _CASH_TYPES
            or not _ISIN.fullmatch(self.isin)
            or any(
                len(text) > 128 or not _SYMBOL.fullmatch(text)
                for text in (self.label, self.trading_symbol)
            )
        ):
            raise ValueError("UPSTOX_INVALID_CASH_IDENTITY")


@dataclass(frozen=True)
class InstrumentBinding:
    identity: CashIdentity
    instrument_key: str
    exchange_token: str
    master_sha256: str

    def __post_init__(self) -> None:
        if (
            self.instrument_key != f"{self.identity.exchange}_EQ|{self.identity.isin}"
            or not _TOKEN.fullmatch(self.exchange_token)
            or int(self.exchange_token) > 4_294_967_295
            or not _SHA256.fullmatch(self.master_sha256)
        ):
            raise ValueError("UPSTOX_INVALID_INSTRUMENT_BINDING")


def _unique_fields(pairs: list[tuple[str, object]]) -> dict[str, object]:
    fields = dict(pairs)
    if len(fields) != len(pairs):
        raise ValueError("UPSTOX_MASTER_DUPLICATE_FIELD")
    return fields


def _reject_constant(_: str) -> object:
    raise ValueError("UPSTOX_MASTER_INVALID_NUMBER")


@dataclass(frozen=True)
class _MasterIndex:
    by_key: dict[str, dict[str, object]]
    key_counts: Counter[str]
    cash_fields: Counter[tuple[str, str, str]]
    sha256: str

    @classmethod
    def read(cls, master: bytes) -> "_MasterIndex":
        if not master or len(master) > _MAX_MASTER_BYTES:
            raise ValueError("UPSTOX_MASTER_SIZE_INVALID")
        try:
            if master.startswith(b"\x1f\x8b"):
                with gzip.GzipFile(fileobj=io.BytesIO(master)) as stream:
                    payload = stream.read(_MAX_MASTER_BYTES + 1)
            else:
                payload = master
            if len(payload) > _MAX_MASTER_BYTES:
                raise ValueError("UPSTOX_MASTER_SIZE_INVALID")
            decoded: object = json.loads(
                payload.decode("utf-8-sig"),
                object_pairs_hook=_unique_fields,
                parse_constant=_reject_constant,
            )
        except (OSError, EOFError, zlib.error, UnicodeError, json.JSONDecodeError, RecursionError):
            raise ValueError("UPSTOX_MASTER_INVALID") from None
        if not isinstance(decoded, list) or not decoded:
            raise ValueError("UPSTOX_MASTER_INVALID")

        by_key: dict[str, dict[str, object]] = {}
        key_counts: Counter[str] = Counter()
        cash_fields: Counter[tuple[str, str, str]] = Counter()
        for row in decoded:
            if not isinstance(row, dict):
                raise ValueError("UPSTOX_MASTER_INVALID_ROW")
            key = row.get("instrument_key")
            if isinstance(key, str):
                by_key[key] = row
                key_counts[key] += 1
            segment = row.get("segment")
            if segment in ("NSE_EQ", "BSE_EQ"):
                for field in ("trading_symbol", "isin", "exchange_token"):
                    value = row.get(field)
                    if isinstance(value, str):
                        cash_fields[segment, field, value] += 1
        return cls(by_key, key_counts, cash_fields, hashlib.sha256(master).hexdigest())

    def bind(self, identity: CashIdentity) -> InstrumentBinding:
        segment = f"{identity.exchange}_EQ"
        key = f"{segment}|{identity.isin}"
        count = self.key_counts[key]
        if count == 0:
            raise ValueError("UPSTOX_INSTRUMENT_NOT_FOUND")
        if count != 1:
            raise ValueError("UPSTOX_AMBIGUOUS_INSTRUMENT")
        row = self.by_key[key]
        instrument_type = row.get("instrument_type")
        if (
            row.get("segment") != segment
            or row.get("exchange") != identity.exchange
            or row.get("isin") != identity.isin
            or row.get("trading_symbol") != identity.trading_symbol
            or not isinstance(instrument_type, str)
            or instrument_type not in _CASH_TYPES[identity.exchange]
            or row.get("security_type", "NORMAL") != "NORMAL"
        ):
            raise ValueError("UPSTOX_CASH_IDENTITY_MISMATCH")
        token = row.get("exchange_token")
        if not isinstance(token, str) or not _TOKEN.fullmatch(token) or int(token) > 4_294_967_295:
            raise ValueError("UPSTOX_INVALID_EXCHANGE_TOKEN")
        if any(
            self.cash_fields[segment, field, value] != 1
            for field, value in (
                ("trading_symbol", identity.trading_symbol),
                ("isin", identity.isin),
                ("exchange_token", token),
            )
        ):
            raise ValueError("UPSTOX_AMBIGUOUS_INSTRUMENT")
        return InstrumentBinding(identity, key, token, self.sha256)


def bind_instrument(identity: CashIdentity, master: bytes) -> InstrumentBinding:
    """Bind one exact exchange/ISIN/symbol, retaining the caller's original label."""
    return _MasterIndex.read(master).bind(identity)


@dataclass(frozen=True)
class InstrumentResolution:
    label: str
    binding: InstrumentBinding | None
    reason: str | None


def frozen_members() -> tuple[tuple[str, str], ...]:
    if hashlib.sha256(UNIVERSE.read_bytes()).hexdigest() != _FROZEN_UNIVERSE_SHA256:
        raise ValueError("CANONICAL_UNIVERSE_REQUIRED")
    members, duplicates = normalize(records(UNIVERSE))
    if duplicates or len(members) != SYMBOL_COUNT:
        raise ValueError("CANONICAL_UNIVERSE_REQUIRED")
    return tuple((row["symbol"], row["exchange"]) for row in members)


def _reviewed_identities(
    identities: Iterable[CashIdentity], members: tuple[tuple[str, str], ...]
) -> dict[str, CashIdentity]:
    supplied: dict[str, CashIdentity] = {}
    for identity in identities:
        if identity.label in supplied:
            raise ValueError("UPSTOX_DUPLICATE_FROZEN_LABEL")
        supplied[identity.label] = identity
    if supplied.keys() - {label for label, _ in members}:
        raise ValueError("UPSTOX_FROZEN_LABELS_REQUIRED")
    return supplied


def resolve_frozen_universe(
    identities: Iterable[CashIdentity], master: bytes
) -> tuple[InstrumentResolution, ...]:
    """Account for every label in order without guessing missing or changed identities."""
    members = frozen_members()
    return _resolve_members(members, _reviewed_identities(identities, members), master)


def _resolve_members(
    members: tuple[tuple[str, str], ...], supplied: dict[str, CashIdentity], master: bytes
) -> tuple[InstrumentResolution, ...]:
    index = _MasterIndex.read(master)
    resolved: list[InstrumentResolution] = []
    for label, exchange in members:
        identity = supplied.get(label)
        if identity is None:
            resolved.append(InstrumentResolution(label, None, "UPSTOX_IDENTITY_REVIEW_MISSING"))
        elif identity.exchange != exchange or identity.trading_symbol != label:
            resolved.append(InstrumentResolution(label, None, "UPSTOX_FROZEN_IDENTITY_MISMATCH"))
        else:
            try:
                resolved.append(InstrumentResolution(label, index.bind(identity), None))
            except ValueError as error:
                resolved.append(InstrumentResolution(label, None, str(error)))
    return tuple(resolved)


def bind_frozen_universe(
    identities: Iterable[CashIdentity], master: bytes
) -> tuple[InstrumentBinding, ...]:
    """Require a complete exact mapping when the caller cannot handle unresolved labels."""
    members = frozen_members()
    supplied = _reviewed_identities(identities, members)
    if len(supplied) != len(members):
        raise ValueError("UPSTOX_FROZEN_LABELS_REQUIRED")
    for label, exchange in members:
        if supplied[label].exchange != exchange or supplied[label].trading_symbol != label:
            raise ValueError("UPSTOX_FROZEN_IDENTITY_MISMATCH:" + label)
    bindings: list[InstrumentBinding] = []
    for row in _resolve_members(members, supplied, master):
        if row.binding is None:
            raise ValueError(row.reason)
        bindings.append(row.binding)
    return tuple(bindings)
