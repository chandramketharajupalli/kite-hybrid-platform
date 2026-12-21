#Requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$targetRoot = Join-Path $repo 'target'
$prepare = Join-Path $PSScriptRoot 'Prepare-EodOwnershipV27BaselinePacket.ps1'
$packetPrefix = 'eod-ownership-v27-baseline-packet-55446-'
$packetName = $packetPrefix + 'test-' + [Guid]::NewGuid().ToString('N')
$packet = Join-Path $targetRoot $packetName
$migrationDirectory = Join-Path $packet 'migrations'
$privateRoot = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteEodOwnershipV27Baseline-01'
$postgresBin = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'PostgreSQL/18/bin'
$manifestPath = Join-Path $packet 'manifest.json'
$rootMembers = @('manifest.json', 'target.json', 'flyway.conf', 'migration-inputs.csv', 'role-plan.json',
    'verify-baseline.sql', 'pg_hba.conf', 'pg_ident.conf')
$sourceRoot = 'apps/trading-core/src/main/resources/db'
$sources = @(
    'migration/V1__platform_baseline.sql'
    'migration/V2__kite_access_tokens.sql'
    'migration/V3__kite_login_attempts.sql'
    'migration/V4__orders.sql'
    'migration/V5__risk_decisions.sql'
    'migration/V6__reconciliation_audit.sql'
    'migration/V7__order_broker_correlation.sql'
    'migration/V8__strategy_evaluations.sql'
    'migration/V9__execution_authorization_audit.sql'
    'migration/V10__unique_broker_order_identity.sql'
    'eod-ownership/V27__approved_eod_ownership.sql'
)
$names = @($sources | ForEach-Object { Split-Path -Leaf $_ })
$versions = @(1..10) + 27
$checksums = @(1126476710, 2086892986, -364876331, 150280887, 2140640158, -1994852529,
    -1075609537, -1667990278, 1781249265, -36485582, 1692923985)
$nativeNames = @('initdb.exe', 'postgres.exe', 'pg_ctl.exe', 'pg_controldata.exe', 'psql.exe')
$database = 'eod_ownership_v27_baseline'
$administrator = 'eod_ownership_v27_bootstrap'
$owner = 'eod_ownership_v27_owner'
$producer = 'eod_ownership_v27_producer'
$reader = 'eod_ownership_v27_reader'
$attributes = 'NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS'
$extraMigration = 'V28__unexpected.sql'
$passedCases = [Collections.Generic.List[string]]::new()

function Assert-Test([bool] $Passed, [string] $Code) {
    if (!$Passed) { throw "EOD_OWNERSHIP_V27_BASELINE_TEST_$Code" }
}

function Assert-Rejected([scriptblock] $Operation, [string] $Code) {
    try { [void](& $Operation) }
    catch {
        if ($_.Exception.Message -cnotlike 'EOD_OWNERSHIP_V27_BASELINE_*') { throw }
        return
    }
    throw "EOD_OWNERSHIP_V27_BASELINE_TEST_EXPECTED_REJECTION_$Code"
}

function Assert-Regular([string] $Path, [bool] $Directory = $false) {
    $item = Get-Item -LiteralPath $Path -Force
    Assert-Test ($item.PSIsContainer -eq $Directory -and
        !($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) 'PATH_KIND'
}

function Remove-TestFile([string] $Path) {
    if (Test-Path -LiteralPath $Path) {
        Assert-Regular $Path
        [IO.File]::Delete($Path)
    }
}

function Read-Record([string] $Path) {
    Assert-Regular $Path
    Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json -AsHashtable
}

function Assert-Names([string[]] $Actual, [string[]] $Expected, [string] $Code) {
    Assert-Test ($Actual.Count -eq $Expected.Count -and
        @(Compare-Object -CaseSensitive $Expected $Actual).Count -eq 0) $Code
}

Assert-Regular $targetRoot $true
Assert-Test (!(Test-Path -LiteralPath $packet) -and !(Test-Path -LiteralPath $privateRoot)) 'FRESH_PATHS'
$beforeInspect = @(Get-ChildItem -LiteralPath $targetRoot -Name -Force -Filter "$packetPrefix*" | Sort-Object)
$inspect = & $prepare -Mode Inspect | ConvertFrom-Json -AsHashtable
$afterInspect = @(Get-ChildItem -LiteralPath $targetRoot -Name -Force -Filter "$packetPrefix*" | Sort-Object)
Assert-Test (($beforeInspect -join '|') -ceq ($afterInspect -join '|') -and
    !(Test-Path -LiteralPath $privateRoot)) 'INSPECT_WROTE_FILES'
$passedCases.Add('inspect-read-only')

try {
    $prepared = & $prepare -Mode Prepare -PacketDirectory $packet | ConvertFrom-Json -AsHashtable
    Assert-Regular $packet $true
    Assert-Regular $migrationDirectory $true
    $manifest = Read-Record $manifestPath
    Assert-Test ($manifest.format -ceq 'EodOwnershipV27BaselineManifest/v1') 'MANIFEST_FORMAT'
    $digest = (Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash
    $verify = { & $prepare -Mode Verify -PacketDirectory $packet -ExpectedManifestSha256 $digest }
    $verified = & $verify | ConvertFrom-Json -AsHashtable
    Assert-Test ($inspect.mode -ceq 'Inspect' -and $prepared.mode -ceq 'Prepare' -and $verified.mode -ceq 'Verify') 'MODES'
    foreach ($result in @($inspect, $prepared, $verified)) {
        Assert-Test ($result.outcome -ceq 'OFFLINE_V27_BASELINE_INPUTS_VERIFIED' -and
            $result.manifestSha256 -ceq $digest -and $result.host -ceq '127.0.0.1' -and $result.port -eq 55446 -and
            $result.database -ceq $database -and $result.owner -ceq $owner -and $result.producer -ceq $producer -and
            $result.reader -ceq $reader -and ($result.migrations -join ',') -ceq ($versions -join ',') -and
            $result.rolePlanVerified -eq $true -and $result.clusterInitialized -eq $false -and
            $result.effectiveDatabaseRolesVerified -eq $false -and $result.initAuthorized -eq $false -and
            $result.startupAuthorized -eq $false -and $result.roleActivationAuthorized -eq $false) 'OFFLINE_RESULT_SCOPE'
    }
    $passedCases.Add('prepare-and-verify')

    Assert-Names @(Get-ChildItem -LiteralPath $packet -Force -Name) ($rootMembers + 'migrations') 'PACKET_ROOT'
    Assert-Names @(Get-ChildItem -LiteralPath $migrationDirectory -Force -Name) $names 'MIGRATION_MEMBERS'
    $members = @($rootMembers | Where-Object { $_ -cne 'manifest.json' }) + @($names | ForEach-Object { "migrations/$_" })
    Assert-Names @($manifest.files.Keys) $members 'MANIFEST_MEMBERS'
    Assert-Test ($manifest.preparationScriptSHA256 -ceq (Get-FileHash -LiteralPath $prepare).Hash) 'PREPARER_PIN'
    foreach ($member in $members) {
        Assert-Test ((Get-FileHash -LiteralPath (Join-Path $packet $member)).Hash -ceq $manifest.files[$member]) 'SEALED_MEMBER'
    }
    Assert-Names @($manifest.nativeExecutables.Keys) $nativeNames 'NATIVE_PINS'
    foreach ($name in $nativeNames) {
        Assert-Test ((Get-FileHash -LiteralPath (Join-Path $postgresBin $name)).Hash -ceq $manifest.nativeExecutables[$name]) 'NATIVE_PIN'
    }
    $passedCases.Add('exact-seal-and-installed-tool-pins')

    $inventory = @(Import-Csv -LiteralPath (Join-Path $packet 'migration-inputs.csv'))
    Assert-Test ($inventory.Count -eq $versions.Count -and ($inventory.version -join ',') -ceq ($versions -join ',')) 'MIGRATION_INVENTORY'
    $catalog = (Get-Content -LiteralPath (Join-Path $packet 'verify-baseline.sql') -Raw) -creplace '(?m)^--[^\r\n]*\r?\n', ''
    $history = @([regex]::Matches($catalog, "\((\d+), '(\d+)', '(V[^']+)', (-?\d+)\)"))
    $catalogGrammar = $catalog -creplace "'(?:''|[^'])*'", "''"
    Assert-Test ($catalog.TrimStart().StartsWith('WITH expected_history(') -and $catalog.TrimEnd().EndsWith('AS baseline_verified;') -and
        ([regex]::Matches($catalogGrammar, ';')).Count -eq 1 -and $history.Count -eq $versions.Count -and
        $catalogGrammar -notmatch '\b(ALTER|CREATE|DROP|GRANT|REVOKE|SET|INSERT|UPDATE|DELETE|MERGE|COPY|CALL|TRUNCATE|DO)\b') 'CATALOG_READ_ONLY'
    for ($index = 0; $index -lt $versions.Count; $index++) {
        $source = Join-Path (Join-Path $repo $sourceRoot) $sources[$index]
        $member = "migrations/$($names[$index])"
        $record = $history[$index].Groups
        Assert-Test ($inventory[$index].path -ceq $member -and [int]$inventory[$index].flywayChecksum -eq $checksums[$index] -and
            (Get-FileHash -LiteralPath $source).Hash -ceq $inventory[$index].sha256 -and
            $manifest.files[$member] -ceq $inventory[$index].sha256 -and
            [int]$record[1].Value -eq $index + 1 -and [int]$record[2].Value -eq $versions[$index] -and
            $record[3].Value -ceq $names[$index] -and [int]$record[4].Value -eq $checksums[$index]) 'MIGRATION_SOURCE_AND_CATALOG_PINS'
    }
    $passedCases.Add('exact-migrations-and-catalog-checksums')

    $target = Read-Record (Join-Path $packet 'target.json')
    Assert-Test ($target.format -ceq 'EodOwnershipV27BaselineTarget/v1' -and $target.host -ceq '127.0.0.1' -and
        $target.port -eq 55446 -and $target.database -ceq $database -and $target.administrator -ceq $administrator -and
        $target.owner -ceq $owner -and $target.producer -ceq $producer -and $target.reader -ceq $reader -and
        $target.dataDirectory -ceq (Join-Path $privateRoot 'data').Replace('\', '/') -and $target.serverMajor -eq 18 -and
        $target.dataChecksumsRequired -eq $true -and $target.defaultTransactionReadOnly -eq $true -and
        $target.clusterInitialized -eq $false -and $null -eq $target.systemIdentifier -and
        $target.initAuthorized -eq $false -and $target.startupAuthorized -eq $false -and
        $target.roleActivationAuthorized -eq $false) 'TARGET_SCOPE'
    $hba = @(Get-Content -LiteralPath (Join-Path $packet 'pg_hba.conf'))
    $expectedHba = @(
        "host postgres $administrator 127.0.0.1/32 scram-sha-256"
        "host $database $administrator 127.0.0.1/32 scram-sha-256"
        'host all all 0.0.0.0/0 reject'
        'host all all ::/0 reject'
    )
    Assert-Test (($hba -join "`n") -ceq ($expectedHba -join "`n") -and
        (Get-Item -LiteralPath (Join-Path $packet 'pg_ident.conf')).Length -eq 0) 'BOOTSTRAP_ONLY_HBA'
    $flyway = @(Get-Content -LiteralPath (Join-Path $packet 'flyway.conf'))
    foreach ($setting in @('flyway.locations=filesystem:migrations', 'flyway.target=27', 'flyway.schemas=public',
            'flyway.baselineOnMigrate=false', 'flyway.outOfOrder=false', 'flyway.validateOnMigrate=true',
            'flyway.group=true', 'flyway.cleanDisabled=true', 'flyway.lockRetryCount=0')) {
        Assert-Test (@($flyway | Where-Object { $_ -ceq $setting }).Count -eq 1) 'FLYWAY_SETTINGS'
    }
    $passedCases.Add('isolated-target-bootstrap-only-hba-and-flyway')

    $rolePlan = Read-Record (Join-Path $packet 'role-plan.json')
    Assert-Test ($rolePlan.owner -ceq $owner -and $rolePlan.producer -ceq $producer -and $rolePlan.reader -ceq $reader -and
        $rolePlan.initAuthorized -eq $false -and $rolePlan.startupAuthorized -eq $false -and
        $rolePlan.roleActivationAuthorized -eq $false) 'ROLE_PLAN_SCOPE'
    $steps = @($rolePlan.steps)
    Assert-Test (($steps.database -join ',') -ceq "postgres,postgres,postgres,$database,$database,$database" -and
        ($steps.transaction -join ',') -ceq 'single,autocommit,single,single,session,single' -and
        @($steps | Where-Object sessionUser -CNE $administrator).Count -eq 0) 'ROLE_PLAN_SESSIONS'
    $expectedStatements = @(
        "CREATE ROLE $owner $attributes"
        "CREATE ROLE $producer $attributes"
        "CREATE ROLE $reader $attributes"
        "CREATE DATABASE $database WITH OWNER $owner TEMPLATE template0 ENCODING 'UTF8' ALLOW_CONNECTIONS false"
        "REVOKE ALL PRIVILEGES ON DATABASE $database FROM PUBLIC"
        "SET LOCAL ROLE $owner"
        "GRANT CONNECT ON DATABASE $database TO $producer"
        "GRANT CONNECT ON DATABASE $database TO $reader"
        'RESET ROLE'
        "ALTER DATABASE $database SET default_transaction_read_only TO on"
        "ALTER DATABASE $database WITH ALLOW_CONNECTIONS true"
        "ALTER SCHEMA public OWNER TO $owner"
        'REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC'
        "SET ROLE $owner"
        'REVOKE ALL PRIVILEGES ON SCHEMA trading FROM PUBLIC'
        'REVOKE ALL PRIVILEGES ON FUNCTION trading.eod_approved_ownership_append_only() FROM PUBLIC'
    )
    $statements = @($steps | ForEach-Object { $_.statements })
    Assert-Test (($statements -join "`n") -ceq ($expectedStatements -join "`n")) 'DORMANT_ROLES_CONNECT_ONLY'
    $passedCases.Add('exact-owner-and-dormant-connect-only-roles')

    Assert-Rejected { & $prepare -Mode Verify -PacketDirectory $packet -ExpectedManifestSha256 ('0' * 64) } 'BAD_SEAL'
    $passedCases.Add('reject-bad-seal')
    Assert-Rejected { & $prepare -Mode Prepare -PacketDirectory $packet } 'EXISTING_PACKET'
    $passedCases.Add('reject-existing-packet')

    foreach ($member in @('manifest.json', 'pg_hba.conf', 'pg_ident.conf', 'role-plan.json')) {
        $path = Join-Path $packet $member
        Assert-Regular $path
        $bytes = [IO.File]::ReadAllBytes($path)
        try {
            [IO.File]::AppendAllText($path, 'test modification')
            Assert-Rejected $verify 'TAMPERED_MEMBER'
        } finally {
            [IO.File]::WriteAllBytes($path, $bytes)
        }
    }
    $passedCases.Add('reject-tampered-seal-hba-identity-and-role-plan')

    $missing = Join-Path $migrationDirectory $names[-1]
    Assert-Regular $missing
    $bytes = [IO.File]::ReadAllBytes($missing)
    try {
        [IO.File]::Delete($missing)
        Assert-Rejected $verify 'MISSING_MIGRATION'
    } finally {
        [IO.File]::WriteAllBytes($missing, $bytes)
    }
    $passedCases.Add('reject-missing-v27-migration')

    $extra = Join-Path $migrationDirectory $extraMigration
    try {
        [IO.File]::WriteAllText($extra, '-- unexpected test migration')
        Assert-Rejected $verify 'EXTRA_MIGRATION'
    } finally {
        Remove-TestFile $extra
    }
    $passedCases.Add('reject-extra-migration')

    $restored = & $verify | ConvertFrom-Json -AsHashtable
    Assert-Test ($restored.manifestSha256 -ceq $digest -and !(Test-Path -LiteralPath $privateRoot)) 'RESTORED_TARGET_ABSENT'
    $passedCases.Add('restore-test-copy-and-target-stays-absent')
} finally {
    if (Test-Path -LiteralPath $packet) {
        Assert-Test ([IO.Path]::GetDirectoryName($packet) -ieq $targetRoot -and
            [IO.Path]::GetFileName($packet) -ceq $packetName -and (Resolve-Path -LiteralPath $packet).Path -ieq $packet) 'CLEANUP_PATH'
        Assert-Regular $targetRoot $true
        Assert-Regular $packet $true
        if (Test-Path -LiteralPath $migrationDirectory) {
            Assert-Regular $migrationDirectory $true
            foreach ($name in $names + $extraMigration) { Remove-TestFile (Join-Path $migrationDirectory $name) }
            [IO.Directory]::Delete($migrationDirectory)
        }
        foreach ($member in $rootMembers) { Remove-TestFile (Join-Path $packet $member) }
        [IO.Directory]::Delete($packet)
    }
}

[pscustomobject]@{
    outcome = 'EOD_OWNERSHIP_V27_BASELINE_PACKET_TESTS_PASSED'
    passed = $passedCases.Count
    cases = $passedCases.ToArray()
    initAttempts = 0
    startupAttempts = 0
} | ConvertTo-Json -Compress
