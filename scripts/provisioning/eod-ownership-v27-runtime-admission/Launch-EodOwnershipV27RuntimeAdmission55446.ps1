#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[0-9A-Fa-f]{64}$')][string] $ManifestSHA256,
    [ValidateSet('Verify','Execute', IgnoreCase = $false)][string] $Mode = 'Verify'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$targetRoot = [IO.Path]::GetDirectoryName($PSScriptRoot)
$repo = [IO.Path]::GetDirectoryName($targetRoot)
$packetName = [IO.Path]::GetFileName($PSScriptRoot)
$seal = $ManifestSHA256.ToUpperInvariant()
$prefix = 'EOD_OWNERSHIP_V27_ADMISSION_55446'
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
$java = Join-Path $javaHome 'bin/java.exe'
$javaName = 'EodOwnershipV27RuntimeAdmissionOwner55446.java'
$nativeName = 'Invoke-EodOwnershipV27RuntimeAdmissionNative55446.ps1'
$hbaName = 'pg_hba.runtime-admission.conf'
$helper = 'scripts/provisioning/eod-ownership-v27-runtime-admission/EodOwnershipV27RuntimeAdmissionEvidence55446.ps1'
$bindingHelper = 'scripts/provisioning/eod-ownership-v27-grants/EodOwnershipV27GrantBinding55446.ps1'
$r2Helper = 'scripts/provisioning/eod-ownership-v27-grants/EodOwnershipV27GrantR2Binding55446.ps1'
$provisioner = 'apps/trading-core/src/main/java/com/kitehybrid/platform/operator/infrastructure/PostgresEodOwnershipGrantProvisioner.java'
$jarNames = @('flyway-core-11.7.2.jar','flyway-database-postgresql-11.7.2.jar','postgresql-42.7.11.jar',
    'jackson-annotations-2.21.jar','jackson-core-2.21.4.jar','jackson-databind-2.21.4.jar',
    'jackson-dataformat-toml-2.21.4.jar','jackson-datatype-jsr310-2.21.4.jar','slf4j-api-2.0.18.jar',
    'eod-ownership-v27-grants.jar')

if ($Mode -ceq 'Execute') { Write-Host "$($prefix)_ENTRY_BEGIN Mode=Execute SHA256=$seal" }

function Assert-AdmissionEntryFile([string] $Path, [string] $ExpectedHash) {
    if ($Path -cnotmatch '^[A-Za-z]:[\\/]' -or $ExpectedHash -cnotmatch '^[0-9A-F]{64}$') { throw 'OWNER_SEAL_SCOPE' }
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer) { throw 'OWNER_SEAL_SCOPE' }
    while ($item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'OWNER_SEAL_SCOPE' }
        $item = if ($item -is [IO.FileInfo]) { $item.Directory } else { $item.Parent }
    }
    if ((Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash -cne $ExpectedHash) { throw 'OWNER_HASH_MISMATCH' }
}

function Read-AdmissionSeal {
    if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or [IO.Path]::GetFileName($targetRoot) -cne 'target' -or
        $packetName -cnotmatch '^v27-a1(?:(?:-test|-stage)-[0-9a-f]{32})?$' -or
        [IO.Path]::GetFileName($PSCommandPath) -cne 'A.ps1' -or
        ($Mode -ceq 'Execute' -and $packetName -cne 'v27-a1')) { throw 'OWNER_PACKET_SCOPE' }
    $path = Join-Path $PSScriptRoot 'manifest.json'
    Assert-AdmissionEntryFile $path $seal
    if ((Test-Path -LiteralPath (Join-Path $PSScriptRoot 'execution.claim.json')) -or
        (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'execution'))) { throw 'OWNER_PACKET_ALREADY_USED' }
    $manifest = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json -AsHashtable -Depth 18
    if ($manifest.Format -cne 'EodOwnershipV27RuntimeAdmissionOwnerBinding/v1' -or $manifest.PacketName -cne $packetName -or
        $manifest.Port -ne 55446 -or $manifest.Database -cne 'eod_ownership_v27_baseline' -or
        $manifest.Owner -cne 'eod_ownership_v27_owner' -or $manifest.Producer -cne 'eod_ownership_v27_producer' -or
        $manifest.Reader -cne 'eod_ownership_v27_reader' -or $manifest.OwnerSid -cnotmatch '^S-1-(?:[0-9]+-)*[0-9]+$' -or
        $manifest.Authentication -cne 'scram-sha-256' -or $manifest.RuntimeHost -cne '127.0.0.1/32' -or
        ($manifest.MigrationVersions -join ',') -cne '1,2,3,4,5,6,7,8,9,10,27') { throw 'OWNER_MANIFEST_SCOPE' }
    foreach ($flag in @('StartupAuthorized','RoleActivationAuthorized','GrantChangesAllowed','MigrationsAllowed')) {
        if ($manifest[$flag] -isnot [bool] -or $manifest[$flag]) { throw 'OWNER_AUTHORIZATION_SCOPE' }
    }
    foreach ($flag in @('ProducerDormant','ReaderDormant')) {
        if ($manifest[$flag] -isnot [bool] -or !$manifest[$flag]) { throw 'OWNER_DORMANT_SCOPE' }
    }
    $members = @('A.ps1', $nativeName, $javaName, $hbaName) + @($jarNames | ForEach-Object { "lib/$_" })
    $sources = @($helper, $bindingHelper, $r2Helper, $provisioner)
    if ($manifest.Files.Count -ne $members.Count -or $manifest.SourceFiles.Count -ne $sources.Count -or
        @(Compare-Object -CaseSensitive $members @($manifest.Files.Keys)).Count -or
        @(Compare-Object -CaseSensitive $sources @($manifest.SourceFiles.Keys)).Count -or
        $manifest.AdmissionHbaSHA256 -cne $manifest.Files[$hbaName]) { throw 'OWNER_MANIFEST_INVENTORY' }
    foreach ($name in $members) { Assert-AdmissionEntryFile (Join-Path $PSScriptRoot $name) $manifest.Files[$name] }
    foreach ($name in $sources) { Assert-AdmissionEntryFile (Join-Path $repo $name) $manifest.SourceFiles[$name] }
    return $manifest
}

function Assert-AdmissionEnvironment([System.Collections.IDictionary] $Manifest) {
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath $PSScriptRoot -Force -Name) @('manifest.json','A.ps1',$nativeName,$javaName,$hbaName,'lib')
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'lib') -Force -Name) $jarNames
    $process = [Diagnostics.Process]::GetCurrentProcess()
    try { $shell = $process.MainModule.FileName }
    finally { $process.Dispose() }
    if ($shell -ine $Manifest.PowerShellPath) { throw 'OWNER_POWERSHELL_SCOPE' }
    Assert-V27GrantHash $shell $Manifest.PowerShellSHA256
    Assert-V27GrantNames @($Manifest.JavaFiles.Keys) @('bin/java.exe','bin/server/jvm.dll','lib/modules')
    foreach ($name in $Manifest.JavaFiles.Keys) { Assert-V27GrantHash (Join-Path $javaHome $name) $Manifest.JavaFiles[$name] }
    foreach ($name in @('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','CLASSPATH','JDK_JAVAC_OPTIONS')) {
        if ([Environment]::GetEnvironmentVariable($name)) { throw 'JAVA_ENVIRONMENT_OVERRIDE' }
    }
}

function Assert-AdmissionScope([System.Collections.IDictionary] $Manifest, [System.Collections.IDictionary] $Evidence) {
    foreach ($name in @('GrantPacketName','GrantManifestSHA256','GrantBeginSHA256','GrantExitSHA256',
            'TargetSystemIdentifier','StoppedControlSHA256')) {
        if ($Manifest[$name] -cne $Evidence.Pins[$name]) { throw 'OWNER_GRANT_RECEIPT_SCOPE' }
    }
    if ($Manifest.OwnerSid -cne $Evidence.Baseline.OwnerManifest.OwnerSid -or
        $Manifest.PowerShellPath -ine $Evidence.GrantManifest.PowerShellPath -or
        $Manifest.PowerShellSHA256 -cne $Evidence.GrantManifest.PowerShellSHA256 -or
        $Manifest.SourceFiles[$provisioner] -cne $Evidence.GrantManifest.SourceFiles[$provisioner]) {
        throw 'OWNER_PRIOR_BINDING_SCOPE'
    }
    foreach ($pair in @(@($Manifest.GrantReceiptPins, $Evidence.Pins.GrantReceiptPins),
            @($Manifest.StoppedConfigFiles, $Evidence.GrantManifest.StoppedConfigFiles),
            @($Manifest.JavaFiles, $Evidence.GrantManifest.JavaFiles))) {
        Assert-V27GrantNames @($pair[0].Keys) @($pair[1].Keys)
        foreach ($key in $pair[1].Keys) {
            if ($pair[0][$key] -cne $pair[1][$key]) { throw 'OWNER_PRIOR_BINDING_SCOPE' }
        }
    }
    foreach ($name in $jarNames) {
        $key = "lib/$name"
        if ($Manifest.Files[$key] -cne $Evidence.GrantManifest.Files[$key]) { throw 'OWNER_GRANT_LIBRARY_SCOPE' }
    }
    $hba = Get-EodOwnershipV27RuntimeAdmissionHbaBytes55446
    $digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([byte[]]$hba))
    if ($Manifest.AdmissionHbaSHA256 -cne $digest) { throw 'OWNER_ADMISSION_HBA_SCOPE' }
    Assert-EodOwnershipV27RuntimeAdmissionStopped55446 $targetRoot $Evidence
}

function Assert-InteractiveAdmissionOwner([System.Collections.IDictionary] $Manifest) {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $process = [Diagnostics.Process]::GetCurrentProcess()
    try {
        if ($identity.User.Value -cne $Manifest.OwnerSid -or
            ([Security.Principal.WindowsPrincipal]::new($identity)).IsInRole(
                [Security.Principal.WindowsBuiltInRole]::Administrator) -or
            ![Environment]::UserInteractive -or $Host.Name -cne 'ConsoleHost' -or
            [Console]::IsInputRedirected -or [Console]::IsOutputRedirected -or [Console]::IsErrorRedirected -or
            $process.SessionId -le 0) { throw 'NON_ELEVATED_OWNER_CONSOLE_REQUIRED' }
    } finally {
        $process.Dispose()
        $identity.Dispose()
    }
}

$stage = 'OWNER_SEAL'
try {
    $manifest = Read-AdmissionSeal
    . (Join-Path $repo $bindingHelper)
    . (Join-Path $repo $helper)
    Assert-AdmissionEnvironment $manifest

    $stage = 'R2_GRANT_RECEIPTS'
    $evidence = Read-EodOwnershipV27RuntimeAdmissionEvidence55446 $targetRoot
    $stage = 'ADMISSION_SCOPE'
    Assert-AdmissionScope $manifest $evidence

    $stage = 'JAVA_OFFLINE_VERIFY'
    $hbaPath = Join-Path $PSScriptRoot $hbaName
    $javaArgs = @('-cp', (Join-Path $PSScriptRoot 'lib/*'), (Join-Path $PSScriptRoot $javaName),
        'Verify', $evidence.Paths.Baseline, $evidence.GrantRoot, $hbaPath)
    $offline = @(& $java @javaArgs 2>$null)
    if ($LASTEXITCODE -ne 0 -or $offline.Count -ne 1 -or $offline[0] -cne "$($prefix)_JAVA_OFFLINE_VERIFIED") {
        throw 'JAVA_OFFLINE_REJECTED'
    }

    if ($Mode -ceq 'Verify') {
        [ordered]@{
            Outcome = 'OFFLINE_V27_RUNTIME_ADMISSION_55446_VERIFIED'; Mode = 'Verify'; Port = 55446
            ManifestSHA256 = $seal; GrantManifestSHA256 = $manifest.GrantManifestSHA256
            GrantBeginSHA256 = $manifest.GrantBeginSHA256; GrantExitSHA256 = $manifest.GrantExitSHA256
            AdmissionHbaSHA256 = $manifest.AdmissionHbaSHA256; TargetSystemIdentifier = $manifest.TargetSystemIdentifier
            Database = $manifest.Database; Owner = $manifest.Owner; Producer = $manifest.Producer; Reader = $manifest.Reader
            ProducerDormant = $true; ReaderDormant = $true; ProducerLoginPlanned = $true; ReaderLoginPlanned = $true
            Authentication = $manifest.Authentication; RuntimeHost = $manifest.RuntimeHost
            MigrationVersions = $manifest.MigrationVersions; TargetStoppedVerified = $true
            PlannedScramLoginVerified = $true; EffectiveRuntimeAdmissionVerified = $false
            UnchangedGrantsPlanned = $true; UnchangedHistoryPlanned = $true; OriginalGrantPreserved = $true
            ProtectedBoundaryVerified = $true; StartupAttempts = 0; ExecutionClaimed = $false
            StartupAuthorized = $false; RoleActivationAuthorized = $false
        } | ConvertTo-Json -Compress
        exit 0
    }

    $stage = 'OWNER_CONSOLE'
    Assert-InteractiveAdmissionOwner $manifest
    $stage = 'OWNER_CONFIRMATION'
    $confirmation = 'CONFIRM 55446 V27 RUNTIME ADMISSION'
    if ((Read-Host "Type $confirmation to authorize one startup and runtime admission") -cne $confirmation) {
        throw 'OWNER_CONFIRMATION_REQUIRED'
    }

    $stage = 'PRECLAIM'
    $manifest = Read-AdmissionSeal
    Assert-AdmissionEnvironment $manifest
    Assert-InteractiveAdmissionOwner $manifest
    $evidence = Read-EodOwnershipV27RuntimeAdmissionEvidence55446 $targetRoot
    Assert-AdmissionScope $manifest $evidence

    $stage = 'NATIVE_OWNER'
    . (Join-Path $PSScriptRoot $nativeName)
    $nativeArgs = @{ OwnerRoot = $PSScriptRoot; ManifestSHA256 = $seal; JavaPath = $java; Evidence = $evidence }
    if ((Invoke-EodOwnershipV27RuntimeAdmissionNative55446 @nativeArgs) -eq 0) { exit 0 }
    exit 2
} catch {
    $fixed = @('OWNER_PACKET_ALREADY_USED','OWNER_HASH_MISMATCH','OWNER_MANIFEST_SCOPE','OWNER_AUTHORIZATION_SCOPE',
        'OWNER_DORMANT_SCOPE','OWNER_MANIFEST_INVENTORY','OWNER_GRANT_RECEIPT_SCOPE','OWNER_PRIOR_BINDING_SCOPE',
        'OWNER_GRANT_LIBRARY_SCOPE','OWNER_ADMISSION_HBA_SCOPE','NON_ELEVATED_OWNER_CONSOLE_REQUIRED',
        'OWNER_CONFIRMATION_REQUIRED','JAVA_OFFLINE_REJECTED')
    $code = if ($_.Exception.Message -cin $fixed) { $_.Exception.Message } else { 'OWNER_ADMISSION_UNVERIFIED' }
    if ($code -ceq 'OWNER_PACKET_ALREADY_USED') { $stage = 'CLAIM' }
    [Console]::WriteLine("$($prefix)_LAUNCHER_ERROR Stage=$stage Code=$code")
    exit 2
}
