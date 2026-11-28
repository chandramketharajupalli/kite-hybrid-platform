# Outputs a review packet, never executes it. No All stage or live transport exists.
[CmdletBinding()]
param([string]$Stage='A', [string]$SnapshotPath, [string]$CredentialReferencesPath, [switch]$Execute)
$ErrorActionPreference='Stop'
try {
    if ($Stage -cnotin @('A','B','C','D','E') -or $Execute) { throw 'Rejected' }
    Import-Module (Join-Path $PSScriptRoot 'NativeProvisioning.psm1') -Force
    $plan=Get-NativeProvisioningPlan
    $snapshot=$null
    # Optional inputs are sanitized externally captured metadata, never connection strings/passwords.
    if ($SnapshotPath) { $snapshot=Get-Content -LiteralPath $SnapshotPath -Raw | ConvertFrom-Json }
    if ($CredentialReferencesPath) {
        $references=Get-Content -LiteralPath $CredentialReferencesPath -Raw | ConvertFrom-Json
        $null=Test-NativeProvisioningCredentials $references
    }
    New-NativeProvisioningPacket -Stage $Stage -Plan $plan -Snapshot $snapshot | ConvertTo-Json -Depth 20
} catch {
    Write-Output 'NATIVE_PROVISIONING_PREPARATION_REJECTED; execution=false; operationalReadiness=NO_GO'
    exit 1
}
