#Requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$packetName = 'v27-a1-test-' + [Guid]::NewGuid().ToString('N')
$packet = Join-Path $target $packetName
$entry = Join-Path $packet 'A.ps1'
$manifestPath = Join-Path $packet 'manifest.json'
$hbaName = 'pg_hba.runtime-admission.conf'
$hbaPath = Join-Path $packet $hbaName
$claimPath = Join-Path $packet 'execution.claim.json'
$execution = Join-Path $packet 'execution'
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$expectedHba = @(
    'host postgres eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256'
    'host eod_ownership_v27_baseline eod_ownership_v27_bootstrap 127.0.0.1/32 scram-sha-256'
    'host eod_ownership_v27_baseline eod_ownership_v27_producer 127.0.0.1/32 scram-sha-256'
    'host eod_ownership_v27_baseline eod_ownership_v27_reader 127.0.0.1/32 scram-sha-256'
    'host all all 0.0.0.0/0 reject'
    'host all all ::/0 reject'
) -join [char]10
$expectedHba += [char]10
$tests = [Collections.Generic.List[string]]::new()
. (Join-Path $PSScriptRoot 'eod-ownership-v27-runtime-admission/EodOwnershipV27RuntimeAdmissionEvidence55446.ps1')
foreach ($helper in (Get-EodOwnershipV27RuntimeAdmissionGrantHelpers55446 $target)) { . $helper }

function Assert-Test([bool] $Condition, [string] $Code) {
    if (!$Condition) { throw "V27_RUNTIME_ADMISSION_TEST_$Code" }
}

function Get-Seal([string] $Path) {
    (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash
}

function Write-TestManifest($Value) {
    [IO.File]::WriteAllText($manifestPath, ($Value | ConvertTo-Json -Compress -Depth 16) + [char]10, $utf8)
}

function Invoke-OfflineEntry([string] $Seal) {
    $lines = @(& $shell -NoLogo -NoProfile -NonInteractive -File $entry -ManifestSHA256 $Seal)
    @{ ExitCode = $LASTEXITCODE; Lines = $lines }
}

function Assert-Rejected([string] $Seal, [string] $Code) {
    $result = Invoke-OfflineEntry $Seal
    Assert-Test ($result.ExitCode -eq 2 -and $result.Lines.Count -eq 1 -and
        $result.Lines[0] -cmatch '^[A-Z0-9_]+_LAUNCHER_ERROR Stage=[A-Z_]+( Code=[A-Z0-9_]+)?$') $Code
}

function Assert-OfflineProof([string] $Seal) {
    $result = Invoke-OfflineEntry $Seal
    Assert-Test ($result.ExitCode -eq 0 -and $result.Lines.Count -eq 1) 'VERIFY_EXIT'
    $proof = $result.Lines[0] | ConvertFrom-Json -AsHashtable
    Assert-Test ($proof.Outcome -ceq 'OFFLINE_V27_RUNTIME_ADMISSION_55446_VERIFIED' -and
        $proof.ManifestSHA256 -ceq $Seal -and $proof.AdmissionHbaSHA256 -ceq (Get-Seal $hbaPath) -and
        $proof.GrantBeginSHA256 -ceq $pins.GrantBeginSHA256 -and $proof.GrantExitSHA256 -ceq $pins.GrantExitSHA256 -and
        $proof.TargetStoppedVerified -and $proof.ProtectedBoundaryVerified -and $proof.PlannedScramLoginVerified -and
        $proof.UnchangedGrantsPlanned -and $proof.UnchangedHistoryPlanned -and $proof.StartupAttempts -eq 0 -and
        !$proof.ExecutionClaimed -and !$proof.EffectiveRuntimeAdmissionVerified) 'VERIFY_SCOPE'
}

Assert-Test (!(Test-Path -LiteralPath $packet)) 'FRESH_PACKET'
$before = Read-EodOwnershipV27RuntimeAdmissionEvidence55446 $target
Assert-EodOwnershipV27RuntimeAdmissionStopped55446 $target $before
$pins = $before.Pins
try {
    $prepared = & (Join-Path $PSScriptRoot 'Prepare-EodOwnershipV27RuntimeAdmission55446.ps1') -PacketDirectory $packet |
        ConvertFrom-Json -AsHashtable
    $seal = Get-Seal $manifestPath
    $manifestBytes = [IO.File]::ReadAllBytes($manifestPath)
    $hbaBytes = [IO.File]::ReadAllBytes($hbaPath)
    $manifest = $utf8.GetString($manifestBytes) | ConvertFrom-Json -AsHashtable
    $shell = $manifest.PowerShellPath
    Assert-Test ($prepared.Outcome -ceq 'V27_RUNTIME_ADMISSION_55446_PREPARED_OFFLINE' -and
        $prepared.ManifestSHA256 -ceq $seal -and $prepared.Members -eq 14 -and $prepared.Entry -ceq 'A.ps1' -and
        $manifest.PacketName -ceq $packetName -and $manifest.Port -eq 55446 -and
        $manifest.GrantManifestSHA256 -ceq $pins.GrantManifestSHA256 -and
        $manifest.GrantReceiptPins.Count -eq $pins.GrantReceiptPins.Count -and
        $manifest.GrantReceiptPins['execution/begin.json'] -ceq $pins.GrantBeginSHA256 -and
        $manifest.GrantReceiptPins['execution/exit.json'] -ceq $pins.GrantExitSHA256 -and
        $manifest.StoppedControlSHA256 -ceq $pins.StoppedControlSHA256 -and
        ($manifest.MigrationVersions -join ',') -ceq '1,2,3,4,5,6,7,8,9,10,27') 'PREPARED_SCOPE'
    Assert-Test ($utf8.GetString($hbaBytes) -ceq $expectedHba -and
        $manifest.Authentication -ceq 'scram-sha-256' -and $manifest.RuntimeHost -ceq '127.0.0.1/32' -and
        $manifest.ProducerDormant -and $manifest.ReaderDormant -and !$manifest.StartupAuthorized -and
        !$manifest.RoleActivationAuthorized -and !$manifest.GrantChangesAllowed -and !$manifest.MigrationsAllowed) 'HBA_ROLE_SCOPE'
    $tests.Add('fresh-packet-binds-grants-and-exact-loopback-hba')

    Assert-OfflineProof $seal
    $tests.Add('default-verify-is-offline-and-preserves-scope')

    Assert-Rejected ('0' * 64) 'REJECT_WRONG_SEAL'
    $tests.Add('reject-wrong-seal')

    try {
        $changedHba = $expectedHba.Replace('eod_ownership_v27_reader 127.0.0.1/32', 'eod_ownership_v27_reader 127.0.0.0/8')
        [IO.File]::WriteAllText($hbaPath, $changedHba, $utf8)
        Assert-Rejected $seal 'REJECT_HBA_TAMPER'
        $changed = $utf8.GetString($manifestBytes) | ConvertFrom-Json -AsHashtable
        $changed.AdmissionHbaSHA256 = Get-Seal $hbaPath
        $changed.Files[$hbaName] = $changed.AdmissionHbaSHA256
        Write-TestManifest $changed
        Assert-Rejected (Get-Seal $manifestPath) 'REJECT_RESEALED_HBA_WIDENING'
    } finally {
        [IO.File]::WriteAllBytes($hbaPath, $hbaBytes)
        [IO.File]::WriteAllBytes($manifestPath, $manifestBytes)
    }
    $tests.Add('reject-hba-widening-even-with-recomputed-seal')

    foreach ($field in @('GrantBeginSHA256','GrantExitSHA256','ProducerDormant','ReaderDormant','GrantChangesAllowed','MigrationsAllowed')) {
        $changed = $utf8.GetString($manifestBytes) | ConvertFrom-Json -AsHashtable
        $changed[$field] = if ($field -clike 'Grant*SHA256') { '0' * 64 } else { !$changed[$field] }
        try {
            Write-TestManifest $changed
            Assert-Rejected (Get-Seal $manifestPath) "RESEALED_$field"
        } finally { [IO.File]::WriteAllBytes($manifestPath, $manifestBytes) }
    }
    $tests.Add('reject-resealed-receipt-role-or-scope-changes')

    [IO.File]::WriteAllText($claimPath, '{}', $utf8)
    try {
        Assert-Rejected $seal 'REJECT_EXISTING_CLAIM'
        Assert-Test ([IO.File]::ReadAllText($claimPath) -ceq '{}' -and !(Test-Path -LiteralPath $execution)) 'CLAIM_PRESERVED'
    } finally { [IO.File]::Delete($claimPath) }
    $tests.Add('reject-existing-claim-without-changing-it')

    Assert-OfflineProof $seal
    $after = Read-EodOwnershipV27RuntimeAdmissionEvidence55446 $target
    Assert-EodOwnershipV27RuntimeAdmissionStopped55446 $target $after
    Assert-Test (!(Test-Path -LiteralPath $claimPath) -and !(Test-Path -LiteralPath $execution) -and
        $after.Pins.GrantExitSHA256 -ceq $pins.GrantExitSHA256 -and (Get-Seal $manifestPath) -ceq $seal) 'FINAL_INVARIANTS'
    $tests.Add('restored-packet-and-prior-evidence-verify')
} finally {
    if (Test-Path -LiteralPath $packet) {
        $resolved = (Resolve-Path -LiteralPath $packet).Path
        Assert-V27GrantLocal $resolved $true
        Assert-Test ($resolved -ieq $packet -and [IO.Path]::GetDirectoryName($resolved) -ieq $target -and
            [IO.Path]::GetFileName($resolved) -cmatch '^v27-a1-test-[a-f0-9]{32}$' -and
            !(Test-Path -LiteralPath $claimPath) -and !(Test-Path -LiteralPath $execution) -and
            @(Get-ChildItem -LiteralPath $resolved -Force -Recurse -Attributes ReparsePoint).Count -eq 0) 'CLEANUP_SCOPE'
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}

[ordered]@{
    Outcome = 'V27_RUNTIME_ADMISSION_55446_OFFLINE_TESTS_PASSED'
    Passed = $tests.Count
    Cases = $tests.ToArray()
    StartupAttempts = 0
} | ConvertTo-Json -Compress

