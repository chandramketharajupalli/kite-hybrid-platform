# Development Entra authentication — inactive until separately authorized

This profile establishes diagnostic operator sessions only. It never grants access
to protected Trading APIs or trading mutations. Production remains deny-only.
Source preparation does not authorize application startup, credential loading,
provider requests, database creation or migration.

## Owner prerequisites

Approve a single workforce tenant, its exact v2 issuer, confidential Web client ID,
application-specific subject, and the exact registered callback:
`https://localhost:8443/api/development/operator-auth/callback`.
Use direct TLS bound to 127.0.0.1 with a browser-trusted external development
certificate. Do not enable forwarded headers or introduce a reverse proxy for
this first test. Do not change existing Kite callback settings.

Review the actual enforced Conditional Access authentication-strength policy.
An `acrs` claim alone is not proof of an enforced MFA policy. Independently
prepare a small UTF-8 JSON approval file containing `issuer`, `clientId`,
`subject`, `authenticationContext`, `policyVersion` and the boolean
`enforcedAuthenticationStrengthReviewed`. Record its SHA-256 independently.
The application checks that binding and exact fields; it does not query the
tenant or certify the owner's review. Never trust the first login to enroll a
subject. Unknown subjects remain denied.

Set the following external `operator.entra-development` properties only after
owner approval: `issuer`, `client-id`, `subject`, `callback`,
`authentication-context`, `approval-file`, `approval-sha256`,
`client-credential-file`, `database-url`, `database-user`,
`database-password-file`, `policy-version`, `selected-account`, `accounts`,
`permissions`, `absolute-lifetime`, `inactivity`, `authentication-age`.
Keep credentials in separately ACL-restricted regular files outside the checkout;
properties contain absolute references, never credential values. Paths through
symbolic links or special filesystem objects are rejected. The owner must verify
OS ACLs; the Java path checks do not certify ACL ownership.

The first implementation supports confidential-client secret POST, with the
secret read only during explicitly enabled application initialization. Certificate
client authentication is not implemented. Never place credentials in command
arguments, logs, this runbook, a test packet or Git. Configure credential rotation
and owner recovery before any real-provider test.

## Activation boundary

Both `development` and `entra-development` profiles and
`operator.entra-development.enabled=true` are required. The shipped profile keeps
the switch false. An enabled `production` profile or invalid safety settings
fails startup. TLS certificate/key material is external and must be approved
separately. No production identity provider is registered.

Required settings are loopback binding, TLS enabled, Secure and HttpOnly servlet
cookies, SameSite=Lax, no cookie Domain, cookie-only session tracking, forwarded
headers disabled and automatic Flyway disabled. Keep all Kite REST/market/order,
operator-control and live-test switches off. Keep PAPER, emergency stop and
disabled live trading. No OIDC token is retained for Graph or broker access.

## Dedicated database and history

Use the separately authorized registry database `phase1447o_registry_dev` on
`127.0.0.1:55432` with `phase1447o_registry_runtime`, and the separate primary
database `phase1447o_app_dev` with `phase1447o_app_runtime`. Never use the existing
Compose `postgres-data` database. Keep `phase1447o_migrator` exclusively for
separately authorized provisioning. The application does not run
migrations. Before launch, separately validate/apply V1–V14 from migration zero
with `public.flyway_schema_history` and these locations:

- `classpath:db/migration`
- `classpath:db/historical`
- `classpath:db/evidence`
- `classpath:db/operator`

Do not repair, baseline or migrate an existing database automatically.
The registry writes only owner/session/audit tables in `trading`; its internal
DataSource is not a Spring DataSource bean and does not replace other persistence.
The base application datasource still needs separately supplied safe dedicated
development settings. PostgreSQL roles must enforce the intended table access.

Original grants and absolute expiration are immutable. Revoked rows and audit
records are retained; DELETE/TRUNCATE is prohibited. Agree retention and
disposal before real identity data is stored. The audit records contain action
and time, not a complete tenant/security audit trail. No retention deletion is
implemented.

## Browser flow and failures

Open GET `/api/development/operator-auth/login`; its form supplies a session CSRF
token. POST login creates state/nonce/PKCE and redirects. GET callback is consumed
exactly once by the existing adapter, which performs token verification and
session-ID rotation before durable establishment. No framework OAuth2 login
filter also consumes the request.

The opaque registry handle stays in the server-side servlet session. The
SecurityContext contains a diagnostic marker with no Trading authorities.
GET status checks the registry and server-selected account/permission each time;
it returns only diagnostic readiness and `productionAuthorized=false`.
POST logout requires CSRF, attempts durable revocation, clears context and
invalidates the browser session. A registry failure returns unconfirmed
revocation, never a false success. Operator recovery must revoke any remaining
session before a later controlled test. Provider-wide logout/revocation is not
implemented.

Login transactions are process-local, bounded to 32 and expire after three
minutes. Restart loses pending transactions and fails closed. Run one instance.
Token and JWKS requests use exact tenant endpoints, normal TLS verification,
five-second connection and ten-second request/read limits, no redirects and
bounded bodies. JWKS network refresh is rate-limited to once per 30 seconds;
unknown keys/outages can temporarily deny login. Nimbus supplies its key cache.
No token refresh, UserInfo request or provider-wide revocation feed is enabled.

Disable HTTP wire/debug logging and callback query-string access logging in the
actual deployment. Never export headers, codes, tokens, cookies or client secrets.
Use redacted status and correlation-independent outcome evidence only.

## Validation and later manual smoke test

The offline packet targets 20 configuration/security methods followed by four
disposable PostgreSQL methods only after complete Stage 1 acceptance. No real
provider or credentials enter these tests. RSA tests use generated synthetic keys;
token exchange and servlet behavior remain synthetic.

A real browser smoke test needs separate bounded authorization specifying tenant,
client, subject, policy evidence, callback, credential references, approved
network endpoints, dedicated database, time window and cleanup. Record only
redacted outcomes: MFA policy confirmation, diagnostic status, denied Trading
reads/mutations, logout and expired/replayed-session denial. Do not infer
deployed-cookie, proxy, recovery or provider-revocation security from offline tests.

## Windows-native preparation (Phase 14.48A)

`scripts/Start-NativeDevelopment.ps1` currently implements **dry-run validation
only**, including when `-DryRun` is omitted. It has no execute switch, Java
invocation, Maven invocation, database client or network operation. A successful
result is configuration preparation, not application, TLS, database or provider
readiness. Do not use `Use-DevelopmentInfrastructure.ps1` for this workflow: that
helper resolves Compose settings and targets port 5432.

Use an installed Windows JDK 21 and Windows PowerShell 5.1. The validator reads
the JDK release metadata and executable version without executing Java. It does
not install Java, modify JAVA_HOME, repackage Spring Boot or download dependencies.
The application invocation is constructed internally as separate arguments:
`'-Duser.timezone=UTC'`, `'-cp'`, the verified classpath, and
`com.kitehybrid.platform.bootstrap.TradingCoreApplication`. Never leave the dotted
JVM option unquoted in a PowerShell command. No invocation or configuration values
are printed.

### External configuration and approvals

Copy `scripts/native-development.example.json` to an owner-controlled directory
outside the checkout. Every angle-bracket placeholder requires an independently
approved value. Do not store a completed configuration in Git. JSON property
values are strings; unrecognized fields, arbitrary Spring properties and unresolved
placeholders are rejected. There is no generic argument or configuration override.

Both datasource URLs must use exactly `127.0.0.1:55432`: primary database
`phase1447o_app_dev` with `phase1447o_app_runtime`, and registry database
`phase1447o_registry_dev` with `phase1447o_registry_runtime`. Keep separate
credential references for these distinct runtime roles and databases. Phase
14.49A enforces this narrower application allowlist even if an older dry-run
validator accepts a broader `phase1447o_*` name. A separate migration identity is
an owner provisioning prerequisite,
never an application credential. No `trading`, `kite_hybrid_dev`, `postgres`,
`evidence_fixture_*`, port 5432, remote host, JDBC query parameters or URL fallback
is accepted. This syntactic check does not establish live ownership or privileges.

### Application guards and direct launch (Phase 14.49A)

Application-level datasource checks apply before an active primary pool or
Flyway can be constructed and validate the registry independently. They inspect
effective Spring configuration, including environment variables, JVM system
properties, Spring command-line arguments, profile configuration and imports.
Starting Java directly or from an IDE does not waive these restrictions.

Activate both `development` and `entra-development` explicitly for this workflow;
do not add `paper`, `test`, `production` or another profile. A default profile is
insufficient for datasource use. Keep `spring.flyway.enabled=false` and
`spring.sql.init.mode=never`. The primary datasource accepts only `url`,
`username` and `password`; Hikari/driver/JNDI/pool overrides and separate Flyway
connection credentials/URLs are rejected instead of supplying alternate targets.

The only accepted primary URL is
`jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev`, with explicit username
`phase1447o_app_runtime` and a nonempty privately supplied
`spring.datasource.password`. The only accepted registry URL is
`jdbc:postgresql://127.0.0.1:55432/phase1447o_registry_dev`, with explicit
`operator.entra-development.database-user=phase1447o_registry_runtime` and
`operator.entra-development.database-password-file`. The latter must reference
the owner's approved external secret file; the registry never falls back to
primary credentials. Do not put primary password values in a launch command,
manifest, runbook or diagnostic output.

The early guard validates an explicit absolute normalized local credential-file
reference. Before registry datasource construction, the existing Entra secret
reader checks path/file safety and nonempty secret contents. These checks do not
certify owner ACLs or database credential validity; owner custody review remains
required.

Wrong/missing URLs or runtime identities, malformed URLs and privileged identities
fail closed. Exact URL matching excludes JDBC parameters, aliases, alternate
ports and protected fixture/migration-evidence databases. An acceptable URL is
not evidence that a database exists, a password is valid, a role is unprivileged
or the approved cluster is listening. Owner provisioning and custody checks in
the [native provisioning runbook](native-development-provisioning.md) remain
prerequisites. PAPER, emergency stop, disabled live trading, broker REST, order
execution and risk execution remain required; Entra approval and authorization
checks continue to apply.

On rejection, retain only `Development datasource configuration rejected:` and
its fixed reason, then stop. Reasons identify the category (for example,
`primary-target`, `registry-identity`, `registry-credential-reference`, `profiles`,
`trading-safety` or `binding`) without disclosing the submitted value. Review
the selected profiles and effective property sources locally, including inherited
overrides and imported files. Do not print raw exception causes or configuration
values to diagnose a suspected credential error. Correct the reviewed input;
do not retry with a migration identity or fixture administrator. No database
repair or credential rotation is performed automatically. A direct launch still
requires separate bounded authorization; Phase 14.49A runs offline checks only.
Operational readiness remains NO_GO.

Keep three distinct nonempty regular files for the primary database password,
registry database password and confidential-client secret. Keep the approved PEM
certificate and private key external too. The dry run checks metadata and ACLs;
it does not open credential or private-key contents. Consequently it cannot prove
that a nonempty credential is valid, that a key matches its certificate, or that
the certificate is trusted/unexpired. Those are separate owner TLS checks. This
packet has no encrypted-private-key password channel; do not put a key password
in JSON. Select an approved PEM arrangement compatible with the eventual runner.

For configuration, credentials, TLS references, approval files and manifests,
disable inherited ACLs on the file and its immediate containing directory. Allow
only the current operator SID, SYSTEM and local Administrators; ownership must
belong to one of those principals. Broad Allow entries fail even if a Deny entry
also exists. Reparse points anywhere in referenced paths, UNC paths and alternate
data streams are rejected. The validator never changes ACLs. The owner must also
review ancestor directory replacement rights, privileged access and backups;
these checks are not a full Windows custody certification.

The existing Entra approval JSON has exactly `issuer`, `clientId`, `subject`,
`authenticationContext`, `policyVersion`, and boolean
`enforcedAuthenticationStrengthReviewed`. Bind the exact owner-reviewed file with
`approvalSha256`. Subject enrollment must never be inferred from the first login.

A separate `operationsApprovalFile`, bound by `operationsApprovalSha256`, has
exactly these fields:

- `primaryDatabaseUrl`, `primaryDatabaseUser`, `registryDatabaseUrl`,
  `registryDatabaseUser`: exact approved configuration values.
- `certificateSha256`: SHA-256 of the approved certificate; `privateKeyFile`:
  exact approved external key path. No private-key fingerprint or content is logged.
- Boolean `tlsApproved`, `callbackRegistered`, `retentionApproved`,
  `recoveryApproved`: all true only after actual owner review.
- `retentionReference`, `recoveryReference`: non-secret identifiers for the approved
  retention/disposal policy and credential/session recovery procedure.

Approval hashes bind supplied evidence; they do not independently certify the
tenant policy, certificate, database grants or the owner's assertions. Protect
and review these manifests separately. Session durations use positive whole
seconds followed by `s`: absolute lifetime at most 86400, inactivity no greater
than that lifetime, authentication age at most 3600. Permissions remain diagnostic;
they never authorize protected Trading APIs.

### Application runtime inventory

Use the previously qualified selected-project inventory as `inventoryFile`, with
its independently reviewed SHA-256. CSV columns are exactly `Coordinate`, `Scope`,
`Bytes`, `SHA256`, `Path`. Coordinates use `group:artifact:jar:version`; compile and
runtime rows enter the classpath. Test-only rows are excluded without requiring
their binaries. No omitted-conflict dependency or test-only SnakeYAML override is
added. The validator checks every selected file's size, hash, ZIP manifest and
duplicate artifact identity, including the pinned Boot/JDBC/Flyway coordinates.
Complete graph selection must come from the accepted Maven resolution evidence;
an arbitrary hand-written inventory does not prove transitive closure.

`applicationManifestFile` is an independently reviewed CSV with exactly `Path`,
`SHA256`, `Bytes` for **every file** under `apps/trading-core/target/classes`.
Its own hash is `applicationManifestSha256`. Reject stale or extra output rather
than generating a new approval hash to conceal a mismatch. Include the main class
and all application resources. This is a build-output integrity check, not a new
compilation or proof of source-to-binary reproducibility; review its provenance
against the accepted build and source baseline before approval.

No bootable JAR is required. The application classpath consists only of the
verified classes directory and all selected compile/runtime JARs. Any missing
artifact stops preparation; no repair or download follows.

### Dry run and synthetic tests

Use a fresh owner PowerShell process with no inherited application/JVM override
variables. The validator rejects names beginning `SPRING_`, `SERVER_`,
`MANAGEMENT_`, `LOGGING_`, `OPERATOR_`, `KITE_`, `TRADING_`, `RISK_`, `DB_`,
`REDIS_`, `UNIVERSE_`, plus `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS`, `_JAVA_OPTIONS`
and `CLASSPATH`. It does not dump their values or clear the owner's environment.

```powershell
.\scripts\Start-NativeDevelopment.ps1 -ConfigurationPath 'C:\owner-approved\native.json' -DryRun
```

The external path above is illustrative; use the approved location. Success emits
only `NATIVE_DEVELOPMENT_DRY_RUN_VALIDATED` and fixed safety indicators. Failure
emits a sanitized rejection and process exit 1; inspect configuration locally,
never share raw parser output or credential material. Script execution policy
must permit the reviewed script; do not change persistent machine policy.

Run the targeted offline synthetic suite with:

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/Test-NativeDevelopment.ps1
```

That execution policy applies only to the test process and its disposable child.
Tests use synthetic files/JARs/approvals and an installed Java 21 executable's
metadata; no Java process is started. They isolate inherited environment changes
in the child, exercise rejection and redaction, and remove only their owned
temporary directory. They do not rerun the accepted 51 integration methods.

### Separate provisioning, startup and failure boundaries

1. Obtain owner approval of exact database name(s), migration/application/registry
   roles, TLS/callback, tenant policy, account scope, retention and recovery.
2. Separately authorize provisioning. Independently verify the isolated cluster
   identity and names' absence before mutation. Apply V1-V14 with public history
   and all four approved locations using the migration identity. Verify runtime
   least privilege. Never reuse or modify protected existing databases or fixtures.
3. Complete dry-run validation. No database is contacted, and Flyway remains off.
4. Request a separately reviewed execution path and one bounded HTTPS startup.
   Phase 14.48A cannot execute it. The future runner must revalidate inputs,
   isolate the child environment, supply the primary password privately, bind the
   registry/client file references, and use controlled Spring configuration
   locations so working-directory configuration cannot override the packet.
   Enforce the fixed safety settings and capture sanitized exit/readiness results.
5. Authorize any real Entra browser smoke separately. Keep Kite REST, broker
   diagnostics, historical acquisition, order execution and live trading disabled.

On validation failure, stop; no automatic correction, download, startup or database
action occurs. Preserve sanitized outcomes and review changed inputs. For a later
startup failure, stop only the owned application process and clear child credential
references; do not reset databases, repair Flyway, revoke unrelated sessions or
delete retained evidence. Cleanup and identity recovery require their own bounded
authorization. Raw Kite candles must never enter database/file/temp caches; this
launcher does not activate historical ingestion or export.

AutoGit INACTIVE. Protected Trading APIs DENY-ONLY. Live orders DISABLED.
Operational readiness NO_GO.
