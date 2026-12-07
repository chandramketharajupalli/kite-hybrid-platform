import json
from datetime import date
from pathlib import Path
from unittest.mock import patch

import pytest
from test_phase14 import tariff

from strategy_engine.backtest.costs import IntradayCostSchedule
from strategy_engine.backtest.dataset import NSE
from strategy_engine.phase14.engine import Settings
from strategy_engine.phase1415.hardening import family_binding
from strategy_engine.phase1460b import historical_runner


def test_fixture_windows_share_candles_and_keep_the_requested_cutoff() -> None:
    family = family_binding(historical_runner.WINDOW_END, Settings(), tariff())
    (six, short), (twelve, long) = historical_runner.fixture_datasets(
        "NSDL BSE", "900001", family, "a" * 64
    )
    assert six.start.astimezone(NSE).date() == date(2026, 6, 1)
    assert twelve.start.astimezone(NSE).date() == date(2025, 12, 1)
    assert six.end == twelve.end
    assert six.end.astimezone(NSE).date() == date(2026, 12, 1)
    assert len(short.series.bars) == 6 and len(long.series.bars) == 12
    assert all(a is b for a, b in zip(short.series.bars, long.series.bars[6:], strict=True))
    for data in (short, long):
        assert data.series.symbol == "NSDL BSE"
        assert data.series.synthetic and data.series.quality() == ((), ())


def test_genuine_mode_denies_even_when_local_artifacts_exist(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    costs = tmp_path / "tariff.json"
    costs.write_text(tariff().model_dump_json(), encoding="utf-8")
    (tmp_path / "infy-sample.json").write_text(
        json.dumps({"symbol": "INFY", "synthetic": True, "bars": []}), encoding="utf-8"
    )
    (tmp_path / "sample-permission.json").write_text(
        json.dumps({"symbol": "INFY", "maximum_sessions": 5, "theoretical": True}),
        encoding="utf-8",
    )
    output = tmp_path / "full-family"

    with (
        patch.object(historical_runner, "run_offline") as run,
        patch.object(Path, "open") as path_open,
        patch("builtins.open") as open_file,
    ):
        assert (
            historical_runner.main(
                ["--mode", "genuine", "--costs", str(costs), "--output", str(output)]
            )
            == 2
        )

    run.assert_not_called()
    path_open.assert_not_called()
    open_file.assert_not_called()
    assert not output.exists()
    captured = capsys.readouterr()
    assert captured.out == ""
    assert captured.err == "GENUINE_RESEARCH_NOT_AUTHORIZED\n"


def test_genuine_mode_is_denied_without_offline_options(
    capsys: pytest.CaptureFixture[str],
) -> None:
    with patch.object(historical_runner, "run_offline") as run:
        assert historical_runner.main(["--mode", "genuine"]) == 2
    run.assert_not_called()
    captured = capsys.readouterr()
    assert captured.out == ""
    assert captured.err == "GENUINE_RESEARCH_NOT_AUTHORIZED\n"


@pytest.mark.parametrize("mode_args", [[], ["--mode", "offline"]])
def test_offline_cli_passes_validated_tariff_and_prints_receipt(
    tmp_path: Path, capsys: pytest.CaptureFixture[str], mode_args: list[str]
) -> None:
    schedule = tariff()
    costs = tmp_path / "tariff.json"
    costs.write_text(schedule.model_dump_json(), encoding="utf-8")
    output = tmp_path / "full-family"
    receipt = {"mode": "SYNTHETIC_ONLY", "rows": 13_380, "genuine_qualified_pairs": 0}

    with patch.object(historical_runner, "run_offline", return_value=receipt) as run:
        assert (
            historical_runner.main([*mode_args, "--costs", str(costs), "--output", str(output)])
            == 0
        )

    run.assert_called_once_with(output, schedule)
    assert isinstance(run.call_args.args[1], IntradayCostSchedule)
    captured = capsys.readouterr()
    assert captured.err == ""
    assert json.loads(captured.out) == receipt


@pytest.mark.parametrize("fault", ["malformed", "invalid_schedule", "oversized"])
def test_invalid_costs_fail_before_offline_runner(
    tmp_path: Path, capsys: pytest.CaptureFixture[str], fault: str
) -> None:
    costs = tmp_path / "tariff.json"
    if fault == "malformed":
        costs.write_text("{", encoding="utf-8")
    elif fault == "invalid_schedule":
        costs.write_text('{"brokerage_rate":"-0.5"}', encoding="utf-8")
    else:
        costs.write_bytes(b" " * (1024 * 1024) + tariff().model_dump_json().encode("utf-8"))
    output = tmp_path / "full-family"

    with patch.object(historical_runner, "run_offline") as run:
        assert historical_runner.main(["--costs", str(costs), "--output", str(output)]) == 2

    run.assert_not_called()
    assert not output.exists()
    captured = capsys.readouterr()
    assert captured.out == ""
    assert captured.err
