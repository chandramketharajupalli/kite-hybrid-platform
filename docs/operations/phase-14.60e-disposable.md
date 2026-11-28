# Phase 14.60E native disposable paper database execution packet

Prepared, not approved or executed. This is separate from the approved owner-operated operational connectivity attempt. No operational cluster, service, historical cluster, Docker installation or global configuration change is included. No new operational startup runner is generated.

## Exact approval scope

**Approval reference: `PHASE-14.60E-NATIVE-PAPER-DB-01`.** It permits one assistant-executed, bounded disposable initialization/start/test/shutdown sequence using existing PostgreSQL18.6 binaries, with fresh synthetic credentials. No automatic retry.

| Binding | Exact value |
| --- | --- |
| Owner | Non-elevated SID `S-1-5-21-3594510421-3482233528-791799643-1001` |
| Existing binaries | `C:/Program Files/PostgreSQL/18/bin`, PostgreSQL18.6 |
| New private root | `C:/Users/Chandram K/AppData/Local/KitePaperIntegration-14.60e-01` |
| New directories | Only that fresh root, `data` and `evidence`; no existing directory reuse |
| Ephemeral password file | Only `evidence/initdb.pw`, owner+SYSTEM ACL, removed immediately after initdb, including init failure |
| Endpoint | Hardcoded `127.0.0.1:55436`; no configurable external JDBC URL |
| Fresh role/database | `paper_fixture_admin` / `paper_fixture_1460e` |
| Database marker | `DISPOSABLE-PAPER-14.60E-01` |
| System identity | Minted by this one fresh initdb, recorded from pg_controldata before startup; exact match required in SQL/test checks; exclude operational ID `7703302551191064340` |
| Selected class | Only `NativePostgresPaperLedgerRepositoryIntegrationTest`, **eight unique cases** |
| Writable SQL scope | Create the single fixture database/comment; Flyway default V1–V10 plus opt-in paper V11/V12; synthetic ledger/risk fixtures and corruption probes only |
| Deadlines | initdb120s; start60s plus5s supervisor allowance; control read30s; test20min; stop60s plus5s allowance; whole window30min |
| Cleanup | One exact identity-verified fast shutdown; retain private data/evidence for review, no recursive deletion or reuse |

Read-only checks at `2026-11-28T09:01:28Z` found the proposed root absent and zero TCP rows on55436. Repeat immediately before approved work. Record the protected5432 service, operational55434 and historical-instance snapshots before/after. No command below may target those resources.

Use the pg_ctl/postgres/psql/pg_controldata pins in [the separate operational packet](phase-14.60e-postgres.md). Additional installed18.6 binary pin: `initdb.exe` SHA256 `D59423EA6106821670EA7289B6D5476FEB8741D5FDC8537DE25F22DDA1F13532`. Recheck the existing775 support pins, owner/non-elevation, no PG/library environment overrides, no reparse ancestry and private ACLs. Fail before creation on any mismatch.

## Concrete execution sequence after approval

No runner file is required: execute this bounded sequence in one owned PowerShell process so the generated password remains in memory only until cleanup. Existing hash-verified initializer helpers create owner+SYSTEM-only directories/files. Their source/pin is in the operational packet; do not execute its top-level provisioning.

1. Require the exact approval reference and fresh root/port. Create only the named private root/evidence directories. Generate32 cryptographic random bytes via .NET `RandomNumberGenerator`, encode as a new disposable password, write only the protected `initdb.pw` lease, and never print it. No operational credential is read/reused.
2. Invoke existing initdb once with the arguments below. Wait only on the retained root Process handle, at most120s; no unbounded pipe drain or process-tree wait. On nonzero/timeout stop acceptance, preserve the partial directory and perform no retry. Remove the password lease in finally before startup. Keep the password only in this owned process's memory for the Maven child.

```powershell
$pgBin = 'C:\Program Files\PostgreSQL\18\bin'
$disposableRoot = 'C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60e-01'
$disposableData = Join-Path $disposableRoot 'data'
$disposableEvidence = Join-Path $disposableRoot 'evidence'
# Exact native executable/argument list; password value is never an argument:
# initdb.exe -D $disposableData --username=paper_fixture_admin --pwfile="$disposableEvidence\initdb.pw" --auth-host=scram-sha-256 --auth-local=scram-sha-256 --encoding=UTF8 --locale=C --data-checksums
# pg_controldata.exe -D $disposableData
```

3. Record the fresh system identifier, initial control hash and directory identity. Start once with these exact native arguments, using a separate hidden native console, no redirected pg_ctl pipes and no `Start-Process -Wait` (which can wait for descendants). Retain its Process handle; use bounded root `WaitForExit(65000)`.

```powershell
# pg_ctl.exe start -D $disposableData -p "$pgBin\postgres.exe" -l "$disposableEvidence\server.log" -o '-h 127.0.0.1 -p 55436 -c timezone=UTC -c log_timezone=UTC -c fsync=on -c synchronous_commit=on -c full_page_writes=on -c logging_collector=off' -w -t 60
```

4. Before launching tests, verify the new server through PID file, canonical data/executable/command line, owner SID, creation/start ticks, retained server handle and the single127.0.0.1:55436 listener. Reject every protected PID collision. Keep the newly minted identifier as `$freshSystemIdentifier`.
5. Invoke the cached Maven CLI using existing Java21, with the exact goals/properties below. Set `PAPER_FIXTURE_DB_PASSWORD` only in that child ProcessStartInfo environment, never global/current-shell environment, CLI arguments, logs or another process. No psql/createdb authentication environment is needed: the native test first connects to the fresh cluster's fixed `postgres` database, validates identity, initial three-database/one-admin-role inventory and exclusivity, then creates only the exact fixture database/comment via JDBC. It validates identity/marker/empty schemas again before Flyway. It never starts PostgreSQL.

```powershell
# Existing Java21/cached Maven only; no installation or network retrieval.
$mavenHome = 'C:\Users\Chandram K\.m2\wrapper\dists\apache-maven-3.9.11\03d7e36a140982eea48e22c1dcac01d8862b2550b2939e09a0809bbc5182a5bc'
# Maven goals/properties (only the named native class is selected):
# -o -B -pl apps/trading-core -Pintegration -DskipUnitTests=true
# -Dpaper.native.integration.approval=PHASE-14.60E-NATIVE-PAPER-DB-01
# -Dpaper.native.expected-system-identifier=$freshSystemIdentifier
# -Dit.test=NativePostgresPaperLedgerRepositoryIntegrationTest -DforkCount=0
# test-compile compiler:testCompile@compile-integration-tests
# org.apache.maven.plugins:maven-failsafe-plugin:3.5.4:integration-test
# org.apache.maven.plugins:maven-failsafe-plugin:3.5.4:verify
```

Use direct existing `java.exe` + the cached Maven boot classworlds JAR/main/config from its existing `mvn.cmd`, preserving its Maven properties. This owns the actual JVM Process handle; `forkCount=0` keeps the selected tests in that owned JVM. No shell/process-tree kill is required. Redirect only this finite JVM's output to private logs; bound root wait and log drain by the remaining20min deadline. On timeout terminate only that retained owned JVM root and preserve evidence; no test retry. This direct CLI route avoids uncached packaging lifecycle dependencies. Offline cache failure stops; no package retrieval is included in this approval.

6. After completion/failure, remove the child credential environment reference and zero the original random-byte buffer. Managed strings are not claimed securely erasable; the owned bootstrap process exits after cleanup. Never dump environments. Recheck the retained PostgreSQL server identity before the one fast shutdown:

```powershell
# pg_ctl.exe stop -D $disposableData -m fast -w -t 60
# pg_controldata.exe -D $disposableData
```

If startup is uncertain, skip tests and identify the exact new target before that one stop. If identity is unavailable, preserve state for owner recovery; no guessed PID or process-name/tree kill. Require clean shutdown, matching fresh system ID/checksums, no target PID/process/listener, absent password lease and unchanged protected snapshots. Retain private synthetic data/logs for review; no recursive deletion, reinitialization, port reassignment or automatic retry. OS/filesystem stalls cannot be guaranteed away by user-space deadlines.

## Eight unique database cases

1. Restart replay/all durable projections and original command receipts.
2. Rollback after all staged ledger writes.
3. Concurrent cash admission plus independent-account admission.
4. Duplicate fill, source-event identity and receipt conflict protection.
5. Journal sequence and immutable evidence constraints.
6. Corrupt projection blocks recovery/admission without repair.
7. Durable risk controls/receipts/halt restart and account isolation.
8. Atomic ledger admission+risk receipt and risk halt rollback after actual staged SQL, then successful commit.

No genuine data/provider call, live trading, activated financial thresholds or operational Flyway invocation. The pre-existing container class is preserved and not selected. The two risk cases are additional tests, not duplicate counts of the six ledger cases.

## Source seal

Final harness/migration/dependency fingerprints and compile-only result below bind this revision. Approval does not authorize replacement sources. No database execution has occurred during preparation.

Compile-only validation: **33 integration sources compiled, Maven exit0**, existing Java21/Maven offline, completed2026-11-28T14:43:17+05:30. Log: `apps/trading-core/target/phase-14.60e-native-eight-compile.log`. No database connection/migration/test ran.

| Source (repository relative) | SHA-256 |
| --- | --- |
| `apps/trading-core/src/integrationTest/java/com/kitehybrid/platform/NativePostgresPaperLedgerRepositoryIntegrationTest.java` | `B06E922BB20C55A8F9CFE90F4D92D2EA91247E731D7C7E6A79FE539787602B34` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperAdmissionPolicy.java` | `00475B71000A41FDDE421A8AE6E1938B5B7CB595F32EE6D1737D4230ED411DC8` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperEodService.java` | `E37CDEC1D1FF6ADE0D314808804A63093C4F7B662F96C1B6A33F987ECFD17F5A` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperJournalCommand.java` | `BBA4A5AB9F95B7C28A7874B1CC758AF3C8EA0BA8AA2C9AEB10F74519BE22FC21` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperJournalEntry.java` | `A066D4B4C7B5F0D846217C7371ED7C4E92CC7C46A84D3B937790599BBF1613E5` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperJournalReplay.java` | `36BA19E3252DD1D69E904347C552497B5410AEE2817F1BD5CED9BD1BF8703F3E` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperLedgerFingerprint.java` | `698514D4A8D8F18933DCF046D52C9067C1695A156420666C01C6498EEA4291AD` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperLedgerRepository.java` | `A4D358AFD2742A931E85BC2337DFC87C886AD8CF941F0CA4B248D25A3797B719` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperRiskAdmissionCoordinator.java` | `11745D9ECACEA0CDAD61AE0D083D6418A1258F728E916D3836332C260C73A858` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperRiskControl.java` | `E01D11593F4700B8A19297F93E2CFE8E89CC441C2735AB9894546AFD93360287` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperRiskReceipt.java` | `F88A41528681AA55A26427A23B433921D3385D33FB226E147648CAF4C55CF9C8` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperSessionSchedule.java` | `D11468090896A325AE9B84CFF872F5B78D232F18705ABBACA847B1242D822D8A` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperSyntheticExecutionService.java` | `AEE6DCE03AE579FFF8D581E202F658ECA862E1A45D6C33B3D5DB9BBC34D4B777` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/application/PaperTransactionService.java` | `F6FAD32066D097E6B5A3F82E917E412AB04D8534288FF0DDEDE208A96841CA31` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/CapitalReservation.java` | `6317F54D47F36D3CA937610CD40EFC9E98644D8BF0C5DDA59995EF5573EF3D68` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/PaperAccount.java` | `E4E44436857600AB12638FC4623BE1FA60202DF0EA2FC02C8D00F8AC9586F7CC` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/PaperCommandReceipt.java` | `B948683E385F0FD939494886CCF581410991EBE5AE9EB64A9038088330B2DB47` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/PaperFill.java` | `F92034CFA7286579066AC28D6BD339E0E22B9CAE313FC3CEFB083D681BBBB78C` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/PaperLedger.java` | `21D2CE7EF2BF69293C6540C23B5C69D787D594F9669D1CA5DFADBABA5E2E9C1C` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/PaperOrder.java` | `DC2E705A1B0F9CF21177C83D37F187414EF51F75311BA998D826DCB5BA6F8B79` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/PaperPosition.java` | `A4BFA410E11E1C52113D5AF449624AD8860AD8D31EB7451D325151FED58D52B5` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/domain/PaperValues.java` | `6F3DF58CFB365F29AA6785A2A030A7BAE29C47775A35ADBBD6A5CC7D9DC6C349` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/infrastructure/PaperPersistenceCodec.java` | `84F15D56DC5EF608F9D9AECEA8F17F8A5BCEA2F5C5AF05F116C12DFD9656EFB5` |
| `apps/trading-core/src/main/java/com/kitehybrid/platform/paper/infrastructure/PostgresPaperLedgerRepository.java` | `F1F589947A5D867AE6A73B00335681AFA81033454283C57EB8DF20A5E3D29C45` |
| `apps/trading-core/src/main/resources/db/paper/V11__durable_synthetic_paper_ledger.sql` | `DBE59050B66B0C046AFE7F8E072A2D18C2208C917A08EA016635418BFDD31F0C` |
| `apps/trading-core/src/main/resources/db/paper/V12__durable_synthetic_paper_risk.sql` | `3022019CCFD081D84EB8484900B1A022D9029AF4F868E770EDB5BF6C1D17B6DC` |

Default V1–V10 migration manifest digest: `8D5301F738D260CF809BAC166508FC74C5866052E89054D5319415F9D287C755` (UTF-8, no BOM/trailing newline: sorted filename + `|` + uppercase SHA256 rows joined by LF;10 unchanged files).
