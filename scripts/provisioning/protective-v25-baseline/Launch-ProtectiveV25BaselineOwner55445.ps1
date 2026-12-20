#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[0-9A-Fa-f]{64}$')][string] $ManifestSHA256,
    [ValidateSet('Verify', 'Execute', IgnoreCase = $false)][string] $Mode = 'Verify'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$baselineDigest = '305A071F88720B4634B9D44234751BB561EAEE71D751F54CF3F0136B2B0D6AF2'
$targetRoot = [IO.Path]::GetDirectoryName($PSScriptRoot)
$repo = [IO.Path]::GetDirectoryName($targetRoot)
$baselineName = 'protective-v25-baseline-packet-55445-20261220'
$baseline = Join-Path $targetRoot $baselineName
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
$java = Join-Path $javaHome 'bin/java.exe'
$verifier = 'scripts/provisioning/Prepare-ProtectiveV25BaselinePacket.ps1'
$bindingSource = 'scripts/provisioning/Prepare-ProtectiveV25BaselineOwner55445.ps1'
$javaName = 'ProtectiveV25BaselineOwner55445.java'
$nativeName = 'Invoke-ProtectiveV25BaselineNative55445.ps1'
$rootNames = @('Launch.ps1', $nativeName, $javaName, 'lib', 'manifest.json')
$jarNames = @('flyway-core-11.7.2.jar','flyway-database-postgresql-11.7.2.jar','postgresql-42.7.11.jar',
    'jackson-annotations-2.21.jar','jackson-core-2.21.4.jar','jackson-databind-2.21.4.jar',
    'jackson-dataformat-toml-2.21.4.jar','jackson-datatype-jsr310-2.21.4.jar','slf4j-api-2.0.18.jar')
$protectionFields = @('ServicePID', 'ServiceStartUtcTicks', 'ListenerPID', 'ListenerStartUtcTicks',
    'StoppedClustersVerified', 'PriorEvidenceVerified')

function Assert-LocalMember([string] $Path, [bool] $Directory = $false) {
    if (![IO.Path]::IsPathFullyQualified($Path) -or [IO.Path]::GetPathRoot($Path) -cnotmatch '^[A-Za-z]:\\$') {
        throw 'LOCAL_PATH_REQUIRED'
    }
    $item = Get-Item -LiteralPath $Path -Force
    if (($item -is [IO.DirectoryInfo]) -ne $Directory) { throw 'PATH_KIND' }
    while ($null -ne $item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'REPARSE_PATH' }
        $item = if ($item -is [IO.DirectoryInfo]) { $item.Parent } else { $item.Directory }
    }
}

function Assert-Hash([string] $Path, [string] $Hash) {
    Assert-LocalMember $Path
    if ($Hash -cnotmatch '^[A-F0-9]{64}$' -or
        (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash -cne $Hash) { throw 'HASH_MISMATCH' }
}

function Assert-SameNames([string[]] $Actual, [string[]] $Expected) {
    if ($Actual.Count -ne $Expected.Count -or @(Compare-Object -CaseSensitive $Expected $Actual).Count) {
        throw 'EXACT_INVENTORY_MISMATCH'
    }
}

function Read-Seal([string] $Path, [string] $Digest) {
    Assert-LocalMember $Path
    $bytes = [IO.File]::ReadAllBytes($Path)
    if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -cne $Digest) {
        throw 'MANIFEST_HASH_MISMATCH'
    }
    return [Text.UTF8Encoding]::new($false, $true).GetString($bytes) | ConvertFrom-Json -AsHashtable -Depth 12
}

function Read-VerifiedOwnerPacket {
    $packetName = [IO.Path]::GetFileName($PSScriptRoot)
    if ([IO.Path]::GetFileName($targetRoot) -cne 'target' -or
        $packetName -cnotmatch '^protective-v25-baseline-owner-55445-[a-z0-9]+(?:-[a-z0-9]+)*$' -or
        [IO.Path]::GetFileName($PSCommandPath) -cne 'Launch.ps1') { throw 'OWNER_PACKET_PATH' }
    if ($PSVersionTable.PSEdition -cne 'Core' -or !$IsWindows) { throw 'POWERSHELL_SCOPE' }
    $lib = Join-Path $PSScriptRoot 'lib'
    Assert-LocalMember $PSScriptRoot $true
    Assert-LocalMember $lib $true
    $rootInventory = @(Get-ChildItem -LiteralPath $PSScriptRoot -Force -Name)
    if ('execution.claim.json' -iin $rootInventory -or 'execution' -iin $rootInventory) { throw 'OWNER_PACKET_ALREADY_USED' }
    Assert-SameNames $rootInventory $rootNames
    Assert-SameNames @(Get-ChildItem -LiteralPath $lib -Force -Name) $jarNames
    $manifest = Read-Seal (Join-Path $PSScriptRoot 'manifest.json') $ManifestSHA256.ToUpperInvariant()
    if ($manifest.Format -cne 'ProtectiveV25BaselineOwnerBinding/v1' -or $manifest.PacketName -cne $packetName -or
        $manifest.BaselinePacketName -cne $baselineName -or $manifest.BaselineManifestSHA256 -cne $baselineDigest -or
        $manifest.Port -ne 55445 -or $manifest.Database -cne 'protective_v25_baseline' -or
        $manifest.Owner -cne 'protective_v25_owner' -or $manifest.Runtime -cne 'protective_v25_runtime' -or
        $manifest.OwnerSid -cnotmatch '^S-1-(?:[0-9]+-)*[0-9]+$') { throw 'OWNER_MANIFEST_SCOPE' }
    foreach ($flag in @('InitAuthorized', 'StartupAuthorized', 'RoleActivationAuthorized', 'RoutineCommissioningAuthorized')) {
        if ($manifest[$flag] -isnot [bool] -or $manifest[$flag]) { throw 'OWNER_MANIFEST_AUTHORIZATION_SCOPE' }
    }
    $process = [Diagnostics.Process]::GetCurrentProcess()
    try { $shell = $process.MainModule.FileName }
    finally { $process.Dispose() }
    if ($shell -ine $manifest.PowerShellPath) { throw 'POWERSHELL_IMAGE_SCOPE' }
    Assert-Hash $shell $manifest.PowerShellSHA256
    Assert-SameNames @($manifest.JavaFiles.Keys) @('bin/java.exe','bin/server/jvm.dll','lib/modules')
    foreach ($name in $manifest.JavaFiles.Keys) { Assert-Hash (Join-Path $javaHome $name) $manifest.JavaFiles[$name] }
    $members = @('Launch.ps1', $nativeName, $javaName) + @($jarNames | ForEach-Object { 'lib/' + $_ })
    Assert-SameNames @($manifest.Files.Keys) $members
    foreach ($name in $members) { Assert-Hash (Join-Path $PSScriptRoot $name) $manifest.Files[$name] }
    Assert-SameNames @($manifest.SourceFiles.Keys) @($verifier, $bindingSource)
    foreach ($name in $manifest.SourceFiles.Keys) { Assert-Hash (Join-Path $repo $name) $manifest.SourceFiles[$name] }
    Assert-SameNames @($manifest.ProtectedBoundary.Keys) $protectionFields
    foreach ($name in @('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) {
        if ([Environment]::GetEnvironmentVariable($name)) { throw 'JAVA_ENVIRONMENT_OVERRIDE' }
    }
    return $manifest
}

function Assert-BaselineInputs([System.Collections.IDictionary] $OwnerManifest) {
    $seal = Read-Seal (Join-Path $baseline 'manifest.json') $baselineDigest
    if ($seal.format -cne 'ProtectiveV25BaselineManifest/v1' -or
        $seal.preparationScriptSHA256 -cne $OwnerManifest.SourceFiles[$verifier]) { throw 'BASELINE_VERIFIER_SCOPE' }
    $check = & (Join-Path $repo $verifier) -Mode Verify -PacketDirectory $baseline -ExpectedManifestSha256 $baselineDigest |
        ConvertFrom-Json -AsHashtable
    if ($check.outcome -cne 'OFFLINE_V25_BASELINE_INPUTS_VERIFIED' -or $check.manifestSha256 -cne $baselineDigest -or
        $check.host -cne '127.0.0.1' -or $check.port -ne 55445 -or $check.database -cne $OwnerManifest.Database -or
        $check.owner -cne $OwnerManifest.Owner -or $check.runtime -cne $OwnerManifest.Runtime -or
        ($check.migrations -join ',') -cne '1,2,3,4,5,6,7,8,9,10,25' -or !$check.rolePlanVerified -or
        $check.clusterInitialized -or $check.effectiveDatabaseRolesVerified -or
        $check.initAuthorized -or $check.startupAuthorized -or $check.roleActivationAuthorized) { throw 'BASELINE_SCOPE' }
}

function Assert-ProtectedBoundary {
    $path = Join-Path $repo $bindingSource
    Assert-Hash $path $ownerManifest.SourceFiles[$bindingSource]
    $actual = & $path -Mode VerifyProtection | ConvertFrom-Json -AsHashtable
    Assert-SameNames @($actual.Keys) $protectionFields
    foreach ($name in $protectionFields) {
        if ($actual[$name] -cne $ownerManifest.ProtectedBoundary[$name]) { throw 'PROTECTED_BOUNDARY_CHANGED' }
    }
    if ($actual.StoppedClustersVerified -ne 2 -or $actual.PriorEvidenceVerified -ne 9) {
        throw 'PROTECTED_BOUNDARY_SCOPE'
    }
}

function Assert-JavaOffline {
    $offline = @(& $java '-cp' (Join-Path $PSScriptRoot 'lib/*') (Join-Path $PSScriptRoot $javaName) 'Verify' $baseline 2>$null)
    if ($LASTEXITCODE -ne 0 -or $offline.Count -ne 1 -or
        $offline[0] -cne 'PROTECTIVE_V25_BASELINE_55445_JAVA_OFFLINE_VERIFIED') { throw 'JAVA_OFFLINE_REJECTED' }
}

function Assert-InteractiveOwner {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $process = [Diagnostics.Process]::GetCurrentProcess()
    try {
        if ($identity.User.Value -cne $ownerManifest.OwnerSid -or
            [Security.Principal.WindowsPrincipal]::new($identity).IsInRole(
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
    $ownerManifest = Read-VerifiedOwnerPacket
    $stage = 'BASELINE_SEAL_AND_FRESH_TARGET'
    Assert-BaselineInputs $ownerManifest
    $stage = 'PROTECTED_BOUNDARY'
    Assert-ProtectedBoundary
    $stage = 'JAVA_OFFLINE_VERIFY'
    Assert-JavaOffline
    if ($Mode -ceq 'Verify') {
        [pscustomobject]@{
            Outcome = 'OFFLINE_V25_OWNER_INVOCATION_VERIFIED'; Mode = $Mode
            ManifestSHA256 = $ManifestSHA256.ToUpperInvariant(); BaselineManifestSHA256 = $baselineDigest
            Port = 55445; Database = $ownerManifest.Database; Owner = $ownerManifest.Owner; Runtime = $ownerManifest.Runtime
            RuntimeInitiallyNoLogin = $true; RuntimeInitialDatabasePrivilege = 'CONNECT'
            HbaVerified = $true; FreshTargetVerified = $true; RolePlanVerified = $true; MigrationCount = 11
            ProtectedBoundaryVerified = $true; ProtectedEvidenceCount = $ownerManifest.ProtectedBoundary.PriorEvidenceVerified
            InitializationAttempts = 0; StartupAttempts = 0; ExecutionClaimed = $false
            EffectiveDatabaseRolesVerified = $false; InitAuthorized = $false; StartupAuthorized = $false
            RoleActivationAuthorized = $false; RoutineCommissioningAuthorized = $false
        } | ConvertTo-Json -Compress
        exit 0
    }

    $stage = 'OWNER_CONSOLE'
    Assert-InteractiveOwner
    $stage = 'OWNER_CONFIRMATION'
    if ((Read-Host 'Type CONFIRM 55445 V25 BASELINE to authorize one initialization and startup') -cne
        'CONFIRM 55445 V25 BASELINE') { throw 'OWNER_CONFIRMATION_REQUIRED' }
    $stage = 'PRECLAIM'
    $ownerManifest = Read-VerifiedOwnerPacket
    Assert-InteractiveOwner
    Assert-BaselineInputs $ownerManifest
    Assert-ProtectedBoundary
    Assert-JavaOffline

    $stage = 'NATIVE_OWNER'
    . (Join-Path $PSScriptRoot $nativeName)
    $nativeArguments = @{
        OwnerRoot = $PSScriptRoot; BaselineRoot = $baseline; ManifestSHA256 = $ManifestSHA256.ToUpperInvariant()
        JavaPath = $java; ProtectionCheck = (Get-Command Assert-ProtectedBoundary -CommandType Function).ScriptBlock
    }
    if ((Invoke-ProtectiveV25BaselineNative55445 @nativeArguments) -eq 0) { exit 0 }
    exit 2
} catch {
    $code = 'OWNER_INVOCATION_UNVERIFIED'
    $fixedCodes = @('OWNER_PACKET_ALREADY_USED', 'MANIFEST_HASH_MISMATCH', 'HASH_MISMATCH', 'EXACT_INVENTORY_MISMATCH',
        'NON_ELEVATED_OWNER_CONSOLE_REQUIRED', 'OWNER_CONFIRMATION_REQUIRED', 'PROTECTED_BOUNDARY_CHANGED',
        'JAVA_OFFLINE_REJECTED')
    $message = $_.Exception.Message
    if ($message -cin $fixedCodes) { $code = $message }
    if ($code -ceq 'OWNER_PACKET_ALREADY_USED') { $stage = 'CLAIM' }
    [Console]::WriteLine("PROTECTIVE_V25_BASELINE_55445_LAUNCHER_ERROR Stage=$stage Code=$code")
    exit 2
}
