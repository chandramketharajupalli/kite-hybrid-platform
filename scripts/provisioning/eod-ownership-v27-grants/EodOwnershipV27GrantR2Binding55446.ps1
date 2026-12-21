function Get-EodOwnershipV27GrantR2Handoff55446 {
    [ordered]@{
        Format = 'EodOwnershipV27GrantR2HandoffEvidence/v1'
        OriginalGrantPacketName = 'eod-ownership-v27-grant-owner-55446-v1'
        OriginalGrantManifestSHA256 = 'EAB2B1B648908E2C711EBD8EDABD5B5E58BE23C07F54A1B23E2D75A445C02A4E'
        DefaultSavedHistory = [ordered]@{
            Scope = 'DefaultConsoleHostSavedPSReadLine'
            Status = 'NO_MATCH'
            PlanRecordCommit = '364dbcbe004e44339a147c2411f39a9f7c872eee'
        }
        OwnerSessionHistory = [ordered]@{
            Scope = 'OriginalOwnerPowerShellSession'
            Marker = 'V27_GRANT_55446_SESSION_HISTORY'
            Status = 'NO_MATCH'
            SealMatch = [ordered]@{}
            PlanRecordCommit = 'dcbafb19577a53f79ff3642833558b76270de5e8'
        }
    }
}

function Get-EodOwnershipV27GrantR2EvidenceBytes55446 {
    $evidence = Get-EodOwnershipV27GrantR2Handoff55446
    $json = ($evidence | ConvertTo-Json -Depth 8 -Compress) + "`n"
    return ,([Text.UTF8Encoding]::new($false, $true).GetBytes($json))
}

function Read-EodOwnershipV27GrantR2Original55446([string] $TargetRoot) {
    Assert-V27GrantLocal $TargetRoot $true
    $binding = Get-EodOwnershipV27GrantR2Handoff55446
    $root = Join-Path $TargetRoot $binding.OriginalGrantPacketName
    Assert-V27GrantLocal $root $true
    $inventory = @(Get-ChildItem -LiteralPath $root -Force -Name)
    if ('execution.claim.json' -iin $inventory -or 'execution' -iin $inventory) {
        throw 'R2_ORIGINAL_GRANT_ALREADY_CLAIMED'
    }
    $original = Read-V27GrantJson (Join-Path $root 'manifest.json') $binding.OriginalGrantManifestSHA256
    if ($original.Format -cne 'EodOwnershipV27GrantOwnerBinding/v1' -or
        $original.PacketName -cne $binding.OriginalGrantPacketName) { throw 'R2_ORIGINAL_GRANT_SCOPE' }

    $topMembers = @($original.Files.Keys | Where-Object { $_ -cnotlike 'lib/*' })
    Assert-V27GrantNames $inventory ($topMembers + @('lib','manifest.json'))
    $lib = Join-Path $root 'lib'
    Assert-V27GrantLocal $lib $true
    $expectedLib = @($original.Files.Keys | Where-Object { $_ -clike 'lib/*' } | ForEach-Object { Split-Path -Leaf $_ })
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath $lib -Force -Name) $expectedLib
    foreach ($member in $original.Files.GetEnumerator()) {
        Assert-V27GrantHash (Join-Path $root $member.Key) $member.Value
    }
    return $original
}

function Assert-EodOwnershipV27GrantR2Evidence55446([string] $TargetRoot, [string] $PacketRoot,
    [System.Collections.IDictionary] $Manifest) {
    $binding = Get-EodOwnershipV27GrantR2Handoff55446
    $bytes = Get-EodOwnershipV27GrantR2EvidenceBytes55446
    $expectedEvidenceSHA256 = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    if ($Manifest.OriginalGrantPacketName -cne $binding.OriginalGrantPacketName -or
        $Manifest.OriginalGrantManifestSHA256 -cne $binding.OriginalGrantManifestSHA256 -or
        $Manifest.NoMatchEvidenceSHA256 -cne $expectedEvidenceSHA256 -or
        $Manifest.Files['handoff-no-match.json'] -cne $expectedEvidenceSHA256) { throw 'R2_NO_MATCH_EVIDENCE_SCOPE' }

    Assert-V27GrantHash (Join-Path $PacketRoot 'handoff-no-match.json') $expectedEvidenceSHA256
    [void](Read-EodOwnershipV27GrantR2Original55446 $TargetRoot)
}
