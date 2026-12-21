#Requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$name = 'eod-ownership-v27-grant-owner-55446-test-' + [Guid]::NewGuid().ToString('N')
$packet = Join-Path $target $name
$manifest = Join-Path $packet 'manifest.json'
$launch = Join-Path $packet 'Launch.ps1'
$native = Join-Path $packet 'Invoke-EodOwnershipV27GrantNative55446.ps1'
$claim = Join-Path $packet 'execution.claim.json'
$execution = Join-Path $packet 'execution'
$preparer = Join-Path $PSScriptRoot 'Prepare-EodOwnershipV27GrantOwner55446.ps1'
$shell = (Get-Process -Id $PID -ErrorAction Stop).Path
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$baselineName = 'eod-ownership-v27-baseline-packet-55446-v1'
$ownerName = 'eod-ownership-v27-baseline-owner-55446-v1'
$expectedControl = '9555F1F81B86F18165D67A860CE5A85254B0549A8ED3FD066A0739F34FAF3E17'
$expectedScope = [ordered]@{
    Port = 55446
    Owner = 'eod_ownership_v27_owner'
    Producer = 'eod_ownership_v27_producer'
    Reader = 'eod_ownership_v27_reader'
    ProducerDormant = $true
    ReaderDormant = $true
    StartupAuthorized = $false
    RoleActivationAuthorized = $false
}
$expectedSeals = [ordered]@{
    BaselineManifestSHA256 = '36C4379B7B61DE8F0B1526A262A44F41DA71A823C4F49FE80210F8DDF2AB3FC3'
    BaselineOwnerManifestSHA256 = 'E206F93CFAB5F3736153C234015CAFD14C5DE783D8ABE357812E9F5A8DFADF01'
    PriorBeginSHA256 = 'C5D5348E0110D04065B4675CC4197CD816D707980DE28947EE2123248C6B0CC3'
    PriorExitSHA256 = '230DF027E5AA4F5BD39601F18DAAE446585E002055B771CA9DB943FB170D160D'
}
$baselinePaths = [ordered]@{
    BaselineManifestSHA256 = Join-Path $target "$baselineName/manifest.json"
    BaselineOwnerManifestSHA256 = Join-Path $target "$ownerName/manifest.json"
    PriorBeginSHA256 = Join-Path $target "$ownerName/execution/begin.json"
    PriorExitSHA256 = Join-Path $target "$ownerName/execution/exit.json"
}
$cases = [Collections.Generic.List[string]]::new()

function Assert-Test([bool]$Condition, [string]$Code) {
    if (!$Condition) { throw "V27_GRANT_OWNER_TEST_$Code" }
}

function Get-Sha([string]$Path) {
    (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash
}

function Assert-NoActivity {
    Assert-Test (!(Test-Path -LiteralPath $claim) -and !(Test-Path -LiteralPath $execution)) 'OFFLINE_BOUNDARY'
    foreach ($entry in $baselinePaths.GetEnumerator()) {
        Assert-Test ((Get-Sha $entry.Value) -ceq $expectedSeals[$entry.Key]) "BASELINE_$($entry.Key)"
    }
    $baseline = Get-Content -LiteralPath $baselinePaths.BaselineManifestSHA256 -Raw | ConvertFrom-Json -AsHashtable
    $targetPath = Join-Path $target "$baselineName/target.json"
    Assert-Test ((Get-Sha $targetPath) -ceq $baseline.files['target.json']) 'SEALED_TARGET'
    $sealedTarget = Get-Content -LiteralPath $targetPath -Raw | ConvertFrom-Json -AsHashtable
    $data = [IO.Path]::GetFullPath($sealedTarget.dataDirectory)
    Assert-Test ($sealedTarget.port -eq 55446 -and $data.EndsWith('\KiteEodOwnershipV27Baseline-01\data',
        [StringComparison]::OrdinalIgnoreCase)) 'TARGET_PATH'
    Assert-Test (!(Test-Path -LiteralPath (Join-Path $data 'postmaster.pid')) -and
        (Get-Sha (Join-Path $data 'global/pg_control')) -ceq $expectedControl) 'STOPPED_CONTROL'
    foreach ($file in @('pg_hba.conf', 'pg_ident.conf')) {
        Assert-Test ((Get-Sha (Join-Path $data $file)) -ceq $baseline.files[$file]) 'INSTALLED_AUTH_FILES'
    }
}

function Invoke-Verify([string]$Digest) {
    $output = @(& $shell -NoLogo -NoProfile -NonInteractive -File $launch -Mode Verify -ManifestSHA256 $Digest)
    @{ Exit = $LASTEXITCODE; Output = $output }
}

function Assert-Rejected([string]$Digest, [string]$Case) {
    $result = Invoke-Verify $Digest
    Assert-Test ($result.Exit -eq 2 -and $result.Output.Count -eq 1 -and
        $result.Output[0] -cmatch '^EOD_OWNERSHIP_V27_GRANT_55446_LAUNCHER_ERROR Stage=[A-Z_]+ Code=[A-Z_]+$') $Case
}

function Assert-BoundScope([System.Collections.IDictionary]$Record, [System.Collections.IDictionary]$Expected) {
    foreach ($field in $Expected.Keys) {
        $value = $Record[$field]
        Assert-Test ($Record.Contains($field) -and $value -ceq $Expected[$field] -and
            ($Expected[$field] -isnot [bool] -or $value -is [bool])) "SCOPE_$field"
    }
}

Assert-Test (!(Test-Path -LiteralPath $packet)) 'FRESH_TEST_PACKET'
Assert-NoActivity
try {
    $prepared = & $preparer -PacketDirectory $packet | ConvertFrom-Json -AsHashtable
    $seal = Get-Sha $manifest
    $bound = Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json -AsHashtable
    Assert-Test ($prepared.Outcome -ceq 'V27_GRANT_OWNER_BINDING_PREPARED_OFFLINE' -and
        $prepared.ManifestSHA256 -ceq $seal -and
        $bound.Format -ceq 'EodOwnershipV27GrantOwnerBinding/v1' -and $bound.PacketName -ceq $name -and
        $bound.Database -ceq 'eod_ownership_v27_baseline' -and $bound.StoppedControlSHA256 -ceq $expectedControl) 'PREPARE'
    Assert-BoundScope $bound $expectedSeals
    Assert-BoundScope $bound $expectedScope
    Assert-Test ($bound.BaselineReceiptPins.Count -eq 14 -and
        $bound.BaselineReceiptPins['execution/begin.json'] -ceq $expectedSeals.PriorBeginSHA256 -and
        $bound.BaselineReceiptPins['execution/exit.json'] -ceq $expectedSeals.PriorExitSHA256) 'RECEIPT_BINDINGS'
    $cases.Add('fresh-packet-binds-both-baseline-receipts')

    $verified = Invoke-Verify $seal
    Assert-Test ($verified.Exit -eq 0 -and $verified.Output.Count -eq 1) 'VERIFY_EXIT'
    $proof = $verified.Output[0] | ConvertFrom-Json -AsHashtable
    Assert-Test ($proof.Outcome -ceq 'OFFLINE_V27_GRANT_OWNER_VERIFIED' -and $proof.Mode -ceq 'Verify' -and
        $proof.ManifestSHA256 -ceq $seal -and $proof.MigrationCount -eq 11 -and
        ($proof.ProducerApprovalPrivileges -join ',') -ceq 'SELECT,INSERT' -and
        ($proof.ReaderApprovalPrivileges -join ',') -ceq 'SELECT' -and
        $proof.GrantScopeVerifiedOffline -eq $true -and $proof.EffectiveGrantsVerified -eq $false -and
        $proof.StoppedTargetVerified -eq $true -and $proof.ProtectedBoundaryVerified -eq $true -and
        $proof.StartupAttempts -eq 0 -and $proof.ExecutionClaimed -eq $false) 'OFFLINE_PROOF'
    Assert-BoundScope $proof $expectedSeals
    Assert-BoundScope $proof $expectedScope
    Assert-NoActivity
    $cases.Add('offline-grant-and-stopped-target-scope')

    Assert-Rejected ('0' * 64) 'REJECT_WRONG_SEAL'
    $cases.Add('reject-wrong-seal')

    $bytes = [IO.File]::ReadAllBytes($native)
    try {
        [IO.File]::AppendAllText($native, [Environment]::NewLine + '# changed test member', $utf8)
        Assert-Rejected $seal 'REJECT_CHANGED_MEMBER'
    } finally {
        [IO.File]::WriteAllBytes($native, $bytes)
    }
    $cases.Add('reject-changed-member')

    $bytes = [IO.File]::ReadAllBytes($manifest)
    foreach ($field in @('PriorBeginSHA256','PriorExitSHA256','Producer','ReaderDormant','StartupAuthorized')) {
        $changed = $utf8.GetString($bytes) | ConvertFrom-Json -AsHashtable
        $changed[$field] = switch ($field) {
            'Producer' { $bound.Reader }
            'ReaderDormant' { $false }
            'StartupAuthorized' { $true }
            default { '0' * 64 }
        }
        try {
            [IO.File]::WriteAllText($manifest, ($changed | ConvertTo-Json -Depth 18 -Compress), $utf8)
            Assert-Rejected (Get-Sha $manifest) "REJECT_RESEALED_$field"
        } finally {
            [IO.File]::WriteAllBytes($manifest, $bytes)
        }
    }
    $cases.Add('reject-resealed-receipt-role-or-authority-changes')

    [IO.File]::WriteAllText($claim, '{}', $utf8)
    try {
        Assert-Rejected $seal 'REJECT_EXISTING_CLAIM'
        Assert-Test ([IO.File]::ReadAllText($claim) -ceq '{}' -and !(Test-Path -LiteralPath $execution)) 'CLAIM_PRESERVED'
    } finally {
        [IO.File]::Delete($claim)
    }
    $cases.Add('reject-and-preserve-existing-claim')

    $restored = Invoke-Verify $seal
    Assert-Test ($restored.Exit -eq 0 -and $restored.Output.Count -eq 1 -and
        (Get-Sha $manifest) -ceq $seal) 'RESTORED_PACKET'
    Assert-NoActivity
    $cases.Add('restore-packet-and-preserve-original-evidence')
} finally {
    if (Test-Path -LiteralPath $packet) {
        $resolved = (Resolve-Path -LiteralPath $packet).Path
        Assert-Test ($resolved -ieq $packet -and [IO.Path]::GetDirectoryName($resolved) -ieq $target -and
            [IO.Path]::GetFileName($resolved) -ceq $name -and $name -cmatch '^eod-ownership-v27-grant-owner-55446-test-[a-f0-9]{32}$') 'CLEANUP_PATH'
        $item = Get-Item -LiteralPath $resolved -Force
        while ($item) {
            Assert-Test (!($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) 'CLEANUP_REPARSE'
            $item = $item.Parent
        }
        Assert-Test (!(Test-Path -LiteralPath $claim) -and !(Test-Path -LiteralPath $execution) -and
            @(Get-ChildItem -LiteralPath $resolved -Force -Recurse -Attributes ReparsePoint).Count -eq 0) 'CLEANUP_SCOPE'
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}

[pscustomobject]@{
    Outcome = 'EOD_OWNERSHIP_V27_GRANT_OWNER_BINDING_TESTS_PASSED'
    Passed = $cases.Count
    Cases = $cases.ToArray()
    StartupAttempts = 0
} | ConvertTo-Json -Compress
