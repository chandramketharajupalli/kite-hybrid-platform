# Phase 14.50 preparation only. The observed isolation blocker cannot be waived by CLI input.
[CmdletBinding()]
param([string]$ReviewedContractSha256, [switch]$Execute)
$ErrorActionPreference='Stop'
if ($Execute) {
    Write-Output 'STAGE_B_BLOCKED_PUBLIC_ISOLATION; connected=false; credentialsCollected=false; mutations=0; noRetry=true; operationalReadiness=NO_GO'
    exit 20
}
try {
    $root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    $path=Join-Path $PSScriptRoot 'native-stage-b-v1.json'
    if ($ReviewedContractSha256 -cnotmatch '^[A-Fa-f0-9]{64}$' -or
        (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ine $ReviewedContractSha256) { throw 'Rejected' }
    $candidate=Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
    $pins=@($candidate.artifacts | Where-Object {$_.path -ceq 'scripts/provisioning/NativeStageB.psm1'})
    if ($pins.Count -ne 1 -or $pins[0].sha256 -cnotmatch '^[A-F0-9]{64}$') { throw 'Rejected' }
    $module=Join-Path $PSScriptRoot 'NativeStageB.psm1'
    if ((Get-FileHash -LiteralPath $module -Algorithm SHA256).Hash -cne $pins[0].sha256) { throw 'Rejected' }
    Import-Module $module -Force
    Get-NativeStageBPreparation -RepositoryRoot $root -ReviewedContractSha256 $ReviewedContractSha256 | ConvertTo-Json -Depth 6
} catch {
    Write-Output 'STAGE_B_PREPARATION_REJECTED; connected=false; mutations=0; operationalReadiness=NO_GO'
    exit 20
}
