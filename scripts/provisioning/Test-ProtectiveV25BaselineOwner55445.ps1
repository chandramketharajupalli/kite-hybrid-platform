#Requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$name = 'protective-v25-baseline-owner-55445-test-' + [Guid]::NewGuid().ToString('N')
$packet = Join-Path $target $name
$manifest = Join-Path $packet 'manifest.json'
$launch = Join-Path $packet 'Launch.ps1'
$native = Join-Path $packet 'Invoke-ProtectiveV25BaselineNative55445.ps1'
$claim = Join-Path $packet 'execution.claim.json'
$execution = Join-Path $packet 'execution'
$private = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteProtectiveV25Baseline-01'
$prepare = Join-Path $PSScriptRoot 'Prepare-ProtectiveV25BaselineOwner55445.ps1'
$shell = (Get-Process -Id $PID -ErrorAction Stop).Path
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$baselineSeal = '305A071F88720B4634B9D44234751BB561EAEE71D751F54CF3F0136B2B0D6AF2'
$cases = [Collections.Generic.List[string]]::new()

function Invoke-Verify([string]$Digest) {
    $output = @(& $shell -NoLogo -NoProfile -NonInteractive -File $launch -Mode Verify -ManifestSHA256 $Digest)
    return @{ Exit = $LASTEXITCODE; Output = $output }
}

function Assert-Test([bool]$Condition, [string]$Code) {
    if (!$Condition) { throw "V25_OWNER_TEST_$Code" }
}

function Assert-Rejected([string]$Digest, [string]$Stage, [string]$Code) {
    $failure = Invoke-Verify $Digest
    Assert-Test ($failure.Exit -eq 2 -and $failure.Output.Count -eq 1 -and
        $failure.Output[0] -ceq "PROTECTIVE_V25_BASELINE_55445_LAUNCHER_ERROR Stage=$Stage Code=$Code") $Code
}

function Assert-NoActivity {
    Assert-Test (!(Test-Path -LiteralPath $private) -and !(Test-Path -LiteralPath $claim) -and
        !(Test-Path -LiteralPath $execution)) 'OFFLINE_BOUNDARY'
}

function Get-BoundDigest {
    (Get-FileHash -LiteralPath $manifest -Algorithm SHA256).Hash
}

Assert-Test (!(Test-Path -LiteralPath $packet)) 'FRESH_TEST_PACKET'
Assert-NoActivity
try {
    $prepared = & $prepare -PacketDirectory $packet | ConvertFrom-Json -AsHashtable
    $digest = Get-BoundDigest
    Assert-Test ($prepared.Outcome -ceq 'V25_OWNER_BINDING_PREPARED_OFFLINE' -and
        $prepared.ManifestSHA256 -ceq $digest -and $prepared.BaselineManifestSHA256 -ceq $baselineSeal) 'PREPARER_RESULT'
    $cases.Add('fresh-owner-seal')

    $verified = Invoke-Verify $digest
    Assert-Test ($verified.Exit -eq 0 -and $verified.Output.Count -eq 1) 'VERIFY_EXIT'
    $result = $verified.Output[0] | ConvertFrom-Json -AsHashtable
    Assert-Test ($result.Outcome -ceq 'OFFLINE_V25_OWNER_INVOCATION_VERIFIED' -and
        $result.ManifestSHA256 -ceq $digest -and $result.BaselineManifestSHA256 -ceq $baselineSeal -and
        $result.Port -eq 55445 -and $result.Database -ceq 'protective_v25_baseline' -and
        $result.Owner -ceq 'protective_v25_owner' -and $result.Runtime -ceq 'protective_v25_runtime' -and
        $result.MigrationCount -eq 11 -and $result.HbaVerified -eq $true -and
        $result.FreshTargetVerified -eq $true -and $result.RolePlanVerified -eq $true -and
        $result.ProtectedBoundaryVerified -eq $true -and $result.InitializationAttempts -eq 0 -and
        $result.StartupAttempts -eq 0 -and $result.ExecutionClaimed -eq $false -and
        $result.EffectiveDatabaseRolesVerified -eq $false -and $result.InitAuthorized -eq $false -and
        $result.StartupAuthorized -eq $false -and $result.RoleActivationAuthorized -eq $false) 'VERIFY_SCOPE'
    Assert-NoActivity
    $cases.Add('offline-scope-and-freshness')

    Assert-Rejected ('0' * 64) 'OWNER_SEAL' 'MANIFEST_HASH_MISMATCH'
    $cases.Add('reject-wrong-manifest')

    $original = [IO.File]::ReadAllBytes($native)
    try {
        [IO.File]::AppendAllText($native, "`n# Changed test member", $utf8)
        Assert-Rejected $digest 'OWNER_SEAL' 'HASH_MISMATCH'
    } finally { [IO.File]::WriteAllBytes($native, $original) }
    $cases.Add('reject-changed-native-member')

    try {
        [IO.File]::WriteAllText($claim, '{}', $utf8)
        Assert-Rejected $digest 'CLAIM' 'OWNER_PACKET_ALREADY_USED'
        Assert-Test ([IO.File]::ReadAllText($claim) -ceq '{}' -and
            !(Test-Path -LiteralPath $execution)) 'CLAIM_PRESERVED'
    } finally { [IO.File]::Delete($claim) }
    $cases.Add('reject-existing-claim')

    $restored = Invoke-Verify $digest
    Assert-Test ($restored.Exit -eq 0 -and $restored.Output.Count -eq 1 -and
        (Get-BoundDigest) -ceq $digest) 'RESTORED_SEAL'
    Assert-NoActivity
    $cases.Add('restore-test-copy-and-confirm-no-execution')
} finally {
    if (Test-Path -LiteralPath $packet) {
        Assert-Test ([IO.Path]::GetDirectoryName($packet) -ieq $target -and
            [IO.Path]::GetFileName($packet) -ceq $name -and
            (Resolve-Path -LiteralPath $packet).Path -ieq $packet) 'CLEANUP_PATH'
        foreach ($path in @($target, $packet, (Join-Path $packet 'lib'))) {
            if (Test-Path -LiteralPath $path) {
                $item = Get-Item -LiteralPath $path -Force
                Assert-Test ($item.PSIsContainer -and !($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) 'CLEANUP_DIRECTORY'
            }
        }
        $lib = Join-Path $packet 'lib'
        if (Test-Path -LiteralPath $lib) {
            foreach ($file in Get-ChildItem -LiteralPath $lib -Force -File -Filter '*.jar') {
                Assert-Test (!($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) 'CLEANUP_JAR'
                [IO.File]::Delete($file.FullName)
            }
            [IO.Directory]::Delete($lib)
        }
        foreach ($file in @($manifest, $launch, $native, (Join-Path $packet 'ProtectiveV25BaselineOwner55445.java'))) {
            if (Test-Path -LiteralPath $file) {
                $item = Get-Item -LiteralPath $file -Force
                Assert-Test (!$item.PSIsContainer -and !($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) 'CLEANUP_MEMBER'
                [IO.File]::Delete($file)
            }
        }
        [IO.Directory]::Delete($packet)
    }
}

[pscustomobject]@{
    Outcome = 'PROTECTIVE_V25_OWNER_BINDING_TESTS_PASSED'
    Passed = $cases.Count
    Cases = $cases.ToArray()
    InitAttempts = 0
    StartupAttempts = 0
} | ConvertTo-Json -Compress
