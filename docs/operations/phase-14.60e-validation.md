# Phase 14.60E discovery comparability and Python regression

Date: 2026-11-28. Read-only discovery audit plus isolated synthetic Python tests.
No environment installation, dependency download, genuine data, provider API or
database execution occurred in this scope.

## Java Phase D evidence audit

The existing successful Phase D `final-unit.log` and current Surefire XMLs were
cross-checked; this audit is not a new Java execution claim.

| Evidence | Count |
|---|---:|
| `Running` classes in final successful Maven log | 123 |
| Distinct log classes | 123 |
| Surefire XML report classes | 123 |
| XML testcases | 2,040 |
| Distinct `(classname, testcase name)` identities | 2,040 |
| Duplicate identities | 0 |
| Parameter display identities containing `[` | 1,254 |
| Top-level compiled unit classfiles | 127 |
| Nested/helper compiled classfiles | 94 |

All 123 executing classes have exactly one report. The four top-level compiled
classes without a test report are fixture/support classes: `ContinuityFixtures`,
`KiteMarketDataTestSupport`, `KiteTradingReadFixtures`, `InstrumentFixtures`.
Surefire's existing `**/*.class` include delegates discovery to JUnit; it does
not mean every helper class executes as a test. The evidence contains no repeated
class execution or duplicate testcase identity. Parameterized invocations account
for many more executed cases than source files or method declarations.

Earlier targeted selections such as the 482-case Phase C run and the 235-case
changed-source/architecture selection have different selectors and cannot be
compared as whole-project test totals. The 2,040 count belongs to Phase D's full
unit execution; integration compile-only evidence must remain separate.

## Fresh Python execution

Reused the approved protected CPython 3.12.16 environment and existing 36 locked
dependencies without changes. Explicit `PYTHONPATH=src`, bytecode writing disabled,
pytest cache provider disabled, `--assert=plain`, and a fresh external fixture
directory under the approved protected recovery root were used.

Selection: `test_phase1416.py`, `test_phase1460b.py`, `test_phase1418b.py`.
**67 passed in 69.07 seconds, exit 0**. Fresh report:
`target/phase-14.60e-validation/pytest.xml` (repository root).
Its 67 `(classname, name)` identities are unique. The previous Phase D report also
has 67 unique identities. No suite was duplicated to inflate either count.

Final unchanged lock SHA-256:
`122EA77EF1EAA1252EEEAE2DBC2DF2813BC610F9BB4E0FC0FA99A11799C1EB46`.
Frozen phase14/phase1415 sources have no Git diff. No universe, strategy, window,
execution/accounting policy or qualification threshold changed. The Phase D scale
result remains prior evidence; this scope did not rerun that unchanged probe.

## Fresh Phase E full Java comparison

Root's final offline full unit run completed at 14:45:55 local with Maven exit 0:
**2,059 tests, zero failures/errors/skips**. This fresh result supersedes the
previous Phase D full result for current Phase E source. The fresh Surefire audit
contains **125 report classes, 2,059 testcases, 2,059 distinct `(classname, name)`
identities and zero duplicate identities**. The difference from Phase D is exactly
19 new cases: seven EOD workflow, nine risk admission coordinator, and three
additional PostgreSQL adapter contract cases. There is no duplicate-discovery
increase. Evidence: `apps/trading-core/target/phase-14.60e-tests/full-unit.log`.
Native disposable integration is not included in this unit result. The owner
subsequently approved the sealed packet and one execution occurred: initdb and
startup exited0; Maven exited1 with one suite-initialization error at the
pre-migration identity gate. None of the eight test bodies or migrations ran.
One identity-verified shutdown exited0; separate inspection confirmed clean stop.
See [the result](phase-14.60e-disposable-result.md) for evidence limits.

The corrected current identity SQL uses `host(inet_server_addr())` rather than
`inet_server_addr()::text`, which includes the netmask. Its compile-only run
passed33 integration sources, Maven exit0, at15:01:16 local. Evidence:
`apps/trading-core/target/phase-14.60e-tests/native-identity-fix-compile.log`.
This revision has not run against PostgreSQL. The sealed original packet and
its original source revision remain unchanged historical evidence.
