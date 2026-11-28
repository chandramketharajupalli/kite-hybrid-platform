"""Fabricated candles only. Exports are never genuine qualifications or execution instructions."""

import json
from datetime import timedelta
from decimal import Decimal
from pathlib import Path

import pytest
from test_phase1418 import policy, request

from strategy_engine.domain import SignalEvent
from strategy_engine.phase1415.strategies import registry
from strategy_engine.phase1460f.signals import export_fixture_signal, synthetic_instrument


def exported(**changes: object) -> dict[str, object] | None:
    series = request(policy()).data.series
    values = {
        "account_id": "f1460f00-0000-4000-8000-000000000001",
        "scenario": "python-fixture-only",
        "signal_id": "33333333-3333-4333-8333-333333333333",
        "event_id": "11111111-1111-4111-8111-111111111111",
        "quantity": 1,
        "now": series.bars[3].end,
        "expires_at": series.bars[3].end + timedelta(seconds=5),
        "cash_bound": Decimal("104"),
        "history_months": 6,
        "qualification_fingerprint": "b" * 64,
    }
    values.update(changes)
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
    from datetime import UTC, datetime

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
        exported(**changes)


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
    assert (
        exported(
            qualification_fingerprint="8b35b7d9eb40433be5cc9285eac0131f220b36eafaa6f42440630c25a3d54321"
        )
        == fixture
    )
