# Phase 14.60D portable Python recovery and fresh research validation

Date: 2026-11-28. Owner-approved portable recovery completed. No genuine market
data was acquired, no provider API invoked, and no global PATH, registry,
association, system configuration or security policy was changed.

## Verified installation

Fresh official GitHub release API metadata confirmed the exact two Phase C assets:

| Asset | Bytes | SHA-256 |
|---|---:|---|
| uv 0.13.10 Windows x64 ZIP | 15,641,577 | `297b3881fe1adfb922becc2c1613202abb41dc83ea5ff43d472aa087ca1f8683` |
| CPython 3.12.16 standalone, release 20261124 | 22,388,338 | `96694b50dcfde13d56e40346ddaa552a9cd650290e9b933cecf83c1d82226960` |

Official metadata:
[uv release](https://api.github.com/repos/astral-sh/uv/releases/tags/0.13.10),
[standalone release](https://api.github.com/repos/astral-sh/python-build-standalone/releases/tags/20261124).
Both downloaded files matched exact size and SHA-256 before extraction. Downloads
used HTTPS GitHub/official asset-CDN redirects, bounded to 120 seconds per asset.
Archive paths, member types and expanded sizes were checked before extraction;
absolute/traversal paths and links were rejected, with a 256 MiB expansion cap.

Installation: `%LOCALAPPDATA%/KitePython-14.60c-01`, newly created with inherited
ACLs removed and full access granted only to the executing owner and SYSTEM.
Complete runtime retained; explicit executables report uv 0.13.10 and Python
3.12.16. No administrator software installer or interpreter download automation
was used. Protected local recovery scripts/assets are generated evidence, not
source intended for Git.

The initial `uv sync --offline --locked --no-install-project --no-build` failed
at the expected empty-cache miss (`ruff==0.16.8`). Approved dependency retrieval
downloaded exactly 36 compatible wheels from `files.pythonhosted.org`, each chosen
from unchanged `uv.lock` and checked against its exact size/SHA-256. Total:
**27,406,060 bytes**, below 256 MiB, completed within the ten-minute retrieval
deadline, with no network retries. An initial Python urllib HTTPS-handler failure
occurred before any request or package download; explicit SSL initialization
resolved that local issue. No release or checksum verification failed.

`uv sync --find-links` still required registry-cache identity. Supported fallback:
export the unchanged lock offline with hashes, then `uv pip sync --offline
--no-index --require-hashes --no-build --find-links <verified local wheels>`.
All 36 dependencies installed. **Final offline locked project sync succeeded**:
37 resolved, 36 checked, exit 0. No Hatchling, editable project installation,
source build, unpinned dependency or new index was used. `UV_PYTHON_DOWNLOADS=never`
and cache/environment variables were process-local.

## Fresh validation

| Check | Result |
|---|---|
| pytest `test_phase1416.py`, `test_phase1460b.py`, `test_phase1418b.py` | **67 passed**, 68.45 seconds, exit 0 |
| Focused Ruff | **All checks passed**, exit 0 |
| Focused strict mypy | **No issues in 6 source files**, exit 0 |
| Repository heuristic secret scanner | **2,080 text files, 0 potential locations**, exit 0 |
| Final offline locked uv sync | **36 installed packages checked**, exit 0 |

Ruff/mypy selection is exactly Phase C's proposed imports/jobs/phase1460b and
test_phase1416/test_phase1460b scope, not a claim of whole-project lint/types.
Corrections comprise four style issues and an explicit `dict[str, Definition]`
annotation for full-family strategy lookup; no strategy/accounting change.

Initial pytest collection and mypy failed when Windows Application Control
temporarily refused native extension loading. Later direct imports succeeded;
validation was rerun without policy/configuration changes or native-module
substitutes. Another run used repository-local pytest temp storage and correctly
triggered `RESEARCH_STORAGE_MUST_BE_EXTERNAL` (29 failures, 38 passes). Corrected
final run uses the protected recovery root's external evidence directory. Earlier
failed XMLs remain under the ignored generated output root and are not reported
as passes. Final report: `target/phase-14.60d-python/pytest-external.xml`.

## Full-universe synthetic scale

Executed `synthetic_scale_probe` with `test_phase1418.request(policy())`, six
fabricated bars and a 120-second deadline:

- Mode: `SYNTHETIC_SHORT_FIXTURE_SCALE_ONLY`.
- Completed **13,380** keys: **1,115 symbols × six existing strategies × two
  historical-window labels (6,12)**.
- Ordered keys SHA-256:
  `3397b6be2a41e857db76a0cec6f43b75418457cb25eaa328ae3e92585a8266f4`.
- Elapsed **16.765 seconds**; peak traced Python memory **1,080,058 bytes**.
- Maximum in-flight datasets **1**; genuine qualified pairs **0**.

This is full-family dispatch on a short fabricated fixture, not genuine
six/twelve-month historical coverage, process RSS, profitability or qualification.
Frozen phase14/phase1415 source has no Git diff. Final `uv.lock` SHA-256 remains
`122EA77EF1EAA1252EEEAE2DBC2DF2813BC610F9BB4E0FC0FA99A11799C1EB46`.
The universe, S01-S06, windows, frozen qualification policy and Series v1 are
unchanged. No Python environment blocker remains for this validated selection.
