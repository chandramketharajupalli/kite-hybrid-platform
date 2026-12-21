#Requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$name = 'v27-g2-test-' + [Guid]::NewGuid().ToString('N')
$packet = Join-Path $target $name
$manifest = Join-Path $packet 'manifest.json'
$entry = Join-Path $packet 'G.ps1'
$evidence = Join-Path $packet 'handoff-no-match.json'
$claim = Join-Path $packet 'execution.claim.json'
$execution = Join-Path $packet 'execution'
$preparer = Join-Path $PSScriptRoot 'Prepare-EodOwnershipV27GrantR2Owner55446.ps1'
$shell = (Get-Process -Id $PID -ErrorAction Stop).Path
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$baselineName = 'eod-ownership-v27-baseline-packet-55446-v1'
$ownerName = 'eod-ownership-v27-baseline-owner-55446-v1'
$originalName = 'eod-ownership-v27-grant-owner-55446-v1'
$original = Join-Path $target $originalName
$expectedControl = '9555F1F81B86F18165D67A860CE5A85254B0549A8ED3FD066A0739F34FAF3E17'
$expectedScope = [ordered]@{
    Port = 55446
    Database = 'eod_ownership_v27_baseline'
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
    OriginalGrantManifestSHA256 = 'EAB2B1B648908E2C711EBD8EDABD5B5E58BE23C07F54A1B23E2D75A445C02A4E'
}
$evidencePaths = [ordered]@{
    BaselineManifestSHA256 = Join-Path $target "$baselineName/manifest.json"
    BaselineOwnerManifestSHA256 = Join-Path $target "$ownerName/manifest.json"
    PriorBeginSHA256 = Join-Path $target "$ownerName/execution/begin.json"
    PriorExitSHA256 = Join-Path $target "$ownerName/execution/exit.json"
    OriginalGrantManifestSHA256 = Join-Path $original 'manifest.json'
}
$cases = [Collections.Generic.List[string]]::new()

function Assert-Test([bool]$Condition, [string]$Code) {
    if (!$Condition) { throw "V27_GRANT_R2_OWNER_TEST_$Code" }
}

function Get-Sha([string]$Path) {
    (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash
}

function Read-Json([string]$Path) {
    Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json -AsHashtable
}

function Assert-NoActivity {
    foreach ($root in @($packet, $original)) {
        Assert-Test (!(Test-Path -LiteralPath (Join-Path $root 'execution.claim.json')) -and
            !(Test-Path -LiteralPath (Join-Path $root 'execution'))) 'OFFLINE_BOUNDARY'
    }
    foreach ($pin in $evidencePaths.GetEnumerator()) {
        Assert-Test ((Get-Sha $pin.Value) -ceq $expectedSeals[$pin.Key]) "PIN_$($pin.Key)"
    }
    $originalGrant = Read-Json $evidencePaths.OriginalGrantManifestSHA256
    foreach ($file in $originalGrant.Files.Keys) {
        Assert-Test ((Get-Sha (Join-Path $original $file)) -ceq $originalGrant.Files[$file]) 'ORIGINAL_MEMBER'
    }
    $baseline = Read-Json $evidencePaths.BaselineManifestSHA256
    $targetPath = Join-Path $target "$baselineName/target.json"
    Assert-Test ((Get-Sha $targetPath) -ceq $baseline.files['target.json']) 'SEALED_TARGET'
    $sealedTarget = Read-Json $targetPath
    $data = [IO.Path]::GetFullPath($sealedTarget.dataDirectory)
    Assert-Test ($sealedTarget.port -eq 55446 -and $data.EndsWith('\KiteEodOwnershipV27Baseline-01\data',
        [StringComparison]::OrdinalIgnoreCase)) 'TARGET_PATH'
    Assert-Test (!(Test-Path -LiteralPath (Join-Path $data 'postmaster.pid')) -and
        (Get-Sha (Join-Path $data 'global/pg_control')) -ceq $expectedControl) 'STOPPED_CONTROL'
    foreach ($file in $originalGrant.StoppedConfigFiles.Keys) {
        Assert-Test ((Get-Sha (Join-Path $data $file)) -ceq $originalGrant.StoppedConfigFiles[$file]) 'INSTALLED_CONFIG'
    }
}

function Invoke-Verify([string]$Digest, [switch]$DefaultMode) {
    $arguments = @('-NoLogo','-NoProfile','-NonInteractive','-File',$entry,'-ManifestSHA256',$Digest)
    if (!$DefaultMode) { $arguments += @('-Mode','Verify') }
    $output = @(& $shell @arguments)
    @{ Exit = $LASTEXITCODE; Output = $output }
}

function Assert-Rejected([string]$Digest, [string]$Case) {
    $result = Invoke-Verify $Digest
    Assert-Test ($result.Exit -eq 2 -and $result.Output.Count -eq 1 -and
        $result.Output[0] -cmatch '^EOD_OWNERSHIP_V27_GRANT_R2_55446_LAUNCHER_ERROR Stage=[A-Z_]+ Code=[A-Z_]+$') $Case
}

function Assert-BoundValues([System.Collections.IDictionary]$Record, [System.Collections.IDictionary]$Expected) {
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
    $bound = Read-Json $manifest
    $evidenceHash = Get-Sha $evidence
    Assert-Test ($prepared.Outcome -ceq 'V27_GRANT_R2_OWNER_BINDING_PREPARED_OFFLINE' -and
        $prepared.ManifestSHA256 -ceq $seal -and
        $bound.Format -ceq 'EodOwnershipV27GrantR2OwnerBinding/v1' -and $bound.PacketName -ceq $name -and
        $bound.OriginalGrantPacketName -ceq $originalName -and $bound.StoppedControlSHA256 -ceq $expectedControl -and
        $bound.NoMatchEvidenceSHA256 -ceq $evidenceHash -and
        $bound.Files['handoff-no-match.json'] -ceq $evidenceHash -and
        $bound.Files['G.ps1'] -ceq (Get-Sha $entry)) 'PREPARE'
    Assert-BoundValues $bound $expectedScope
    Assert-BoundValues $bound $expectedSeals
    Assert-Test ($bound.BaselineReceiptPins.Count -eq 14 -and
        $bound.BaselineReceiptPins['execution/begin.json'] -ceq $expectedSeals.PriorBeginSHA256 -and
        $bound.BaselineReceiptPins['execution/exit.json'] -ceq $expectedSeals.PriorExitSHA256) 'RECEIPT_BINDINGS'
    $handoff = Read-Json $evidence
    Assert-Test ($handoff.Format -ceq 'EodOwnershipV27GrantR2HandoffEvidence/v1' -and
        $handoff.OriginalGrantPacketName -ceq $originalName -and
        $handoff.OriginalGrantManifestSHA256 -ceq $expectedSeals.OriginalGrantManifestSHA256 -and
        $handoff.DefaultSavedHistory.Scope -ceq 'DefaultConsoleHostSavedPSReadLine' -and
        $handoff.DefaultSavedHistory.Status -ceq 'NO_MATCH' -and
        $handoff.DefaultSavedHistory.PlanRecordCommit -ceq '364dbcbe004e44339a147c2411f39a9f7c872eee' -and
        $handoff.OwnerSessionHistory.Scope -ceq 'OriginalOwnerPowerShellSession' -and
        $handoff.OwnerSessionHistory.Marker -ceq 'V27_GRANT_55446_SESSION_HISTORY' -and
        $handoff.OwnerSessionHistory.Status -ceq 'NO_MATCH' -and
        $handoff.OwnerSessionHistory.PlanRecordCommit -ceq 'dcbafb19577a53f79ff3642833558b76270de5e8' -and
        $handoff.OwnerSessionHistory.SealMatch -is [System.Collections.IDictionary] -and
        $handoff.OwnerSessionHistory.SealMatch.Count -eq 0) 'HANDOFF_EVIDENCE'
    $cases.Add('fresh-short-entry-binds-baseline-and-original-grant')

    $verified = Invoke-Verify $seal -DefaultMode
    Assert-Test ($verified.Exit -eq 0 -and $verified.Output.Count -eq 1) 'VERIFY_EXIT'
    $proof = $verified.Output[0] | ConvertFrom-Json -AsHashtable
    Assert-Test ($proof.Outcome -ceq 'OFFLINE_V27_GRANT_R2_OWNER_VERIFIED' -and $proof.Mode -ceq 'Verify' -and
        $proof.ManifestSHA256 -ceq $seal -and $proof.MigrationCount -eq 11 -and
        $proof.OriginalGrantPacketName -ceq $originalName -and $proof.NoMatchEvidenceVerified -is [bool] -and
        $proof.NoMatchEvidenceVerified -and $proof.NoMatchEvidenceSHA256 -ceq $evidenceHash -and
        ($proof.ProducerApprovalPrivileges -join ',') -ceq 'SELECT,INSERT' -and
        ($proof.ReaderApprovalPrivileges -join ',') -ceq 'SELECT' -and
        $proof.GrantScopeVerifiedOffline -eq $true -and $proof.EffectiveGrantsVerified -eq $false -and
        $proof.StoppedTargetVerified -eq $true -and $proof.ProtectedBoundaryVerified -eq $true -and
        $proof.StartupAttempts -eq 0 -and $proof.ExecutionClaimed -eq $false) 'OFFLINE_PROOF'
    Assert-BoundValues $proof $expectedScope
    Assert-BoundValues $proof $expectedSeals
    Assert-NoActivity
    $cases.Add('default-verify-confirms-no-match-and-exact-dormant-scope')

    Assert-Rejected ('0' * 64) 'REJECT_WRONG_SEAL'
    $cases.Add('reject-wrong-seal')

    $manifestBytes = [IO.File]::ReadAllBytes($manifest)
    $evidenceBytes = [IO.File]::ReadAllBytes($evidence)
    try {
        $changedEvidence = $utf8.GetString($evidenceBytes).Replace('NO_MATCH', 'MATCH')
        Assert-Test ($changedEvidence -cne $utf8.GetString($evidenceBytes)) 'EVIDENCE_HAS_NO_MATCH'
        [IO.File]::WriteAllText($evidence, $changedEvidence, $utf8)
        Assert-Rejected $seal 'REJECT_CHANGED_EVIDENCE'
        $changed = $utf8.GetString($manifestBytes) | ConvertFrom-Json -AsHashtable
        $changed.NoMatchEvidenceSHA256 = Get-Sha $evidence
        $changed.Files['handoff-no-match.json'] = $changed.NoMatchEvidenceSHA256
        [IO.File]::WriteAllText($manifest, ($changed | ConvertTo-Json -Depth 20 -Compress), $utf8)
        Assert-Rejected (Get-Sha $manifest) 'REJECT_RESEALED_EVIDENCE'
    } finally {
        [IO.File]::WriteAllBytes($manifest, $manifestBytes)
        [IO.File]::WriteAllBytes($evidence, $evidenceBytes)
    }
    $cases.Add('reject-changed-evidence-with-or-without-reseal')

    foreach ($field in @('OriginalGrantManifestSHA256','PriorBeginSHA256','PriorExitSHA256','ReaderDormant')) {
        $changed = $utf8.GetString($manifestBytes) | ConvertFrom-Json -AsHashtable
        $changed[$field] = if ($field -ceq 'ReaderDormant') { $false } else { '0' * 64 }
        try {
            [IO.File]::WriteAllText($manifest, ($changed | ConvertTo-Json -Depth 20 -Compress), $utf8)
            Assert-Rejected (Get-Sha $manifest) "REJECT_RESEALED_$field"
        } finally {
            [IO.File]::WriteAllBytes($manifest, $manifestBytes)
        }
    }
    $cases.Add('reject-resealed-original-baseline-or-role-pins')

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
        (Get-Sha $manifest) -ceq $seal -and (Get-Sha $evidence) -ceq $evidenceHash) 'RESTORED_PACKET'
    Assert-NoActivity
    $cases.Add('restore-packet-and-preserve-original-evidence')
} finally {
    if (Test-Path -LiteralPath $packet) {
        $resolved = (Resolve-Path -LiteralPath $packet).Path
        Assert-Test ($resolved -ieq $packet -and [IO.Path]::GetDirectoryName($resolved) -ieq $target -and
            [IO.Path]::GetFileName($resolved) -ceq $name -and $name -cmatch '^v27-g2-test-[a-f0-9]{32}$') 'CLEANUP_PATH'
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
    Outcome = 'EOD_OWNERSHIP_V27_GRANT_R2_OWNER_BINDING_TESTS_PASSED'
    Passed = $cases.Count
    Cases = $cases.ToArray()
    StartupAttempts = 0
} | ConvertTo-Json -Compress
