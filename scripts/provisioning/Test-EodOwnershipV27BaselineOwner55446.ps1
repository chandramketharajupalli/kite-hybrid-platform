#Requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$suffix = [Guid]::NewGuid().ToString('N')
$name = 'eod-ownership-v27-baseline-owner-55446-test-' + $suffix
$packet = Join-Path $target $name
$manifest = Join-Path $packet 'manifest.json'
$launch = Join-Path $packet 'Launch.ps1'
$native = Join-Path $packet 'Invoke-EodOwnershipV27BaselineNative55446.ps1'
$javaSource = Join-Path $packet 'EodOwnershipV27BaselineOwner55446.java'
$claim = Join-Path $packet 'execution.claim.json'
$execution = Join-Path $packet 'execution'
$private = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteEodOwnershipV27Baseline-01'
$prepare = Join-Path $PSScriptRoot 'Prepare-EodOwnershipV27BaselineOwner55446.ps1'
$java = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1/bin/java.exe'
$shell = (Get-Process -Id $PID -ErrorAction Stop).Path
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$baselineName = 'eod-ownership-v27-baseline-packet-55446-v1'
$baseline = Join-Path $target $baselineName
$scratchName = 'v27-owner-offline-inputs-test-' + $suffix
$scratch = Join-Path $target $scratchName
$baselineCopy = Join-Path $scratch $baselineName
$migrationCopy = Join-Path $baselineCopy 'migrations'
$baselineSeal = '36C4379B7B61DE8F0B1526A262A44F41DA71A823C4F49FE80210F8DDF2AB3FC3'
$baselineMembers = @('manifest.json', 'target.json', 'flyway.conf', 'migration-inputs.csv', 'role-plan.json',
    'verify-baseline.sql', 'pg_hba.conf', 'pg_ident.conf') + @(
    'migrations/V1__platform_baseline.sql'
    'migrations/V2__kite_access_tokens.sql'
    'migrations/V3__kite_login_attempts.sql'
    'migrations/V4__orders.sql'
    'migrations/V5__risk_decisions.sql'
    'migrations/V6__reconciliation_audit.sql'
    'migrations/V7__order_broker_correlation.sql'
    'migrations/V8__strategy_evaluations.sql'
    'migrations/V9__execution_authorization_audit.sql'
    'migrations/V10__unique_broker_order_identity.sql'
    'migrations/V27__approved_eod_ownership.sql'
)
$cases = [Collections.Generic.List[string]]::new()

function Assert-Test([bool] $Condition, [string] $Code) {
    if (!$Condition) { throw "V27_OWNER_TEST_$Code" }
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

function Assert-TestDirectory([string] $Path, [string] $ExpectedName) {
    Assert-Test ([IO.Path]::GetDirectoryName($Path) -ieq $target -and
        [IO.Path]::GetFileName($Path) -ceq $ExpectedName -and
        (Resolve-Path -LiteralPath $Path).Path -ieq $Path) 'TEST_DIRECTORY_SCOPE'
    Assert-Regular $target $true
    Assert-Regular $Path $true
}

function Invoke-Verify([string] $Digest) {
    $output = @(& $shell -NoLogo -NoProfile -NonInteractive -File $launch -Mode Verify -ManifestSHA256 $Digest)
    return @{ Exit = $LASTEXITCODE; Output = $output }
}

function Invoke-JavaVerifyCopy {
    $output = @(& $java '-cp' (Join-Path $packet 'lib/*') $javaSource 'Verify' $baselineCopy)
    return @{ Exit = $LASTEXITCODE; Output = $output }
}

function Assert-Rejected([string] $Digest, [string] $Stage, [string] $Code) {
    $failure = Invoke-Verify $Digest
    Assert-Test ($failure.Exit -eq 2 -and $failure.Output.Count -eq 1 -and
        $failure.Output[0] -ceq "EOD_OWNERSHIP_V27_BASELINE_55446_LAUNCHER_ERROR Stage=$Stage Code=$Code") $Code
}

function Assert-NoActivity {
    Assert-Test (!(Test-Path -LiteralPath $private) -and !(Test-Path -LiteralPath $claim) -and
        !(Test-Path -LiteralPath $execution)) 'OFFLINE_BOUNDARY'
}

function Get-BoundDigest {
    (Get-FileHash -LiteralPath $manifest -Algorithm SHA256).Hash
}

Assert-Test (!(Test-Path -LiteralPath $packet) -and !(Test-Path -LiteralPath $scratch)) 'FRESH_TEST_PATHS'
Assert-NoActivity
Assert-Regular $target $true
Assert-Regular $baseline $true
Assert-Regular (Join-Path $baseline 'migrations') $true
Assert-Test ((Get-FileHash -LiteralPath (Join-Path $baseline 'manifest.json')).Hash -ceq $baselineSeal) 'BASELINE_SEAL'
try {
    $prepared = & $prepare -Mode Prepare -PacketDirectory $packet | ConvertFrom-Json -AsHashtable
    $digest = Get-BoundDigest
    $bound = Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json -AsHashtable
    Assert-Test ($prepared.Outcome -ceq 'V27_OWNER_BINDING_PREPARED_OFFLINE' -and
        $prepared.ManifestSHA256 -ceq $digest -and $prepared.BaselineManifestSHA256 -ceq $baselineSeal -and
        $bound.Format -ceq 'EodOwnershipV27BaselineOwnerBinding/v1' -and
        $bound.BaselinePacketName -ceq $baselineName -and $bound.BaselineManifestSHA256 -ceq $baselineSeal) 'PREPARER_RESULT'
    $cases.Add('fresh-owner-seal')

    $verified = Invoke-Verify $digest
    Assert-Test ($verified.Exit -eq 0 -and $verified.Output.Count -eq 1) 'VERIFY_EXIT'
    $result = $verified.Output[0] | ConvertFrom-Json -AsHashtable
    Assert-Test ($result.Outcome -ceq 'OFFLINE_V27_OWNER_INVOCATION_VERIFIED' -and
        $result.ManifestSHA256 -ceq $digest -and $result.BaselineManifestSHA256 -ceq $baselineSeal -and
        $result.Port -eq 55446 -and $result.Database -ceq 'eod_ownership_v27_baseline' -and
        $result.Owner -ceq 'eod_ownership_v27_owner' -and
        $result.Producer -ceq 'eod_ownership_v27_producer' -and $result.Reader -ceq 'eod_ownership_v27_reader' -and
        $result.MigrationCount -eq 11 -and $result.HbaVerified -eq $true -and $result.IdentVerified -eq $true -and
        $result.FreshTargetVerified -eq $true -and $result.RolePlanVerified -eq $true -and
        $result.ProtectedBoundaryVerified -eq $true -and $result.InitializationAttempts -eq 0 -and
        $result.StartupAttempts -eq 0 -and $result.ExecutionClaimed -eq $false -and
        $result.EffectiveDatabaseRolesVerified -eq $false -and $result.InitAuthorized -eq $false -and
        $result.StartupAuthorized -eq $false -and $result.RoleActivationAuthorized -eq $false -and
        $result.GrantCommissioningAuthorized -eq $false) 'VERIFY_SCOPE'
    Assert-NoActivity
    $cases.Add('offline-scope-and-freshness')

    $targetPlan = Get-Content -LiteralPath (Join-Path $baseline 'target.json') -Raw | ConvertFrom-Json -AsHashtable
    $roles = Get-Content -LiteralPath (Join-Path $baseline 'role-plan.json') -Raw | ConvertFrom-Json -AsHashtable
    $migrations = @(Import-Csv -LiteralPath (Join-Path $baseline 'migration-inputs.csv'))
    $versions = (1..10) + @(27)
    Assert-Test (($migrations.version -join ',') -ceq ($versions -join ',') -and
        ($targetPlan.migrationVersions -join ',') -ceq ($versions -join ',') -and
        $roles.owner -ceq $result.Owner -and $roles.producer -ceq $result.Producer -and $roles.reader -ceq $result.Reader -and
        $targetPlan.runtimeInitiallyNoLogin -eq $true -and $targetPlan.runtimeInitialDatabasePrivilege -ceq 'CONNECT' -and
        @($targetPlan.runtimeInitialSchemaOrObjectPrivileges).Count -eq 0) 'BASELINE_SCOPE'
    $statements = @($roles.steps | ForEach-Object { $_.statements })
    $roleAttributes = 'NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS'
    $expectedRoles = @($result.Owner, $result.Producer, $result.Reader | ForEach-Object { "CREATE ROLE $_ $roleAttributes" })
    $grants = @($statements | Where-Object { $_ -cmatch '^GRANT ' })
    $expectedGrants = @(
        'GRANT CONNECT ON DATABASE eod_ownership_v27_baseline TO eod_ownership_v27_producer'
        'GRANT CONNECT ON DATABASE eod_ownership_v27_baseline TO eod_ownership_v27_reader'
    )
    $accessStep = $roles.steps[2].statements
    Assert-Test (($statements[0..2] -join '|') -ceq ($expectedRoles -join '|') -and
        ($grants -join '|') -ceq ($expectedGrants -join '|') -and
        $accessStep[1] -ceq "SET LOCAL ROLE $($result.Owner)" -and
        ($accessStep[2..3] -join '|') -ceq ($expectedGrants -join '|') -and
        $accessStep[4] -ceq 'RESET ROLE') 'OWNER_CONNECT_ONLY'
    $cases.Add('exact-history-owner-and-dormant-connect-only-plan')

    Assert-Rejected ('0' * 64) 'OWNER_SEAL' 'MANIFEST_HASH_MISMATCH'
    $cases.Add('reject-wrong-manifest')

    Assert-Regular $native
    $original = [IO.File]::ReadAllBytes($native)
    try {
        [IO.File]::AppendAllText($native, [Environment]::NewLine + '# Changed test member', $utf8)
        Assert-Rejected $digest 'OWNER_SEAL' 'HASH_MISMATCH'
    } finally { [IO.File]::WriteAllBytes($native, $original) }
    $cases.Add('reject-changed-native-member')

    try {
        [IO.File]::WriteAllText($claim, '{}', $utf8)
        Assert-Rejected $digest 'CLAIM' 'OWNER_PACKET_ALREADY_USED'
        Assert-Test ([IO.File]::ReadAllText($claim) -ceq '{}' -and
            !(Test-Path -LiteralPath $execution)) 'CLAIM_PRESERVED'
    } finally { Remove-TestFile $claim }
    $cases.Add('reject-existing-claim')

    [void][IO.Directory]::CreateDirectory($migrationCopy)
    Assert-TestDirectory $scratch $scratchName
    Assert-Regular $baselineCopy $true
    Assert-Regular $migrationCopy $true
    foreach ($member in $baselineMembers) {
        $source = Join-Path $baseline $member
        Assert-Regular $source
        [IO.File]::WriteAllBytes((Join-Path $baselineCopy $member), [IO.File]::ReadAllBytes($source))
    }
    $javaResult = Invoke-JavaVerifyCopy
    Assert-Test ($javaResult.Exit -eq 0 -and $javaResult.Output.Count -eq 1 -and
        $javaResult.Output[0] -ceq 'EOD_OWNERSHIP_V27_BASELINE_55446_JAVA_OFFLINE_VERIFIED') 'BASELINE_COPY_VERIFY'
    foreach ($member in @('pg_hba.conf', 'pg_ident.conf', 'role-plan.json')) {
        $copy = Join-Path $baselineCopy $member
        Assert-Regular $copy
        $original = [IO.File]::ReadAllBytes($copy)
        try {
            [IO.File]::AppendAllText($copy, [Environment]::NewLine + 'changed test input', $utf8)
            $rejection = Invoke-JavaVerifyCopy
            Assert-Test ($rejection.Exit -eq 2 -and $rejection.Output.Count -eq 1 -and
                $rejection.Output[0] -ceq 'EOD_OWNERSHIP_V27_BASELINE_55446_JAVA_STOPPED Stage=SEALED_INPUTS') 'BASELINE_TAMPER'
        } finally { [IO.File]::WriteAllBytes($copy, $original) }
    }
    $cases.Add('reject-changed-hba-identity-and-role-plan')

    $restored = Invoke-Verify $digest
    Assert-Test ($restored.Exit -eq 0 -and $restored.Output.Count -eq 1 -and
        (Get-BoundDigest) -ceq $digest -and
        (Get-FileHash -LiteralPath (Join-Path $baseline 'manifest.json')).Hash -ceq $baselineSeal) 'RESTORED_SEALS'
    Assert-NoActivity
    $cases.Add('restore-copy-and-confirm-no-execution')
} finally {
    if (Test-Path -LiteralPath $scratch) {
        Assert-TestDirectory $scratch $scratchName
        if (Test-Path -LiteralPath $baselineCopy) {
            Assert-Regular $baselineCopy $true
            if (Test-Path -LiteralPath $migrationCopy) { Assert-Regular $migrationCopy $true }
            foreach ($member in $baselineMembers) { Remove-TestFile (Join-Path $baselineCopy $member) }
            if (Test-Path -LiteralPath $migrationCopy) { [IO.Directory]::Delete($migrationCopy) }
            [IO.Directory]::Delete($baselineCopy)
        }
        [IO.Directory]::Delete($scratch)
    }
    if (Test-Path -LiteralPath $packet) {
        Assert-TestDirectory $packet $name
        $lib = Join-Path $packet 'lib'
        if (Test-Path -LiteralPath $lib) {
            Assert-Regular $lib $true
            foreach ($file in Get-ChildItem -LiteralPath $lib -Force -File -Filter '*.jar') {
                Remove-TestFile $file.FullName
            }
            [IO.Directory]::Delete($lib)
        }
        foreach ($file in @($manifest, $launch, $native, $javaSource)) { Remove-TestFile $file }
        [IO.Directory]::Delete($packet)
    }
}

[pscustomobject]@{
    Outcome = 'EOD_OWNERSHIP_V27_OWNER_BINDING_TESTS_PASSED'
    Passed = $cases.Count
    Cases = $cases.ToArray()
    InitAttempts = 0
    StartupAttempts = 0
} | ConvertTo-Json -Compress
