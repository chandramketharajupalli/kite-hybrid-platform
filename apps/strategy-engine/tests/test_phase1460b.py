"""Synthetic-only regression coverage; no provider or operational DB."""

import json
from decimal import Decimal
from pathlib import Path
from unittest.mock import patch

import pytest
from test_phase1416 import NOW
from test_phase1416 import request as import_request
from test_phase1418 import policy, request

from strategy_engine.phase1416.imports import import_local, publish
from strategy_engine.phase1460b.causal import (
    ROUTE_VERSION,
    family_keys,
    simulate,
    synthetic_scale_probe,
)


@pytest.mark.parametrize("source_class", ["AUTHORIZED_LOCAL_EXPORT", "UNVERIFIED_LOCAL_DATA"])
def test_reject_before_reading_candles_or_creating_outputs(
    tmp_path: Path, source_class: str
) -> None:
    req = import_request(tmp_path).model_copy(update={"source_class": source_class})
    with patch("strategy_engine.phase1416.imports.read_json") as read:
        with pytest.raises(ValueError, match="GENUINE_DATA_IMPORT_NOT_AUTHORIZED"):
            import_local(req, tmp_path / "store", now=NOW)
        read.assert_not_called()
    assert not (tmp_path / "store").exists()


def test_direct_raw_export_publish_denied_before_directory_creation(tmp_path: Path) -> None:
    target = tmp_path / "uncreated" / "candles.json"
    with pytest.raises(ValueError, match="^RAW_CANDLE_PERSISTENCE_NOT_AUTHORIZED$"):
        publish(target, json.dumps({"bars": [{"open": "100"}]}).encode())
    assert not target.parent.exists()


@pytest.mark.parametrize("volume", [0, 1, 100, 999999])
def test_next_candle_future_ohlcv_does_not_size_earlier_entry(volume: int) -> None:
    r = request(policy())
    base = simulate(r.data.series, r.definition, r.settings, r.costs)
    future = r.data.series.bars[4].model_copy(
        update={"volume": volume, "high": Decimal(110), "low": Decimal(90), "close": Decimal(103)}
    )
    series = r.data.series.model_copy(
        update={"bars": (*r.data.series.bars[:4], future, *r.data.series.bars[5:])}
    )
    changed = simulate(series, r.definition, r.settings, r.costs)
    assert base.result.entry_decisions == changed.result.entry_decisions
    assert base.route_version == ROUTE_VERSION
    assert not changed.genuine_qualification


def test_route_and_genuine_data_cannot_silently_fall_back() -> None:
    r = request(policy())
    with pytest.raises(ValueError, match="INCOMPATIBLE"):
        simulate(r.data.series, r.definition, r.settings, r.costs, expected_route="legacy")
    with pytest.raises(ValueError, match="GENUINE_RESEARCH"):
        simulate(
            r.data.series.model_copy(update={"synthetic": False}), r.definition, r.settings, r.costs
        )


def test_frozen_family_keys_are_exact() -> None:
    keys = tuple(family_keys())
    assert len(keys) == len(set(keys)) == 13380
    assert {months for _, months, _ in keys} == {6, 12}
    assert {strategy for _, _, strategy in keys} == {f"S{i:02d}" for i in range(1, 7)}
    assert len({symbol for symbol, _, _ in keys}) == 1115


def test_scale_cancellation_cannot_report_completion() -> None:
    r = request(policy())
    with pytest.raises(ValueError, match="SYNTHETIC_SCALE_CANCELLED"):
        synthetic_scale_probe(r.data.series, r.settings, r.costs, cancelled=lambda: True)
