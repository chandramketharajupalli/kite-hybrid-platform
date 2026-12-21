#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[0-9A-Fa-f]{64}$')][string] $ManifestSHA256,
    [ValidateSet('Verify', 'Execute', IgnoreCase = $false)][string] $Mode = 'Verify'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$targetRoot = [IO.Path]::GetDirectoryName($PSScriptRoot)
$repo = [IO.Path]::GetDirectoryName($targetRoot)
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
$java = Join-Path $javaHome 'bin/java.exe'
$bindingHelper = 'scripts/provisioning/eod-ownership-v27-grants/EodOwnershipV27GrantBinding55446.ps1'
$r2Helper = 'scripts/provisioning/eod-ownership-v27-grants/EodOwnershipV27GrantR2Binding55446.ps1'
$provisioner = 'apps/trading-core/src/main/java/com/kitehybrid/platform/operator/infrastructure/PostgresEodOwnershipGrantProvisioner.java'
$javaName = 'EodOwnershipV27GrantOwner55446.java'
$nativeName = 'Invoke-EodOwnershipV27GrantNative55446.ps1'
$jarNames = @('flyway-core-11.7.2.jar','flyway-database-postgresql-11.7.2.jar','postgresql-42.7.11.jar',
    'jackson-annotations-2.21.jar','jackson-core-2.21.4.jar','jackson-databind-2.21.4.jar',
    'jackson-dataformat-toml-2.21.4.jar','jackson-datatype-jsr310-2.21.4.jar','slf4j-api-2.0.18.jar',
    'eod-ownership-v27-grants.jar')
$packetName = [IO.Path]::GetFileName($PSScriptRoot)
$r2 = $packetName -cmatch '^v27-g2(?:-test-[0-9a-f]{32})?$'
$entryName = if ($r2) { 'G.ps1' } else { 'Launch.ps1' }
$format = if ($r2) { 'EodOwnershipV27GrantR2OwnerBinding/v1' } else { 'EodOwnershipV27GrantOwnerBinding/v1' }
$prefix = if ($r2) { 'EOD_OWNERSHIP_V27_GRANT_R2_55446' } else { 'EOD_OWNERSHIP_V27_GRANT_55446' }

if ($r2 -and $Mode -ceq 'Execute') { Write-Host "${prefix}_ENTRY_BEGIN Mode=Execute SHA256=$($ManifestSHA256.ToUpperInvariant())" }

function Assert-EntryFile([string] $Path, [string] $Expected) {
    if ($Path -cnotmatch '^[A-Za-z]:[\\/]' -or $Expected -cnotmatch '^[A-F0-9]{64}$') { throw 'OWNER_ENTRY_PATH_OR_HASH' }
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer) { throw 'OWNER_ENTRY_PATH_KIND' }
    while ($item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'OWNER_ENTRY_REPARSE_PATH' }
        $item = if ($item -is [IO.FileInfo]) { $item.Directory } else { $item.Parent }
    }
    if ((Get-FileHash -LiteralPath $Path).Hash -cne $Expected) { throw 'OWNER_ENTRY_HASH_MISMATCH' }
}

function Read-VerifiedGrantPacket {
    if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or [IO.Path]::GetFileName($targetRoot) -cne 'target' -or
        (!$r2 -and $packetName -cnotmatch '^eod-ownership-v27-grant-owner-55446-[a-z0-9]+(?:-[a-z0-9]+)*$') -or
        [IO.Path]::GetFileName($PSCommandPath) -cne $entryName) { throw 'OWNER_PACKET_SCOPE' }
    $manifestPath = Join-Path $PSScriptRoot 'manifest.json'
    Assert-EntryFile $manifestPath $ManifestSHA256.ToUpperInvariant()
    if ((Test-Path -LiteralPath (Join-Path $PSScriptRoot 'execution.claim.json')) -or
        (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'execution'))) { throw 'OWNER_PACKET_ALREADY_USED' }
    $manifest = Get-Content -Raw -LiteralPath $manifestPath | ConvertFrom-Json -AsHashtable -Depth 18
    if ($manifest.Format -cne $format -or $manifest.PacketName -cne $packetName -or
        $manifest.Port -ne 55446 -or $manifest.Database -cne 'eod_ownership_v27_baseline' -or
        $manifest.Owner -cne 'eod_ownership_v27_owner' -or $manifest.Producer -cne 'eod_ownership_v27_producer' -or
        $manifest.Reader -cne 'eod_ownership_v27_reader' -or $manifest.OwnerSid -cnotmatch '^S-1-(?:[0-9]+-)*[0-9]+$') {
        throw 'OWNER_MANIFEST_SCOPE'
    }
    foreach ($flag in @('ProducerDormant','ReaderDormant')) {
        if ($manifest[$flag] -isnot [bool] -or !$manifest[$flag]) { throw 'OWNER_ROLE_SCOPE' }
    }
    foreach ($flag in @('StartupAuthorized','RoleActivationAuthorized')) {
        if ($manifest[$flag] -isnot [bool] -or $manifest[$flag]) { throw 'OWNER_AUTHORIZATION_SCOPE' }
    }
    $members = @($entryName, $nativeName, $javaName) + @($jarNames | ForEach-Object { 'lib/' + $_ })
    $sources = @($bindingHelper, $provisioner)
    if ($r2) {
        $members += 'handoff-no-match.json'
        $sources += $r2Helper
    }
    if (@($manifest.Files.Keys).Count -ne $members.Count -or
        @(Compare-Object -CaseSensitive $members @($manifest.Files.Keys)).Count -or
        @($manifest.SourceFiles.Keys).Count -ne $sources.Count -or
        @(Compare-Object -CaseSensitive $sources @($manifest.SourceFiles.Keys)).Count -or
        $manifest.ProvisionerSourceSHA256 -cne $manifest.SourceFiles[$provisioner]) { throw 'OWNER_MANIFEST_INVENTORY' }
    foreach ($name in $members) { Assert-EntryFile (Join-Path $PSScriptRoot $name) $manifest.Files[$name] }
    foreach ($name in $sources) { Assert-EntryFile (Join-Path $repo $name) $manifest.SourceFiles[$name] }
    return $manifest
}

function Assert-OwnerEnvironment([System.Collections.IDictionary] $Manifest) {
    $entries = @('manifest.json',$entryName,$nativeName,$javaName,'lib')
    if ($r2) { $entries += 'handoff-no-match.json' }
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath $PSScriptRoot -Force -Name) $entries
    Assert-V27GrantNames @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'lib') -Force -Name) $jarNames
    $process = [Diagnostics.Process]::GetCurrentProcess()
    try { $shell = $process.MainModule.FileName }
    finally { $process.Dispose() }
    if ($shell -ine $Manifest.PowerShellPath) { throw 'POWERSHELL_IMAGE_SCOPE' }
    Assert-V27GrantHash $shell $Manifest.PowerShellSHA256
    Assert-V27GrantNames @($Manifest.JavaFiles.Keys) @('bin/java.exe','bin/server/jvm.dll','lib/modules')
    foreach ($name in $Manifest.JavaFiles.Keys) { Assert-V27GrantHash (Join-Path $javaHome $name) $Manifest.JavaFiles[$name] }
    foreach ($name in @('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','CLASSPATH','JDK_JAVAC_OPTIONS')) {
        if ([Environment]::GetEnvironmentVariable($name)) { throw 'JAVA_ENVIRONMENT_OVERRIDE' }
    }
}

function Assert-JavaOffline([string] $BaselinePath) {
    $offline = @(& $java '-cp' (Join-Path $PSScriptRoot 'lib/*') (Join-Path $PSScriptRoot $javaName) 'Verify' $BaselinePath $PSScriptRoot 2>$null)
    if ($LASTEXITCODE -ne 0 -or $offline.Count -ne 1 -or
        $offline[0] -cne 'EOD_OWNERSHIP_V27_GRANT_55446_JAVA_OFFLINE_VERIFIED') { throw 'JAVA_OFFLINE_REJECTED' }
}

function Assert-ProtectedBoundary {
    Assert-EodOwnershipV27GrantProtected55446 $targetRoot $boundBaseline.OwnerManifest
}

function Assert-InteractiveOwner([System.Collections.IDictionary] $Manifest) {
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
    $ownerManifest = Read-VerifiedGrantPacket
    . (Join-Path $repo $bindingHelper)
    if ($r2) { . (Join-Path $repo $r2Helper) }
    Assert-OwnerEnvironment $ownerManifest
    $paths = Get-EodOwnershipV27GrantPaths55446 $targetRoot
    $stage = 'BASELINE_RECEIPTS'
    Assert-EodOwnershipV27GrantManifest55446 $ownerManifest
    $boundBaseline = Read-EodOwnershipV27GrantBaseline55446 $targetRoot
    if ($boundBaseline.OwnerManifest.OwnerSid -cne $ownerManifest.OwnerSid) { throw 'BOUND_OWNER_CONSOLE_SCOPE' }
    if ($r2) {
        $stage = 'ORIGINAL_HANDOFF_EVIDENCE'
        Assert-EodOwnershipV27GrantR2Evidence55446 $targetRoot $PSScriptRoot $ownerManifest
    }
    $stage = 'PROTECTED_STOPPED_BOUNDARY'
    Assert-ProtectedBoundary
    Assert-EodOwnershipV27GrantStopped55446 $targetRoot $boundBaseline.Manifest
    $stage = 'JAVA_OFFLINE_VERIFY'
    Assert-JavaOffline $paths.Baseline
    if ($Mode -ceq 'Verify') {
        $result = [ordered]@{
            Outcome = if ($r2) { 'OFFLINE_V27_GRANT_R2_OWNER_VERIFIED' } else { 'OFFLINE_V27_GRANT_OWNER_VERIFIED' }
            Mode = $Mode; Port = 55446
            ManifestSHA256 = $ManifestSHA256.ToUpperInvariant(); BaselineManifestSHA256 = $ownerManifest.BaselineManifestSHA256
            BaselineOwnerManifestSHA256 = $ownerManifest.BaselineOwnerManifestSHA256
            PriorBeginSHA256 = $ownerManifest.PriorBeginSHA256; PriorExitSHA256 = $ownerManifest.PriorExitSHA256
            Database = $ownerManifest.Database; Owner = $ownerManifest.Owner; Producer = $ownerManifest.Producer
            Reader = $ownerManifest.Reader; ProducerDormant = $true; ReaderDormant = $true; MigrationCount = 11
            ProducerApprovalPrivileges = @('SELECT','INSERT'); ReaderApprovalPrivileges = @('SELECT')
            GrantScopeVerifiedOffline = $true; EffectiveGrantsVerified = $false
            StoppedTargetVerified = $true; ProtectedBoundaryVerified = $true; StartupAttempts = 0
            ExecutionClaimed = $false; StartupAuthorized = $false; RoleActivationAuthorized = $false
        }
        if ($r2) {
            $result.OriginalGrantPacketName = $ownerManifest.OriginalGrantPacketName
            $result.OriginalGrantManifestSHA256 = $ownerManifest.OriginalGrantManifestSHA256
            $result.NoMatchEvidenceSHA256 = $ownerManifest.NoMatchEvidenceSHA256
            $result.NoMatchEvidenceVerified = $true
        }
        $result | ConvertTo-Json -Compress
        exit 0
    }

    $stage = 'OWNER_CONSOLE'
    Assert-InteractiveOwner $ownerManifest
    $stage = 'OWNER_CONFIRMATION'
    $confirmation = if ($r2) { 'CONFIRM 55446 V27 R2 DORMANT GRANTS' } else { 'CONFIRM 55446 V27 DORMANT GRANTS' }
    if ((Read-Host "Type $confirmation to authorize one startup") -cne $confirmation) { throw 'OWNER_CONFIRMATION_REQUIRED' }
    $stage = 'PRECLAIM'
    $ownerManifest = Read-VerifiedGrantPacket
    Assert-OwnerEnvironment $ownerManifest
    Assert-InteractiveOwner $ownerManifest
    Assert-EodOwnershipV27GrantManifest55446 $ownerManifest
    if ($r2) { Assert-EodOwnershipV27GrantR2Evidence55446 $targetRoot $PSScriptRoot $ownerManifest }
    $boundBaseline = Read-EodOwnershipV27GrantBaseline55446 $targetRoot
    Assert-ProtectedBoundary
    Assert-EodOwnershipV27GrantStopped55446 $targetRoot $boundBaseline.Manifest
    Assert-JavaOffline $paths.Baseline

    $stage = 'NATIVE_OWNER'
    . (Join-Path $PSScriptRoot $nativeName)
    $nativeArguments = @{
        OwnerRoot = $PSScriptRoot; BaselineRoot = $paths.Baseline; ManifestSHA256 = $ManifestSHA256.ToUpperInvariant()
        JavaPath = $java; ProtectionCheck = (Get-Command Assert-ProtectedBoundary -CommandType Function).ScriptBlock
    }
    if ((Invoke-EodOwnershipV27GrantNative55446 @nativeArguments) -eq 0) { exit 0 }
    exit 2
} catch {
    $code = 'OWNER_INVOCATION_UNVERIFIED'
    $fixed = @('OWNER_PACKET_ALREADY_USED','OWNER_ENTRY_HASH_MISMATCH','OWNER_MANIFEST_SCOPE','OWNER_ROLE_SCOPE',
        'OWNER_AUTHORIZATION_SCOPE','BOUND_BASELINE_SCOPE','BOUND_BASELINE_PIN_SCOPE','HASH_MISMATCH',
        'JSON_HASH_MISMATCH','EXACT_INVENTORY_MISMATCH','NON_ELEVATED_OWNER_CONSOLE_REQUIRED',
        'OWNER_CONFIRMATION_REQUIRED','JAVA_OFFLINE_REJECTED')
    if ($_.Exception.Message -cin $fixed) { $code = $_.Exception.Message }
    if ($code -ceq 'OWNER_PACKET_ALREADY_USED') { $stage = 'CLAIM' }
    [Console]::WriteLine("${prefix}_LAUNCHER_ERROR Stage=$stage Code=$code")
    exit 2
}
