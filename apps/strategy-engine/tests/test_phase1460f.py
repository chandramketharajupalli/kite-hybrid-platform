"""Fabricated candles only. Exports are never genuine qualifications or execution instructions."""

import json
from datetime import UTC, datetime, timedelta
from decimal import Decimal
from pathlib import Path
from uuid import NAMESPACE_URL, uuid5

import pytest
from test_high_signal_backtest import session_prices
from test_phase1418 import policy, request

from strategy_engine.domain import SignalEvent
from strategy_engine.phase14.engine import FIVE, Candle, Series, Session
from strategy_engine.phase1415.strategies import entry_signal, registry
from strategy_engine.phase1460f.signals import export_fixture_signal, synthetic_instrument


def exported(
    series: Series | None = None,
    *,
    now: datetime | None = None,
    overrides: dict[str, object] | None = None,
) -> dict[str, object] | None:
    if series is None:
        series = request(policy()).data.series
    now = now or series.bars[3].end
    values = {
        "account_id": "f1460f00-0000-4000-8000-000000000001",
        "scenario": "python-fixture-only",
        "signal_id": "33333333-3333-4333-8333-333333333333",
        "event_id": "11111111-1111-4111-8111-111111111111",
        "quantity": 1,
        "now": now,
        "expires_at": now + timedelta(seconds=5),
        "cash_bound": Decimal("104"),
        "history_months": 6,
        "qualification_fingerprint": "b" * 64,
    }
    if overrides:
        values.update(overrides)
    return export_fixture_signal(series, "S06", **values)  # type: ignore[arg-type]


def test_real_frozen_definition_emits_existing_event_contract_without_qualification() -> None:
    result = exported()
    assert result is not None
    event = SignalEvent.model_validate(result["signal_event"])
    assert event.payload.strategy_id == "S06" and event.payload.quantity == 1
    assert event.payload.instrument_id == synthetic_instrument("SBIN")
    assert result["strategy_fingerprint"] == registry()[5].fingerprint
    assert result["scope"] == "SYNTHETIC_ONLY"
    assert "genuine_qualification" not in result and "credentials" not in result


def test_future_candles_cannot_change_exported_signal() -> None:
    base = request(policy()).data.series
    future = base.bars[4].model_copy(update={"close": Decimal("999"), "volume": 999999})
    changed = base.model_copy(update={"bars": (*base.bars[:4], future, *base.bars[5:])})
    output = exported()
    assert output is not None
    # The same producer arguments/clock are recovered from the existing contract output.
    actual = export_fixture_signal(
        changed,
        "S06",
        account_id=str(output["account_id"]),
        scenario=str(output["scenario"]),
        signal_id="33333333-3333-4333-8333-333333333333",
        event_id="11111111-1111-4111-8111-111111111111",
        quantity=1,
        now=base.bars[3].end,
        expires_at=datetime.fromisoformat(str(output["expires_at"])).astimezone(UTC),
        cash_bound=Decimal("104"),
        history_months=6,
        qualification_fingerprint="b" * 64,
    )
    assert actual == output


@pytest.mark.parametrize("missing", [0, 2, 4], ids=["opening", "interior", "latest-due"])
def test_signal_requires_complete_session_prefix(missing: int) -> None:
    series = request(policy(), prices=(110, 100, 100, 100, 102, 102)).data.series
    now = series.bars[4].end
    assert exported(series, now=now) is None
    partial = Series.model_validate(
        series.model_dump() | {"bars": series.bars[:missing] + series.bars[missing + 1 :]}
    )
    with pytest.raises(ValueError, match="CONTIGUOUS_COMPLETED_BARS_REQUIRED"):
        exported(partial, now=now)


def test_s06_requires_the_regular_open_even_with_contiguous_history() -> None:
    series = request(policy(), prices=(110, 100, 100, 100, 102, 102)).data.series
    session = Session(start=series.bars[1].start, end=series.sessions[0].end)
    shifted = Series.model_validate(
        series.model_dump() | {"sessions": (session,), "bars": series.bars[1:]}
    )
    with pytest.raises(ValueError, match="OPENING_RANGE_REQUIRES_REGULAR_SESSION"):
        exported(shifted, now=shifted.bars[3].end)


def test_breakout_on_the_final_candle_cannot_open_a_paper_entry() -> None:
    series = request(policy(), prices=(100, 100, 100, 102)).data.series
    assert exported(series, now=series.sessions[0].end) is None


def test_after_close_cannot_reuse_a_preclose_breakout() -> None:
    series = request(policy()).data.series
    partial = Series.model_validate(series.model_dump() | {"bars": series.bars[:4]})
    assert exported(partial, now=partial.bars[-1].end + timedelta(seconds=1)) is not None
    assert exported(partial, now=partial.sessions[0].end + timedelta(seconds=1)) is None


@pytest.mark.parametrize("strategy", [definition.identifier for definition in registry()])
def test_all_six_definitions_use_only_completed_session_information(strategy: str) -> None:
    series = request(policy()).data.series
    result = export_fixture_signal(
        series,
        strategy,
        account_id="f1460f00-0000-4000-8000-000000000001",
        scenario="short-fixture",
        signal_id="33333333-3333-4333-8333-333333333333",
        event_id="11111111-1111-4111-8111-111111111111",
        quantity=1,
        now=series.bars[0].end,
        expires_at=series.bars[0].end + timedelta(seconds=5),
        cash_bound=Decimal("104"),
        history_months=12,
        qualification_fingerprint="b" * 64,
    )
    assert result is None


@pytest.mark.parametrize(
    "changes",
    [
        {"history_months": 3},
        {"cash_bound": Decimal("-1")},
        {"quantity": True},
        {"qualification_fingerprint": "not-proof"},
    ],
)
def test_invalid_contract_inputs_fail_closed(changes: dict[str, object]) -> None:
    with pytest.raises(ValueError):
        exported(overrides=changes)


def test_genuine_input_rejects_before_strategy_evaluation() -> None:
    series = request(policy()).data.series.model_copy(update={"synthetic": False})
    with pytest.raises(ValueError, match="SYNTHETIC_SIGNALS_ONLY"):
        export_fixture_signal(
            series,
            "S06",
            account_id="unused",
            scenario="unused",
            signal_id="unused",
            event_id="unused",
            quantity=1,
            now=series.bars[3].end,
            expires_at=series.bars[3].end + timedelta(seconds=5),
            cash_bound=Decimal("104"),
            history_months=6,
            qualification_fingerprint="b" * 64,
        )


def test_reviewed_python_java_fixture_is_the_actual_producer_output() -> None:
    fixture = json.loads(
        (
            Path(__file__).resolve().parents[3]
            / "contracts/fixtures/v1/paper-signal.python.synthetic.json"
        ).read_text(encoding="utf-8")
    )
    fingerprint = "8b35b7d9eb40433be5cc9285eac0131f220b36eafaa6f42440630c25a3d54321"
    assert exported(overrides={"qualification_fingerprint": fingerprint}) == fixture


def infy_twelve_month_fixture(fingerprints: dict[str, str]) -> list[dict[str, object]]:
    start = datetime(2026, 11, 27, 3, 45, tzinfo=UTC)
    prices = session_prices()
    end = start + len(prices) * FIVE
    bars = tuple(
        Candle(
            start=start + i * FIVE,
            open=price,
            close=price,
            high=price + Decimal("0.05") if i < 3 else price * Decimal("1.03"),
            low=price - Decimal("0.05"),
            volume=10_000,
            open_interest=None,
        )
        for i, price in enumerate(prices)
    )
    series = Series(
        symbol="INFY",
        instrument_token="990001",
        source="synthetic-infy-twelve-month-replay",
        synthetic=True,
        source_hash="a" * 64,
        master_hash="b" * 64,
        calendar_hash="c" * 64,
        as_of=end,
        from_inclusive=start,
        to_exclusive=end,
        corporate_actions_reviewed=True,
        sessions=(Session(start=start, end=end),),
        bars=bars,
    )
    result = []
    for definition in registry():
        strategy = definition.identifier
        decision_bar = next(
            bar for i, bar in enumerate(bars[:-1], 1) if entry_signal(bars[:i], definition)
        )
        fixture_id = f"synthetic-infy-twelve-month-replay:{strategy}"
        envelope = export_fixture_signal(
            series,
            strategy,
            account_id="f1460f00-0000-4000-8000-000000000001",
            scenario="signal-workflow-fixture",
            signal_id=str(uuid5(NAMESPACE_URL, f"{fixture_id}:signal")),
            event_id=str(uuid5(NAMESPACE_URL, f"{fixture_id}:event")),
            quantity=1,
            now=decision_bar.end,
            expires_at=decision_bar.end + timedelta(seconds=5),
            cash_bound=decision_bar.close * Decimal("1.005") + Decimal(1),
            history_months=12,
            qualification_fingerprint=fingerprints[strategy],
        )
        assert envelope is not None
        result.append(envelope)
    return result


def test_twelve_month_infy_fixture_is_the_actual_producer_output_for_all_six_strategies() -> None:
    fixture = json.loads(
        (
            Path(__file__).resolve().parents[3]
            / "contracts/fixtures/v1/paper-signal.infy-twelve.synthetic.json"
        ).read_text(encoding="utf-8")
    )
    # The Java replay independently checks the qualification fingerprints supplied to Python.
    fingerprints = {
        SignalEvent.model_validate(envelope["signal_event"]).payload.strategy_id: envelope[
            "qualification_fingerprint"
        ]
        for envelope in fixture
    }
    assert infy_twelve_month_fixture(fingerprints) == fixture
