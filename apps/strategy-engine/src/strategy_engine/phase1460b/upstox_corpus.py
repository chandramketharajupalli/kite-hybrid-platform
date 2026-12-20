"""Bounded, resumable Upstox corpus with a separate private-use admission boundary."""

import re
import sys
from collections.abc import Callable, Iterable, Iterator, Mapping
from contextlib import contextmanager
from dataclasses import asdict, dataclass, replace
from datetime import UTC, date, datetime
from pathlib import Path
from time import monotonic, sleep
from typing import Literal

from strategy_engine.backtest.dataset import NSE, Calendar
from strategy_engine.phase1415.hardening import UNIVERSE
from strategy_engine.phase1415.research import Dataset
from strategy_engine.phase1416.imports import canonical, external, publish, read_json, sha
from strategy_engine.phase1460b.upstox_history import (
    MAX_RESPONSE,
    USAGE_POLICY,
    AnalyticsToken,
    CandleRequest,
    DateRange,
    History,
    StartPacer,
    _checkpoint_path,
    _HistoryScope,
    _load_or_read,
    _read_checkpoint,
    _sessions,
    calendar_months,
)
from strategy_engine.phase1460b.upstox_instruments import (
    CashIdentity,
    InstrumentResolution,
    frozen_members,
    resolve_frozen_universe,
)

WINDOW_END = date(2026, 12, 1)
MONTHS = calendar_months(DateRange(date(2025, 12, 1), WINDOW_END))
_HASH = re.compile(r"[a-f0-9]{64}")
_DATA_GAPS = {
    "DUPLICATE_UPSTOX_CANDLE",
    "UPSTOX_CANDLE_OUTSIDE_REQUEST",
    "UPSTOX_MISSING_OR_UNEXPECTED_CANDLES",
}


@dataclass(frozen=True)
class SymbolReview:
    """The reviewed symbol evidence binds dated identity, calendars and corporate actions."""

    evidence_sha256: str
    calendars: tuple[Calendar, ...]
    auction_starts: tuple[datetime, ...] = ()

    def __post_init__(self) -> None:
        if not _HASH.fullmatch(self.evidence_sha256) or len(self.calendars) != len(MONTHS):
            raise ValueError("UPSTOX_SYMBOL_REVIEW_REQUIRED")
        for span, calendar in zip(MONTHS, self.calendars, strict=True):
            _sessions(calendar, span)
        session_closes = {
            day.date: day.sessions[-1].close
            for calendar in self.calendars
            for day in calendar.days
            if day.sessions
        }
        if (
            any(
                stamp.tzinfo != UTC
                or stamp.second
                or stamp.microsecond
                or stamp.minute % 5
                or not (
                    (local := stamp.astimezone(NSE)).date() in session_closes
                    and session_closes[local.date()] <= local.time()
                )
                for stamp in self.auction_starts
            )
            or tuple(sorted(set(self.auction_starts))) != self.auction_starts
        ):
            raise ValueError("UPSTOX_AUCTION_SCOPE_MISMATCH")


@dataclass(frozen=True)
class _Symbol:
    resolution: InstrumentResolution
    review: SymbolReview | None

    @property
    def label(self) -> str:
        return self.resolution.label

    @property
    def reason(self) -> str | None:
        return self.resolution.reason or (
            "UPSTOX_DATED_REVIEW_MISSING" if not self.review else None
        )

    def work(
        self, permit: "PrivateResearchGrant | None"
    ) -> Iterator[tuple[CandleRequest, Calendar, _HistoryScope]]:
        if self.reason or self.review is None or self.resolution.binding is None:
            return
        base = (
            _HistoryScope(False, permit.retention_until, permit.evidence_sha256)
            if permit
            else _HistoryScope()
        )
        for span, calendar in zip(MONTHS, self.review.calendars, strict=True):
            yield (
                CandleRequest(self.resolution.binding, span),
                calendar,
                replace(
                    base,
                    review_sha256=self.review.evidence_sha256,
                    auction_starts=tuple(
                        stamp
                        for stamp in self.review.auction_starts
                        if span.start <= stamp.astimezone(NSE).date() < span.end
                    ),
                ),
            )


@dataclass(frozen=True)
class CorpusPlan:
    symbols: tuple[_Symbol, ...]

    def __post_init__(self) -> None:
        members = frozen_members()
        if tuple(item.label for item in self.symbols) != tuple(label for label, _ in members):
            raise ValueError("UPSTOX_FROZEN_LABELS_REQUIRED")
        for item, (label, exchange) in zip(self.symbols, members, strict=True):
            binding = item.resolution.binding
            if (binding is None) != (item.resolution.reason is not None) or (
                binding is not None
                and (
                    binding.identity.label,
                    binding.identity.exchange,
                    binding.identity.trading_symbol,
                )
                != (label, exchange, label)
            ):
                raise ValueError("UPSTOX_FROZEN_IDENTITY_MISMATCH")

    @property
    def sha256(self) -> str:
        return sha(
            canonical(
                {
                    "provider": "UPSTOX_HISTORICAL_CANDLE_V3",
                    "usage_policy": USAGE_POLICY,
                    "universe_sha256": sha(UNIVERSE.read_bytes()),
                    "window_end_ist_exclusive": WINDOW_END.isoformat(),
                    "symbol_scopes": [
                        {
                            "label": item.label,
                            "reason": item.reason,
                            "binding": asdict(item.resolution.binding)
                            if item.resolution.binding
                            else None,
                            "review": item.review.evidence_sha256 if item.review else None,
                            "calendars": [cal.fingerprint for cal in item.review.calendars]
                            if item.review
                            else [],
                            "auction_starts": [t.isoformat() for t in item.review.auction_starts]
                            if item.review
                            else [],
                        }
                        for item in self.symbols
                    ],
                }
            )
        )

    @property
    def request_count(self) -> int:
        return sum(item.reason is None for item in self.symbols) * len(MONTHS)


def prepare_corpus(
    identities: Iterable[CashIdentity],
    master: bytes,
    reviews: Mapping[str, SymbolReview],
) -> CorpusPlan:
    resolutions = resolve_frozen_universe(identities, master)
    if reviews.keys() - {item.label for item in resolutions}:
        raise ValueError("UPSTOX_REVIEW_OUTSIDE_FROZEN_UNIVERSE")
    return CorpusPlan(tuple(_Symbol(item, reviews.get(item.label)) for item in resolutions))


@dataclass(frozen=True)
class PrivateResearchGrant:
    """Issued by the owner-controlled permission provider for this exact local corpus."""

    plan_sha256: str
    evidence_sha256: str
    directory: Path
    valid_from: datetime
    retention_until: datetime
    purpose: Literal["PRIVATE_HISTORICAL_RESEARCH"]


Authority = Callable[[str, Path], PrivateResearchGrant | None]
Transport = Callable[[str, dict[str, str], int], bytes]


@dataclass(frozen=True)
class MonthCoverage:
    month: str
    dataset_sha256: str | None
    reason: str | None


@dataclass(frozen=True)
class StockCoverage:
    symbol: str
    reason: str | None
    months: tuple[MonthCoverage, ...]


@dataclass(frozen=True)
class Corpus:
    corpus_sha256: str
    rows: tuple[StockCoverage, ...]
    _plan: CorpusPlan
    _directory: Path
    _clock: Callable[[], datetime]
    _permit: PrivateResearchGrant | None
    _check_access: Callable[[], None] | None

    @property
    def data_is_synthetic(self) -> bool:
        return self._permit is None

    def require_private_access(self) -> None:
        if self._permit is None or self._check_access is None:
            raise ValueError("UPSTOX_PRIVATE_ACCESS_DENIED")
        self._check_access()

    def private_output(self, output: Path) -> Path:
        self.require_private_access()
        destination = output.resolve()
        if self._directory not in destination.parents:
            raise ValueError("UPSTOX_OUTPUT_OUTSIDE_PRIVATE_CORPUS")
        return destination

    def history(self, symbol: str) -> History | None:
        """Load only one symbol. Both research windows reuse its recorded monthly chunks."""
        if not self.data_is_synthetic:
            self.require_private_access()
        for item, coverage in zip(self._plan.symbols, self.rows, strict=True):
            if item.label == symbol == coverage.symbol:
                break
        else:
            raise ValueError("UPSTOX_SYMBOL_OUTSIDE_FROZEN_UNIVERSE")
        if coverage.reason:
            return None
        chunks: list[Dataset] = []
        for (request, calendar, scope), month in zip(
            item.work(self._permit), coverage.months, strict=True
        ):
            if month.dataset_sha256 is None:
                continue
            if not self.data_is_synthetic:
                self.require_private_access()
            path = _checkpoint_path(self._directory, request, calendar, scope)
            chunk = _read_checkpoint(path, request, calendar, self._clock(), scope)
            if chunk is None or chunk.dataset_sha256 != month.dataset_sha256:
                raise ValueError("UPSTOX_CORPUS_CONTENT_MISMATCH")
            chunks.append(chunk)
        return History(tuple(chunks)) if chunks else None


def _month(
    request: CandleRequest,
    calendar: Calendar,
    scope: _HistoryScope,
    directory: Path,
    read: Callable[[CandleRequest], bytes],
    clock: Callable[[], datetime],
    pacer: StartPacer,
    check_access: Callable[[], None] | None,
) -> MonthCoverage:
    month = request.span.start.isoformat()
    if check_access is not None:
        check_access()
    path = _checkpoint_path(directory, request, calendar, scope)
    rejected = path.with_suffix(".rejected.json")
    if rejected.with_suffix(".json.pending").exists():
        raise ValueError("UPSTOX_INCOMPLETE_CHECKPOINT")
    if rejected.exists() or rejected.is_symlink():
        _, previous = read_json(rejected, 4096)
        if (
            not isinstance(previous, dict)
            or set(previous) != {"request_sha256", "reason"}
            or previous["request_sha256"] != path.stem
            or not isinstance(previous["reason"], str)
            or previous["reason"] not in _DATA_GAPS
            or path.exists()
            or path.with_suffix(".json.pending").exists()
        ):
            raise ValueError("UPSTOX_GAP_CHECKPOINT_MISMATCH")
        return MonthCoverage(month, None, previous["reason"])
    try:
        chunk = _load_or_read(
            directory,
            request,
            calendar,
            read,
            clock(),
            pacer,
            scope,
            check_access,
            clock,
        )
    except ValueError as error:
        reason = str(error)
        if reason not in _DATA_GAPS or path.exists():
            raise
        if check_access is not None:
            check_access()
        publish(rejected, canonical({"request_sha256": path.stem, "reason": reason}))
        return MonthCoverage(month, None, reason)
    return MonthCoverage(month, chunk.dataset_sha256, None)


@contextmanager
def _corpus_lock(directory: Path) -> Iterator[None]:
    """Release the operating-system lock if the acquisition process stops."""
    lock = directory / ".upstox-corpus.lock"
    if lock.is_symlink():
        raise ValueError("UPSTOX_CORPUS_LOCK_TYPE")
    with lock.open("a+b") as stream:
        try:
            if sys.platform == "win32":
                import msvcrt

                stream.seek(0)
                msvcrt.locking(stream.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl

                fcntl.flock(stream.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            raise ValueError("UPSTOX_CORPUS_IN_USE") from None
        yield


def _acquire(
    plan: CorpusPlan,
    directory: Path,
    read: Callable[[CandleRequest], bytes],
    *,
    clock: Callable[[], datetime],
    pacer: StartPacer,
    permit: PrivateResearchGrant | None = None,
    check_access: Callable[[], None] | None = None,
) -> Corpus:
    now = clock()
    if now.tzinfo != UTC or now < MONTHS[-1].bounds()[1]:
        raise ValueError("UPSTOX_CORPUS_WINDOW_NOT_COMPLETE")
    directory = external(directory)
    if check_access is not None:
        check_access()
    directory.mkdir(parents=True, exist_ok=True)
    with _corpus_lock(directory):
        plan_binding = {
            "schema": "UpstoxCorpusPlan.v1",
            "plan_sha256": plan.sha256,
            "source_class": "PRIVATE_RESEARCH" if permit else "SYNTHETIC_FIXTURE",
            "permission_sha256": permit.evidence_sha256 if permit else None,
            "retention_until_utc": permit.retention_until.isoformat() if permit else None,
        }
        publish(directory / "plan.json", canonical(plan_binding))
        rows = tuple(
            StockCoverage(
                item.label,
                item.reason,
                tuple(
                    _month(req, calendar, scope, directory, read, clock, pacer, check_access)
                    for req, calendar, scope in item.work(permit)
                ),
            )
            for item in plan.symbols
        )
        catalog = canonical({**plan_binding, "rows": [asdict(row) for row in rows]})
        if check_access is not None:
            check_access()
        publish(directory / "corpus.json", catalog)
        return Corpus(sha(catalog), rows, plan, directory, clock, permit, check_access)


def rehearse_corpus(
    plan: CorpusPlan,
    directory: Path,
    read_fixture: Callable[[CandleRequest], bytes],
    *,
    clock: Callable[[], datetime],
    pacer: StartPacer,
) -> Corpus:
    return _acquire(plan, directory, read_fixture, clock=clock, pacer=pacer)


def acquire_private_corpus(
    plan: CorpusPlan,
    directory: Path,
    authority: Authority,
    read_token: Callable[[], AnalyticsToken],
    transport: Transport,
    *,
    clock: Callable[[], datetime],
    pacer: StartPacer,
) -> Corpus:
    """Require a trusted private-use authority before local credential or transport access."""
    directory = external(directory)
    if any(
        (part / ".git").exists() or (part / ".git").is_symlink()
        for part in (directory, *directory.parents)
    ):
        raise ValueError("UPSTOX_PRIVATE_STORAGE_OUTSIDE_CHECKOUT_REQUIRED")
    fingerprint = plan.sha256
    grant = authority(fingerprint, directory)
    if (
        grant is None
        or grant.plan_sha256 != fingerprint
        or grant.directory != directory
        or not _HASH.fullmatch(grant.evidence_sha256)
        or grant.purpose != "PRIVATE_HISTORICAL_RESEARCH"
        or grant.valid_from.tzinfo != UTC
        or grant.retention_until.tzinfo != UTC
    ):
        raise ValueError("UPSTOX_PRIVATE_ACCESS_DENIED")

    def check_access() -> None:
        now = clock()
        if (
            now.tzinfo != UTC
            or not grant.valid_from <= now < grant.retention_until
            or authority(fingerprint, directory) != grant
        ):
            raise ValueError("UPSTOX_PRIVATE_ACCESS_DENIED")

    check_access()
    token: AnalyticsToken | None = None

    def read(request: CandleRequest) -> bytes:
        nonlocal token
        if token is None:
            token = read_token()
        check_access()
        return transport(
            request.url, request.headers(token) | {"Accept-Encoding": "identity"}, MAX_RESPONSE
        )

    return _acquire(
        plan, directory, read, clock=clock, pacer=pacer, permit=grant, check_access=check_access
    )


def acquire_from_owner_console(plan: CorpusPlan, directory: Path, authority: Authority) -> Corpus:
    """Wire the existing Windows masked input and HTTPS transport to a reviewed authority."""
    from strategy_engine.phase1460b.upstox_infy_pilot import _masked_token, _read_https

    def read_token() -> AnalyticsToken:
        if not all(
            stream is not None and stream.isatty() for stream in (sys.stdin, sys.stdout, sys.stderr)
        ):
            raise ValueError("UPSTOX_INTERACTIVE_CONSOLE_REQUIRED")
        return _masked_token()

    return acquire_private_corpus(
        plan,
        directory,
        authority,
        read_token,
        _read_https,
        clock=lambda: datetime.now(UTC),
        pacer=StartPacer(monotonic, sleep),
    )
