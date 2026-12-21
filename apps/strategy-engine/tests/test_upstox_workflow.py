"""Run the local Upstox entry points through real fixture acquisition and reporting."""

import csv
import json
import sys
from collections import Counter
from collections.abc import Iterator
from datetime import datetime, timedelta
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

import pytest
from pydantic import SecretStr
from test_upstox_corpus import INFY, REVIEW, fixture, master, pacer
from test_upstox_history import NOW, candle, response

from strategy_engine.backtest.dataset import Calendar
from strategy_engine.phase1460b.upstox_corpus import MONTHS, PrivateResearchGrant
from strategy_engine.phase1460b.upstox_history import AnalyticsToken, CandleRequest
from strategy_engine.phase1460b.upstox_infy_pilot import PILOT_COSTS
from strategy_engine.phase1460b.upstox_instruments import bind_instrument
from strategy_engine.phase1460b.upstox_workflow import load_plan, main, run_rehearsal


@pytest.fixture
def work() -> Iterator[Path]:
    # Keep the corpus checkpoint path within the Windows test host's path limit.
    with TemporaryDirectory(prefix="up") as directory:
        yield Path(directory)


def calendar_input(calendar: Calendar) -> dict[str, object]:
    return {
        "version": calendar.version,
        "source": calendar.source,
        "fingerprint": calendar.fingerprint,
        "days": [
            {
                "date": day.date.isoformat(),
                "status": day.status,
                "sessions": [
                    {"open": f"{session.open:%H:%M}", "close": f"{session.close:%H:%M}"}
                    for session in day.sessions
                ],
            }
            for day in calendar.days
        ],
    }


def inputs(root: Path) -> tuple[list[str], Path]:
    reviewed = root / "reviewed.json"
    master_path = root / "master.json"
    costs = root / "costs.json"
    reviewed.write_text(
        json.dumps(
            {
                "schema_version": "UpstoxReviewedCorpusInputs.v1",
                "identities": [vars(INFY)],
                "reviews": {
                    "INFY": {
                        "evidence_sha256": REVIEW.evidence_sha256,
                        "calendar_profile": "NSE",
                    }
                },
                "calendar_profiles": {
                    "NSE": [calendar_input(calendar) for calendar in REVIEW.calendars]
                },
            }
        ),
        encoding="utf-8",
    )
    master_path.write_bytes(master(INFY))
    costs.write_text(PILOT_COSTS.model_dump_json(), encoding="utf-8")
    return ["--reviewed-inputs", str(reviewed), "--master", str(master_path)], costs


def test_plan_prints_frozen_family_and_verified_request_count(
    work: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    args, _ = inputs(work)
    assert main(["plan", *args]) == 0
    proof = json.loads(capsys.readouterr().out)
    assert proof["symbols"] == 1115
    assert proof["evaluations"] == 13380
    assert proof["permitted_historical_requests"] == 0
    assert proof["reviewed_request_count"] == 12
    assert proof["coverage"] == {"READY": 1, "UPSTOX_IDENTITY_REVIEW_MISSING": 1114}
    assert [window["months"] for window in proof["windows"]] == [6, 12]


def test_rehearsal_resumes_corpus_and_writes_full_family(
    work: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    args, costs = inputs(work)
    fixtures = work / "fixtures"
    (fixtures / INFY.label).mkdir(parents=True)
    corpus = work / "corpus"
    report = work / "report"
    binding = bind_instrument(INFY, master(INFY))

    def response_file(month: int) -> Path:
        return fixtures / INFY.label / f"{MONTHS[month].start.isoformat()}.json"

    for month in range(3):
        response_file(month).write_bytes(fixture(CandleRequest(binding, MONTHS[month])))
    plan = load_plan(Path(args[1]), Path(args[3]))
    with patch("strategy_engine.phase1460b.upstox_workflow.datetime", wraps=datetime) as clock:
        clock.now.return_value = NOW
        with pytest.raises(ValueError, match="UPSTOX_INPUT_FILE_REQUIRED"):
            run_rehearsal(plan, PILOT_COSTS, corpus, report, fixtures)
        assert not report.exists()
        assert not (corpus / "corpus.json").exists()
        for month in range(3):
            response_file(month).unlink()
        for month in range(3, len(MONTHS)):
            response_file(month).write_bytes(fixture(CandleRequest(binding, MONTHS[month])))
        assert (
            main(
                [
                    "rehearse",
                    *args,
                    "--costs",
                    str(costs),
                    "--corpus",
                    str(corpus),
                    "--report",
                    str(report),
                    "--fixtures",
                    str(fixtures),
                ]
            )
            == 0
        )

    result = json.loads(capsys.readouterr().out)
    assert result["mode"] == "SYNTHETIC_ONLY"
    assert result["rows"] == 13_380
    assert result["genuine_qualifications"] == 0
    assert result["strategies"] == [f"S{i:02d}" for i in range(1, 7)]
    with (report / "qualification-ledger.csv").open(encoding="utf-8", newline="") as stream:
        rows = list(csv.DictReader(stream))
    assert len({(row["symbol"], row["months"], row["strategy_id"]) for row in rows}) == 13380
    assert Counter(row["status"] for row in rows if row["symbol"] == "NSDL BSE") == {
        "DATA_UNAVAILABLE": 12
    }


def test_private_cli_denies_without_trusted_authority_before_local_plan(
    work: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    with patch("strategy_engine.phase1460b.upstox_workflow.load_plan") as load:
        assert (
            main(
                [
                    "private",
                    "--reviewed-inputs",
                    str(work / "reviewed.json"),
                    "--master",
                    str(work / "master.json"),
                ]
            )
            == 2
        )
    assert capsys.readouterr().err == "UPSTOX_PRIVATE_ACCESS_DENIED\n"
    load.assert_not_called()
    assert list(work.iterdir()) == []


def test_injected_private_authority_uses_masked_token_and_mock_transport(
    work: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    args, costs = inputs(work)
    directory = (work / "corpus").resolve()
    report = directory / "report"
    plan = load_plan(Path(args[1]), Path(args[3]))
    grant = PrivateResearchGrant(
        plan.sha256,
        "b" * 64,
        directory,
        NOW - timedelta(minutes=1),
        NOW + timedelta(days=1),
        "PRIVATE_HISTORICAL_RESEARCH",
    )
    invoke = [
        "private",
        *args,
        "--costs",
        str(costs),
        "--corpus",
        str(directory),
        "--report",
        str(report),
    ]
    token = "fixture-only-analytics-token"

    def local_response(url: str, headers: dict[str, str], limit: int) -> bytes:
        assert url.startswith("https://api.upstox.com/v3/historical-candle/NSE_EQ%7CINE009A01021/")
        assert headers["Authorization"] == f"Bearer {token}"
        assert limit > 0
        return response(candle(f"{url.rsplit('/', 1)[1]}T09:15:00+05:30"))

    console = Mock()
    console.isatty.return_value = True
    with (
        patch("strategy_engine.phase1460b.upstox_corpus.datetime", wraps=datetime) as clock,
        patch("strategy_engine.phase1460b.upstox_corpus.StartPacer", return_value=pacer()),
        patch(
            "strategy_engine.phase1460b.upstox_corpus.sys",
            Mock(stdin=console, stdout=console, stderr=console, platform=sys.platform),
        ),
        patch(
            "strategy_engine.phase1460b.upstox_infy_pilot._masked_token",
            return_value=AnalyticsToken(SecretStr(token)),
        ) as masked,
        patch(
            "strategy_engine.phase1460b.upstox_infy_pilot._read_https",
            side_effect=local_response,
        ) as transport,
    ):
        clock.now.return_value = NOW
        assert main(invoke, authority=lambda *_: None) == 2
        assert capsys.readouterr().err == "UPSTOX_WORKFLOW_PRIVATE_REJECTED\n"
        masked.assert_not_called()
        transport.assert_not_called()
        assert not directory.exists()
        assert main(invoke, authority=lambda *_: grant) == 0
    masked.assert_called_once_with()
    assert transport.call_count == 12
    console_report = capsys.readouterr()
    assert token not in console_report.out
    assert token not in console_report.err
    assert json.loads(console_report.out)["mode"] == "PRIVATE_HISTORICAL_RESEARCH_ONLY"
    for artifact in directory.rglob("*.json"):
        assert token.encode() not in artifact.read_bytes()
