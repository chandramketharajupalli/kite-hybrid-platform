"""Plan Upstox V3 history and rehearse acquisition with synthetic responses."""

import json
from collections.abc import Callable, Sequence
from dataclasses import asdict, dataclass
from datetime import UTC, date, datetime, time, timedelta
from decimal import Decimal
from pathlib import Path
from threading import Lock
from typing import Any
from urllib.parse import quote

from pydantic import SecretStr

from strategy_engine.backtest.dataset import NSE, Calendar, digest
from strategy_engine.phase14.engine import Candle, Series, Session
from strategy_engine.phase1415.hardening import UNIVERSE, family_size
from strategy_engine.phase1415.research import Dataset, ResearchWindow, standard_window
from strategy_engine.phase1416.imports import (
    Imported,
    _write_once,
    canonical,
    external,
    publish,
    read_json,
    sha,
    unique,
)
from strategy_engine.phase1460b.upstox_instruments import InstrumentBinding, frozen_members

BASE_URL = "https://api.upstox.com/v3/historical-candle"
SOURCE = "UPSTOX_V3_MOCK"
USAGE_POLICY = "https://upstox.com/developer/api-documentation/api-usage-policy/"
MOCK_RETENTION_UNTIL = datetime(2100, 1, 1, tzinfo=UTC)
MAX_RESPONSE = 2 * 1024 * 1024
MIN_START_SPACING = 1.0


@dataclass(frozen=True)
class DateRange:
    start: date
    end: date  # Exclusive IST date.

    def __post_init__(self) -> None:
        if type(self.start) is not date or type(self.end) is not date or self.start >= self.end:
            raise ValueError("INVALID_UPSTOX_DATES")

    def days(self) -> tuple[date, ...]:
        return tuple(self.start + timedelta(days=i) for i in range((self.end - self.start).days))

    def bounds(self) -> tuple[datetime, datetime]:
        return (
            datetime.combine(self.start, time.min, NSE).astimezone(UTC),
            datetime.combine(self.end, time.min, NSE).astimezone(UTC),
        )


def calendar_months(span: DateRange) -> tuple[DateRange, ...]:
    result = []
    first = span.start
    while first < span.end:
        end = span.end
        if (first.year, first.month) != (end.year, end.month):
            end = (first.replace(day=28) + timedelta(days=4)).replace(day=1)
        result.append(DateRange(first, end))
        first = end
    return tuple(result)


def _window_span(window: ResearchWindow) -> DateRange:
    return DateRange(window.start.astimezone(NSE).date(), window.end.astimezone(NSE).date())


def plan_upstox(end: datetime) -> dict[str, object]:
    members = frozen_members()
    six, twelve = (standard_window(end, 6), standard_window(end, 12))
    partitions = calendar_months(_window_span(twelve))
    return {
        "provider": "UPSTOX_HISTORICAL_CANDLE_V3",
        "mode": "OFFLINE_PLAN",
        "permitted_historical_requests": 0,
        "interval": "minutes/5",
        "symbols": len(members),
        "universe_hash": sha(UNIVERSE.read_bytes()),
        "evaluations": family_size(),
        "windows": [{"months": w.months, **_date_fields(_window_span(w))} for w in (six, twelve)],
        "partitions": [_date_fields(month) for month in partitions],
        "historical_requests_if_all_symbols_map": len(members) * len(partitions),
        "minimum_start_spacing_seconds": MIN_START_SPACING,
        "usage_policy": USAGE_POLICY,
    }


def _date_fields(span: DateRange) -> dict[str, str]:
    return {
        "from_date_inclusive_ist": span.start.isoformat(),
        "to_date_inclusive_ist": (span.end - timedelta(days=1)).isoformat(),
    }


@dataclass(frozen=True)
class AnalyticsToken:
    value: SecretStr

    def __post_init__(self) -> None:
        token = self.value.get_secret_value()
        if not token or len(token) > 8192 or any(not 33 <= ord(ch) < 127 for ch in token):
            raise ValueError("INVALID_UPSTOX_ANALYTICS_TOKEN")


@dataclass(frozen=True)
class CandleRequest:
    binding: InstrumentBinding
    span: DateRange

    def __post_init__(self) -> None:
        first = self.span.start
        last = self.span.end - timedelta(days=1)
        if (first.year, first.month) != (last.year, last.month):
            raise ValueError("UPSTOX_REQUEST_MUST_STAY_IN_ONE_MONTH")

    @property
    def url(self) -> str:
        key = quote(self.binding.instrument_key, safe="")
        last = self.span.end - timedelta(days=1)
        return f"{BASE_URL}/{key}/minutes/5/{last.isoformat()}/{self.span.start.isoformat()}"

    def headers(self, token: AnalyticsToken) -> dict[str, str]:
        return {
            "Accept": "application/json",
            "Authorization": f"Bearer {token.value.get_secret_value()}",
        }


class StartPacer:
    """Share one pacer across the acquisition to allow one request start per second."""

    def __init__(self, monotonic: Callable[[], float], sleep: Callable[[float], None]) -> None:
        self._monotonic = monotonic
        self._sleep = sleep
        self._next: float | None = None
        self._lock = Lock()

    def wait(self) -> None:
        with self._lock:
            now = self._monotonic()
            if self._next is not None and now < self._next:
                self._sleep(self._next - now)
                now = self._monotonic()
                if now < self._next:
                    raise ValueError("UPSTOX_PACING_CLOCK_NOT_ADVANCED")
            self._next = now + MIN_START_SPACING


def _reject_constant(_: str) -> None:
    raise ValueError("NON_FINITE_UPSTOX_NUMBER")


def _response_rows(raw: bytes) -> list[Any]:
    if len(raw) > MAX_RESPONSE:
        raise ValueError("UPSTOX_RESPONSE_SIZE")
    try:
        response = json.loads(
            raw,
            parse_float=Decimal,
            parse_constant=_reject_constant,
            object_pairs_hook=unique,
        )
    except (ArithmeticError, RecursionError, ValueError):
        raise ValueError("INVALID_UPSTOX_RESPONSE") from None
    if not isinstance(response, dict) or response.get("status") != "success":
        raise ValueError("UPSTOX_RESPONSE_NOT_SUCCESS")
    data = response.get("data")
    rows = data.get("candles") if isinstance(data, dict) else None
    if not isinstance(rows, list):
        raise ValueError("INVALID_UPSTOX_CANDLES")
    return rows


def normalize_candles(raw: bytes, span: DateRange) -> tuple[Candle, ...]:
    """Validate the provider envelope and convert explicitly zoned candle starts to UTC."""
    bars: dict[datetime, Candle] = {}
    for row in _response_rows(raw):
        if not isinstance(row, list) or len(row) != 7 or not isinstance(row[0], str):
            raise ValueError("INVALID_UPSTOX_CANDLE")
        try:
            stamp = datetime.fromisoformat(row[0])
        except ValueError:
            raise ValueError("INVALID_UPSTOX_RESPONSE") from None
        if stamp.utcoffset() is None or not span.start <= stamp.astimezone(NSE).date() < span.end:
            raise ValueError("UPSTOX_CANDLE_OUTSIDE_REQUEST")
        start = stamp.astimezone(UTC)
        if start in bars:
            raise ValueError("DUPLICATE_UPSTOX_CANDLE")
        if row[6] is not None and (type(row[6]) is not int or row[6] != 0):
            raise ValueError("UNEXPECTED_UPSTOX_CASH_OPEN_INTEREST")
        if any(type(price) not in (int, Decimal) for price in row[1:5]):
            raise ValueError("INVALID_UPSTOX_PRICE")
        try:
            bars[start] = Candle(
                start=start,
                open=Decimal(row[1]),
                high=Decimal(row[2]),
                low=Decimal(row[3]),
                close=Decimal(row[4]),
                volume=row[5],
                open_interest=None,
            )
        except (ArithmeticError, ValueError):
            raise ValueError("INVALID_UPSTOX_RESPONSE") from None
    return tuple(bars[start] for start in sorted(bars))


def _sessions(calendar: Calendar, span: DateRange) -> tuple[tuple[Session, ...], tuple[date, ...]]:
    if tuple(day.date for day in calendar.days) != span.days() or any(
        day.status == "UNKNOWN_SESSION" for day in calendar.days
    ):
        raise ValueError("UPSTOX_DATED_CALENDAR_REQUIRED")
    active, closed = [], []
    for day in calendar.days:
        if day.status == "NON_TRADING_DAY":
            closed.append(day.date)
        for session in day.sessions:
            active.append(
                Session(
                    start=datetime.combine(day.date, session.open, NSE).astimezone(UTC),
                    end=datetime.combine(day.date, session.close, NSE).astimezone(UTC),
                )
            )
    return tuple(active), tuple(closed)


def _dataset(series: Series, *, version: str, source: str, review: str) -> Dataset:
    if series.quality() != ((), ()):
        raise ValueError("UPSTOX_MISSING_OR_UNEXPECTED_CANDLES")
    return Dataset(
        series=series,
        dataset_sha256=digest(series.model_dump_json()),
        acquired_at=series.as_of,
        calendar_version=version,
        calendar_source=source,
        calendar_verified=True,
        corporate_action_evidence=review,
        missing_sessions=0,
        duplicate_candles=0,
        out_of_order=0,
        quarantined=False,
        mapping_verified=True,
    )


@dataclass(frozen=True)
class _HistoryScope:
    synthetic: bool = True
    retention_until: datetime = MOCK_RETENTION_UNTIL
    permission_sha256: str = ""
    review_sha256: str = "SYNTHETIC_FIXTURE_ONLY"
    auction_starts: tuple[datetime, ...] = ()

    @property
    def source(self) -> str:
        return SOURCE if self.synthetic else "UPSTOX_V3_PRIVATE_RESEARCH"


_MOCK_SCOPE = _HistoryScope()


def _checkpoint(
    request: CandleRequest,
    calendar: Calendar,
    raw_hash: str,
    bars: tuple[Candle, ...],
    now: datetime,
    request_hash: str,
    scope: _HistoryScope,
) -> Imported:
    start, end = request.span.bounds()
    sessions, closed = _sessions(calendar, request.span)
    binding = request.binding
    series = Series(
        symbol=binding.identity.label,
        instrument_token=binding.exchange_token,
        source=scope.source,
        source_hash=raw_hash,
        master_hash=binding.master_sha256,
        calendar_hash=calendar.fingerprint,
        synthetic=scope.synthetic,
        as_of=now,
        from_inclusive=start,
        to_exclusive=end,
        corporate_actions_reviewed=True,
        sessions=sessions,
        non_trading_days=closed,
        bars=bars,
    )
    return Imported(
        request_hash=request_hash,
        source_class="SYNTHETIC_FIXTURE" if scope.synthetic else "AUTHORIZED_LOCAL_EXPORT",
        status="READY",
        reasons=(),
        raw_hashes=(raw_hash,),
        calendar_hashes=(calendar.fingerprint,),
        retention_until=scope.retention_until,
        symbol=binding.identity.label,
        start=start,
        end=end,
        dataset=_dataset(
            series,
            version=calendar.version,
            source=calendar.source,
            review=scope.review_sha256,
        ),
    )


def _checkpoint_path(
    directory: Path,
    request: CandleRequest,
    calendar: Calendar,
    scope: _HistoryScope,
) -> Path:
    fields: dict[str, object] = {
        "source": scope.source,
        "policy": USAGE_POLICY,
        "method": "GET",
        "url": request.url,
        "binding": asdict(request.binding),
        "calendar": calendar.fingerprint,
    }
    if scope != _MOCK_SCOPE:
        fields.update(
            {
                "permission": scope.permission_sha256,
                "review": scope.review_sha256,
                "retention_until": scope.retention_until.isoformat(),
                "auction_starts": [stamp.isoformat() for stamp in scope.auction_starts],
            }
        )
    return directory / f"{sha(canonical(fields))}.json"


def _read_checkpoint(
    path: Path,
    request: CandleRequest,
    calendar: Calendar,
    now: datetime,
    scope: _HistoryScope,
) -> Dataset | None:
    if path.with_suffix(".json.pending").exists():
        raise ValueError("UPSTOX_INCOMPLETE_CHECKPOINT")
    if path.exists() or path.is_symlink():
        _, value = read_json(path)
        checkpoint = Imported.model_validate(value)
        data = checkpoint.dataset
        if (
            data is None
            or data.acquired_at > now
            or checkpoint
            != _checkpoint(
                request,
                calendar,
                data.series.source_hash,
                data.series.bars,
                data.acquired_at,
                path.stem,
                scope,
            )
        ):
            raise ValueError("UPSTOX_CHECKPOINT_MISMATCH")
        return data
    return None


def _load_or_read(
    directory: Path,
    request: CandleRequest,
    calendar: Calendar,
    read: Callable[[CandleRequest], bytes],
    now: datetime,
    pacer: StartPacer,
    scope: _HistoryScope = _MOCK_SCOPE,
    check_private_access: Callable[[], None] | None = None,
    acquisition_clock: Callable[[], datetime] | None = None,
) -> Dataset:
    if not scope.synthetic:
        if check_private_access is None:
            raise ValueError("UPSTOX_PRIVATE_ACCESS_REQUIRED")
        check_private_access()
    path = _checkpoint_path(directory, request, calendar, scope)
    previous = _read_checkpoint(path, request, calendar, now, scope)
    if previous is not None:
        return previous

    pacer.wait()
    if check_private_access is not None:
        check_private_access()
    raw = read(request)
    recorded_at = acquisition_clock() if acquisition_clock is not None else now
    if recorded_at.tzinfo != UTC or not now <= recorded_at < scope.retention_until:
        raise ValueError("UPSTOX_ACQUISITION_TIME_INVALID")
    excluded = frozenset(scope.auction_starts)
    bars = tuple(bar for bar in normalize_candles(raw, request.span) if bar.start not in excluded)
    checkpoint = _checkpoint(request, calendar, sha(raw), bars, recorded_at, path.stem, scope)
    encoded = checkpoint.model_dump_json().encode()
    if scope.synthetic:
        publish(path, encoded)
    else:
        assert check_private_access is not None
        check_private_access()
        _write_once(path, encoded)
    assert checkpoint.dataset is not None
    return checkpoint.dataset


@dataclass(frozen=True)
class History:
    chunks: tuple[Dataset, ...]

    def dataset(self, window: ResearchWindow) -> Dataset:
        """Select the shared monthly bars for an existing frozen research window."""
        included = tuple(
            chunk
            for chunk in self.chunks
            if chunk.series.from_inclusive >= window.start
            and chunk.series.to_exclusive <= window.end
        )
        selected = tuple(chunk.series for chunk in included)
        previous = window.start
        for chunk in selected:
            if chunk.from_inclusive != previous:
                raise ValueError("UPSTOX_INCOMPLETE_RESEARCH_WINDOW")
            previous = chunk.to_exclusive
        if not selected or previous != window.end or not any(chunk.sessions for chunk in selected):
            raise ValueError("UPSTOX_INCOMPLETE_RESEARCH_WINDOW")
        first = selected[0]
        if any(
            chunk.synthetic != first.synthetic
            or chunk.source != first.source
            or chunk.master_hash != first.master_hash
            or chunk.symbol != first.symbol
            or chunk.instrument_token != first.instrument_token
            for chunk in selected
        ):
            raise ValueError("UPSTOX_RESEARCH_WINDOW_SCOPE_MISMATCH")
        combined = Series(
            symbol=first.symbol,
            instrument_token=first.instrument_token,
            source=first.source,
            source_hash=sha(canonical([chunk.source_hash for chunk in selected])),
            master_hash=first.master_hash,
            calendar_hash=sha(canonical([chunk.calendar_hash for chunk in selected])),
            synthetic=first.synthetic,
            as_of=max(chunk.as_of for chunk in selected),
            from_inclusive=window.start,
            to_exclusive=window.end,
            corporate_actions_reviewed=True,
            sessions=tuple(session for chunk in selected for session in chunk.sessions),
            non_trading_days=tuple(day for chunk in selected for day in chunk.non_trading_days),
            bars=tuple(bar for chunk in selected for bar in chunk.bars),
        )
        reviews = [chunk.corporate_action_evidence for chunk in included]
        mock_fixture = first.synthetic and set(reviews) == {"SYNTHETIC_FIXTURE_ONLY"}
        return _dataset(
            combined,
            version="UPSTOX_V3_MOCK_MONTHS_V1" if mock_fixture else "UPSTOX_V3_MONTHS_V1",
            source=first.source,
            review="SYNTHETIC_FIXTURE_ONLY" if mock_fixture else sha(canonical(reviews)),
        )


def acquire_mock_history(
    binding: InstrumentBinding,
    span: DateRange,
    calendars: Sequence[Calendar],
    destination: Path,
    read: Callable[[CandleRequest], bytes],
    *,
    now: datetime,
    pacer: StartPacer,
) -> History:
    """Rehearse using injected synthetic responses."""
    if binding.identity.exchange != "NSE":
        raise ValueError("UPSTOX_NSE_RESEARCH_SCOPE_REQUIRED")
    if (
        (span.end - span.start).days > 366
        or now.tzinfo != UTC
        or not span.bounds()[1] <= now < MOCK_RETENTION_UNTIL
    ):
        raise ValueError("INVALID_UPSTOX_HISTORY_WINDOW")
    requests = tuple(CandleRequest(binding, month) for month in calendar_months(span))
    work = tuple(zip(requests, calendars, strict=True))
    for request, calendar in work:
        _sessions(calendar, request.span)
    directory = external(destination)
    directory.mkdir(parents=True, exist_ok=True)
    lock = directory / ".upstox-mock.lock"
    with lock.open("xb"):
        pass
    try:
        return History(
            tuple(_load_or_read(directory, req, cal, read, now, pacer) for req, cal in work)
        )
    finally:
        lock.unlink()
