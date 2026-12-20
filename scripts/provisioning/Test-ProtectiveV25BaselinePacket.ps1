#Requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$prepare = Join-Path $PSScriptRoot 'Prepare-ProtectiveV25BaselinePacket.ps1'
$testName = 'protective-v25-baseline-packet-55445-test-' + [Guid]::NewGuid().ToString('N')
$testPath = Join-Path $target $testName
$migrationDirectory = Join-Path $testPath 'migrations'
$privateRoot = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteProtectiveV25Baseline-01'
$postgresBin = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'PostgreSQL/18/bin'
$manifestPath = Join-Path $testPath 'manifest.json'
$rootFiles = @('manifest.json', 'target.json', 'flyway.conf', 'migration-inputs.csv', 'role-plan.json',
    'verify-baseline.sql', 'pg_hba.baseline.conf')
$sources = @(
    'db/migration/V1__platform_baseline.sql'
    'db/migration/V2__kite_access_tokens.sql'
    'db/migration/V3__kite_login_attempts.sql'
    'db/migration/V4__orders.sql'
    'db/migration/V5__risk_decisions.sql'
    'db/migration/V6__reconciliation_audit.sql'
    'db/migration/V7__order_broker_correlation.sql'
    'db/migration/V8__strategy_evaluations.sql'
    'db/migration/V9__execution_authorization_audit.sql'
    'db/migration/V10__unique_broker_order_identity.sql'
    'db/protective-exit/V25__protective_exit_claims.sql'
)
$names = @($sources | ForEach-Object { Split-Path -Leaf $_ })
$checksums = @(1126476710, 2086892986, -364876331, 150280887, 2140640158, -1994852529,
    -1075609537, -1667990278, 1781249265, -36485582, -1089929346)
$versions = @(1..10) + 25
$database = 'protective_v25_baseline'
$administrator = 'protective_v25_bootstrap'
$owner = 'protective_v25_owner'
$runtime = 'protective_v25_runtime'
$attributes = 'NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS'
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$unexpected = Join-Path $migrationDirectory 'V26__unexpected.sql'
$passedCases = [Collections.Generic.List[string]]::new()

function Assert-Test([bool] $Passed, [string] $Code) {
    if (!$Passed) { throw "PROTECTIVE_V25_BASELINE_TEST_$Code" }
}

function Assert-Throws([scriptblock] $Operation, [string] $Expected) {
    try { [void](& $Operation) }
    catch {
        if ($_.Exception.Message -cne $Expected) { throw }
        return
    }
    throw "PROTECTIVE_V25_BASELINE_TEST_EXPECTED_REJECTION_$Expected"
}

function Assert-Regular([string] $Path, [bool] $Directory = $false) {
    $item = Get-Item -LiteralPath $Path -Force
    Assert-Test ($item.PSIsContainer -eq $Directory -and !($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) 'PATH_KIND'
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

Assert-Regular $target $true
Assert-Test (!(Test-Path -LiteralPath $testPath) -and !(Test-Path -LiteralPath $privateRoot)) 'FRESH_PATHS'
$beforeInspect = @(Get-ChildItem -LiteralPath $target -Force -Name -Filter 'protective-v25-baseline-packet-55445-*' | Sort-Object)
$inspect = & $prepare -Mode Inspect | ConvertFrom-Json -AsHashtable
$afterInspect = @(Get-ChildItem -LiteralPath $target -Force -Name -Filter 'protective-v25-baseline-packet-55445-*' | Sort-Object)
Assert-Test (($beforeInspect -join '|') -ceq ($afterInspect -join '|') -and
    !(Test-Path -LiteralPath $privateRoot)) 'INSPECT_WROTE_FILES'
$passedCases.Add('inspect-read-only')

try {
    $prepared = & $prepare -Mode Prepare -PacketDirectory $testPath | ConvertFrom-Json -AsHashtable
    Assert-Regular $testPath $true
    Assert-Regular $migrationDirectory $true
    $manifest = Read-Record $manifestPath
    Assert-Test ($manifest.format -ceq 'ProtectiveV25BaselineManifest/v1') 'MANIFEST_FORMAT'
    $digest = (Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash
    $verified = & $prepare -Mode Verify -PacketDirectory $testPath -ExpectedManifestSha256 $digest |
        ConvertFrom-Json -AsHashtable
    Assert-Test ($inspect.mode -ceq 'Inspect' -and $prepared.mode -ceq 'Prepare' -and $verified.mode -ceq 'Verify') 'MODES'
    foreach ($result in @($inspect, $prepared, $verified)) {
        Assert-Test ($result.outcome -ceq 'OFFLINE_V25_BASELINE_INPUTS_VERIFIED' -and
            $result.manifestSha256 -ceq $digest -and $result.host -ceq '127.0.0.1' -and
            $result.port -eq 55445 -and $result.database -ceq $database -and $result.owner -ceq $owner -and
            $result.runtime -ceq $runtime -and ($result.migrations -join ',') -ceq ($versions -join ',') -and
            $result.rolePlanVerified -eq $true -and $result.clusterInitialized -eq $false -and
            $result.effectiveDatabaseRolesVerified -eq $false -and $result.initAuthorized -eq $false -and
            $result.startupAuthorized -eq $false -and $result.roleActivationAuthorized -eq $false) 'OFFLINE_RESULT_SCOPE'
    }
    $passedCases.Add('prepare-and-verify')

    Assert-Names @(Get-ChildItem -LiteralPath $testPath -Force -Name) ($rootFiles + 'migrations') 'PACKET_ROOT'
    Assert-Names @(Get-ChildItem -LiteralPath $migrationDirectory -Force -Name) $names 'MIGRATION_FILES'
    $members = @($rootFiles | Where-Object { $_ -cne 'manifest.json' }) + @($names | ForEach-Object { "migrations/$_" })
    Assert-Names @($manifest.files.Keys) $members 'MANIFEST_MEMBERS'
    Assert-Test ($manifest.preparationScriptSHA256 -ceq (Get-FileHash -LiteralPath $prepare -Algorithm SHA256).Hash) 'PREPARER_PIN'
    foreach ($member in $members) {
        $path = Join-Path $testPath $member
        Assert-Regular $path
        Assert-Test ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ceq $manifest.files[$member]) 'SEALED_MEMBER'
    }
    $nativeNames = @('initdb.exe', 'postgres.exe', 'pg_ctl.exe', 'pg_controldata.exe', 'psql.exe')
    Assert-Names @($manifest.nativeExecutables.Keys) $nativeNames 'NATIVE_PINS'
    foreach ($executable in $nativeNames) {
        $path = Join-Path $postgresBin $executable
        Assert-Regular $path
        Assert-Test ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ceq $manifest.nativeExecutables[$executable]) 'NATIVE_PIN'
    }

    $inventory = @(Import-Csv -LiteralPath (Join-Path $testPath 'migration-inputs.csv'))
    Assert-Test ($inventory.Count -eq $sources.Count -and ($inventory.version -join ',') -ceq ($versions -join ',')) 'MIGRATION_COUNT_AND_ORDER'
    $catalog = [IO.File]::ReadAllText((Join-Path $testPath 'verify-baseline.sql'), $utf8) -creplace '(?m)^--[^\r\n]*\r?\n', ''
    $history = @([regex]::Matches($catalog, "\((\d+), '(\d+)', '(V[^']+)', (-?\d+)\)"))
    Assert-Test ($catalog.TrimStart().StartsWith('WITH expected_history(') -and
        $catalog.TrimEnd().EndsWith('AS baseline_verified;') -and
        ([regex]::Matches($catalog, ';')).Count -eq 1 -and $history.Count -eq $sources.Count -and
        $catalog -cnotmatch '(?im)^\s*(ALTER|CREATE|GRANT|REVOKE|SET|INSERT|UPDATE|DELETE|DO)\b') 'CATALOG_READ_ONLY'
    for ($i = 0; $i -lt $sources.Count; $i++) {
        $source = Join-Path $repo "apps/trading-core/src/main/resources/$($sources[$i])"
        $member = "migrations/$($names[$i])"
        $record = $history[$i].Groups
        Assert-Test ($inventory[$i].path -ceq $member -and [int]$inventory[$i].flywayChecksum -eq $checksums[$i] -and
            (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash -ceq $inventory[$i].sha256 -and
            $manifest.files[$member] -ceq $inventory[$i].sha256 -and
            [int]$record[1].Value -eq $i + 1 -and [int]$record[2].Value -eq $versions[$i] -and
            $record[3].Value -ceq $names[$i] -and [int]$record[4].Value -eq $checksums[$i]) 'MIGRATION_CATALOG_AND_SOURCE_PINS'
    }
    $passedCases.Add('exact-migrations-and-catalog-checksums')

    $scope = Read-Record (Join-Path $testPath 'target.json')
    Assert-Test ($scope.format -ceq 'ProtectiveV25BaselineTarget/v1' -and
        $scope.host -ceq '127.0.0.1' -and $scope.port -eq 55445 -and $scope.database -ceq $database -and
        $scope.administrator -ceq $administrator -and $scope.owner -ceq $owner -and $scope.runtime -ceq $runtime -and
        $scope.runtimeInitiallyNoLogin -eq $true -and $scope.runtimeInitialDatabasePrivilege -ceq 'CONNECT' -and
        @($scope.runtimeInitialSchemaOrObjectPrivileges).Count -eq 0 -and
        $scope.dataDirectory -ceq (Join-Path $privateRoot 'data').Replace('\', '/') -and
        $scope.postgresBinDirectory -ceq $postgresBin.Replace('\', '/') -and $scope.serverMajor -eq 18 -and
        $scope.dataChecksumsRequired -eq $true -and $scope.defaultTransactionReadOnly -eq $true -and
        $scope.flywayTarget -ceq '25' -and ($scope.migrationVersions -join ',') -ceq ($versions -join ',') -and
        $null -eq $scope.systemIdentifier -and $scope.clusterInitialized -eq $false -and
        $scope.effectiveDatabaseRolesVerified -eq $false -and $scope.startupAuthorized -eq $false -and
        $scope.initAuthorized -eq $false -and $scope.roleActivationAuthorized -eq $false -and
        $scope.routineCommissioningAuthorized -eq $false) 'TARGET_SCOPE'
    $flyway = @(Get-Content -LiteralPath (Join-Path $testPath 'flyway.conf'))
    foreach ($setting in @('flyway.locations=filesystem:migrations', 'flyway.target=25', 'flyway.schemas=public',
            'flyway.baselineOnMigrate=false', 'flyway.outOfOrder=false', 'flyway.validateOnMigrate=true',
            'flyway.group=true', 'flyway.cleanDisabled=true', 'flyway.lockRetryCount=0')) {
        Assert-Test (@($flyway | Where-Object { $_ -ceq $setting }).Count -eq 1) 'FLYWAY_SETTINGS'
    }
    $hba = @(Get-Content -LiteralPath (Join-Path $testPath 'pg_hba.baseline.conf'))
    $expectedHba = @(
        "host postgres $administrator 127.0.0.1/32 scram-sha-256"
        "host $database $administrator 127.0.0.1/32 scram-sha-256"
        'host all all 0.0.0.0/0 reject'
        'host all all ::/0 reject'
    )
    Assert-Test (($hba -join "`n") -ceq ($expectedHba -join "`n")) 'BOOTSTRAP_ONLY_HBA'
    $passedCases.Add('isolated-target-and-hba')

    $rolePlan = Read-Record (Join-Path $testPath 'role-plan.json')
    Assert-Test ($rolePlan.host -ceq '127.0.0.1' -and $rolePlan.port -eq 55445 -and
        $rolePlan.database -ceq $database -and $rolePlan.bootstrapAdministrator -ceq $administrator -and
        $rolePlan.owner -ceq $owner -and $rolePlan.runtime -ceq $runtime -and $rolePlan.initAuthorized -eq $false -and
        $rolePlan.startupAuthorized -eq $false -and $rolePlan.roleActivationAuthorized -eq $false) 'ROLE_PLAN_SCOPE'
    $steps = @($rolePlan.steps)
    Assert-Test (($steps.database -join ',') -ceq "postgres,postgres,postgres,$database,$database,$database" -and
        ($steps.transaction -join ',') -ceq 'single,autocommit,single,single,session,single') 'ROLE_PLAN_CONNECTIONS'
    $expectedStatements = @(
        "CREATE ROLE $owner $attributes"
        "CREATE ROLE $runtime $attributes"
        "CREATE DATABASE $database WITH OWNER $owner TEMPLATE template0 ENCODING 'UTF8' ALLOW_CONNECTIONS false"
        "REVOKE ALL PRIVILEGES ON DATABASE $database FROM PUBLIC"
        "SET LOCAL ROLE $owner"
        "GRANT CONNECT ON DATABASE $database TO $runtime"
        'RESET ROLE'
        "ALTER DATABASE $database SET default_transaction_read_only TO on"
        "ALTER DATABASE $database WITH ALLOW_CONNECTIONS true"
        "ALTER SCHEMA public OWNER TO $owner"
        'REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC'
        "SET ROLE $owner"
        'REVOKE ALL PRIVILEGES ON SCHEMA trading FROM PUBLIC'
        'REVOKE ALL PRIVILEGES ON FUNCTION trading.protective_exit_claim_advance_only() FROM PUBLIC'
        'REVOKE ALL PRIVILEGES ON FUNCTION trading.protective_exit_fill_append_only() FROM PUBLIC'
    )
    $statements = @($steps | ForEach-Object { $_.statements })
    Assert-Test (($statements -join "`n") -ceq ($expectedStatements -join "`n")) 'DORMANT_ROLES_AND_CONNECT_ONLY'
    $passedCases.Add('exact-dormant-owner-and-runtime-plan')

    Assert-Throws { & $prepare -Mode Verify -PacketDirectory $testPath -ExpectedManifestSha256 ('0' * 64) } 'PROTECTIVE_V25_BASELINE_MANIFEST_PIN_MISMATCH'
    $passedCases.Add('reject-bad-seal')
    Assert-Throws { & $prepare -Mode Prepare -PacketDirectory $testPath } 'PROTECTIVE_V25_BASELINE_PREPARE_ARGUMENTS_OR_EXISTS'
    $passedCases.Add('reject-existing-packet')

    $tamper = Join-Path $testPath 'pg_hba.baseline.conf'
    $bytes = [IO.File]::ReadAllBytes($tamper)
    try {
        [IO.File]::AppendAllText($tamper, '# changed test copy', $utf8)
        Assert-Throws { & $prepare -Mode Verify -PacketDirectory $testPath -ExpectedManifestSha256 $digest } 'PROTECTIVE_V25_BASELINE_PACKET_HASH_MISMATCH'
    } finally {
        [IO.File]::WriteAllBytes($tamper, $bytes)
    }
    $passedCases.Add('reject-tampered-member')

    $missing = Join-Path $migrationDirectory $names[-1]
    Assert-Regular $missing
    $bytes = [IO.File]::ReadAllBytes($missing)
    try {
        [IO.File]::Delete($missing)
        Assert-Throws { & $prepare -Mode Verify -PacketDirectory $testPath -ExpectedManifestSha256 $digest } 'PROTECTIVE_V25_BASELINE_EXACT_INVENTORY_MISMATCH'
    } finally {
        [IO.File]::WriteAllBytes($missing, $bytes)
    }
    $passedCases.Add('reject-missing-migration')

    try {
        [IO.File]::WriteAllText($unexpected, '-- Unexpected test member', $utf8)
        Assert-Throws { & $prepare -Mode Verify -PacketDirectory $testPath -ExpectedManifestSha256 $digest } 'PROTECTIVE_V25_BASELINE_EXACT_INVENTORY_MISMATCH'
    } finally {
        Remove-TestFile $unexpected
    }
    $passedCases.Add('reject-extra-migration')
    $restored = & $prepare -Mode Verify -PacketDirectory $testPath -ExpectedManifestSha256 $digest | ConvertFrom-Json
    Assert-Test ($restored.manifestSha256 -ceq $digest -and !(Test-Path -LiteralPath $privateRoot)) 'RESTORED_OFFLINE_PACKET'
    $passedCases.Add('restore-test-copy-and-target-stays-absent')
} finally {
    if (Test-Path -LiteralPath $testPath) {
        Assert-Test ([IO.Path]::GetDirectoryName($testPath) -ieq $target -and
            [IO.Path]::GetFileName($testPath) -ceq $testName -and
            (Resolve-Path -LiteralPath $testPath).Path -ieq $testPath) 'CLEANUP_PATH'
        Assert-Regular $target $true
        Assert-Regular $testPath $true
        if (Test-Path -LiteralPath $migrationDirectory) {
            Assert-Regular $migrationDirectory $true
            foreach ($name in $names + 'V26__unexpected.sql') { Remove-TestFile (Join-Path $migrationDirectory $name) }
            [IO.Directory]::Delete($migrationDirectory)
        }
        foreach ($name in $rootFiles) { Remove-TestFile (Join-Path $testPath $name) }
        [IO.Directory]::Delete($testPath)
    }
}

[pscustomobject]@{
    outcome = 'PROTECTIVE_V25_BASELINE_PACKET_TESTS_PASSED'
    passed = $passedCases.Count
    cases = $passedCases.ToArray()
    initAttempts = 0
    startupAttempts = 0
} | ConvertTo-Json -Compress
