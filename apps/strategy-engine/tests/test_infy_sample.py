import json
from datetime import date
from io import BytesIO, StringIO
from typing import Any
from unittest.mock import patch

import pytest
from test_phase14 import START, sample, tariff

from strategy_engine.backtest.dataset import instant_text
from strategy_engine.phase14.engine import FIVE
from strategy_engine.phase1460b.infy_sample import (
    INPUT_LIMIT,
    REQUEST_VERSION,
    SUMMARY_VERSION,
    main,
    summarize,
)


@pytest.fixture
def envelope() -> dict[str, Any]:
    prices = (100,) * 3 + (103,) * 72
    series = sample(prices).model_copy(update={"symbol": "INFY"})
    return {"schema_version": REQUEST_VERSION, "series": series.model_dump(mode="json")}


def sample_stream(payload: bytes) -> BytesIO:
    return BytesIO(tariff().model_dump_json().encode("utf-8") + b"\n" + payload)


def test_complete_session_emits_six_aggregates(envelope: dict[str, Any]) -> None:
    output = StringIO()
    errors = StringIO()
    status = main(
        [],
        sample_stream(json.dumps(envelope).encode("utf-8")),
        output,
        errors,
    )
    assert status == 0
    assert errors.getvalue() == ""
    result = json.loads(output.getvalue())
    assert result.keys() == {
        "schema_version",
        "symbol",
        "synthetic",
        "bars",
        "genuine_qualification",
        "strategies",
    }
    assert result["schema_version"] == SUMMARY_VERSION
    assert result["symbol"] == "NSE:INFY"
    assert result["bars"] == 75
    assert result["synthetic"] is True and result["genuine_qualification"] is False
    assert [row["strategy"] for row in result["strategies"]] == [f"S{i:02}" for i in range(1, 7)]
    assert all(
        row.keys() == {"strategy", "trades", "wins", "net_pnl_inr"}
        and isinstance(row["net_pnl_inr"], str)
        for row in result["strategies"]
    )
    assert result["strategies"][-1]["trades"] == 1


@pytest.mark.parametrize(
    ("key", "value"), [("synthetic", False), ("synthetic", "true"), ("source", "KITE")]
)
def test_real_or_ambiguous_provenance_denied_before_simulation(
    envelope: dict[str, Any], key: str, value: object
) -> None:
    envelope["series"][key] = value
    with patch("strategy_engine.phase1460b.infy_sample.simulate") as run:
        with pytest.raises(ValueError, match="GENUINE_RESEARCH_NOT_AUTHORIZED"):
            summarize(json.dumps(envelope).encode("utf-8"), tariff())
        run.assert_not_called()


@pytest.mark.parametrize(
    ("key", "value"),
    [
        ("symbol", "SBIN"),
        ("exchange", "BSE"),
        ("interval", "minute"),
        ("corporate_actions_reviewed", "true"),
        ("from_inclusive", instant_text(START - FIVE)),
        ("as_of", instant_text(START + 74 * FIVE)),
    ],
)
def test_scope_and_completed_boundary_are_fixed(
    envelope: dict[str, Any], key: str, value: object
) -> None:
    envelope["series"][key] = value
    with pytest.raises(ValueError):
        summarize(json.dumps(envelope).encode("utf-8"), tariff())


@pytest.mark.parametrize("bar_fault", ["missing", "duplicate", "open_interest"])
def test_cash_sample_requires_all_unique_bars(envelope: dict[str, Any], bar_fault: str) -> None:
    bars = envelope["series"]["bars"]
    if bar_fault == "missing":
        bars.pop()
    elif bar_fault == "duplicate":
        bars[-1] = bars[-2]
    else:
        bars[-1]["open_interest"] = "1"
    with pytest.raises(ValueError):
        summarize(json.dumps(envelope).encode("utf-8"), tariff())


def test_claimed_scope_fields_and_cost_schedule_are_not_inferred(envelope: dict[str, Any]) -> None:
    data = json.dumps(envelope).encode("utf-8")
    expired_costs = tariff().model_copy(update={"effective_to": date(2026, 1, 1)})
    with pytest.raises(ValueError, match="COST_SCHEDULE_NOT_EFFECTIVE"):
        summarize(data, expired_costs)
    envelope["series"].pop("exchange")
    with pytest.raises(ValueError, match="INVALID_SAMPLE_SCOPE"):
        summarize(json.dumps(envelope).encode("utf-8"), tariff())


@pytest.mark.parametrize(
    "payload",
    [
        b" " * (INPUT_LIMIT + 1),
        b"{\xff}",
        b'{"schema_version":"InfyInMemoryBacktest.v1","series":{"synthetic":false,"synthetic":true}}',
        b'{"schema_version":"InfyInMemoryBacktest.v1","series":{},"extra":"do-not-log"}',
        b'{"schema_version":"InfyInMemoryBacktest.v1","series":{}} {}',
        b'{"schema_version":"InfyInMemoryBacktest.v1","series":{"volume":NaN}}',
    ],
    ids=["oversized", "invalid-utf8", "duplicate-key", "extra-field", "trailing-json", "nan"],
)
def test_malformed_input_emits_only_fixed_error(payload: bytes) -> None:
    output = StringIO()
    errors = StringIO()
    assert main([], sample_stream(payload), output, errors) == 2
    assert output.getvalue() == ""
    assert errors.getvalue() == "INFY_SAMPLE_REJECTED\n"


def test_missing_tariff_line_is_rejected(envelope: dict[str, Any]) -> None:
    output = StringIO()
    errors = StringIO()
    payload = BytesIO(json.dumps(envelope).encode("utf-8"))
    assert main([], payload, output, errors) == 2
    assert output.getvalue() == ""
    assert errors.getvalue() == "INFY_SAMPLE_REJECTED\n"


def test_unresolved_sample_produces_no_partial_aggregate(envelope: dict[str, Any]) -> None:
    envelope["series"]["bars"][-1]["volume"] = 0
    with pytest.raises(ValueError, match="UNRESOLVED_SAMPLE_EXIT"):
        summarize(json.dumps(envelope).encode("utf-8"), tariff())
