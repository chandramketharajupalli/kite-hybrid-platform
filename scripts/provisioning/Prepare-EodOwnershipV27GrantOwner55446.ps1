#Requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string] $PacketDirectory)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$destination = [IO.Path]::GetFullPath($PacketDirectory, $repo)
$packetName = [IO.Path]::GetFileName($destination)
$source = Join-Path $PSScriptRoot 'eod-ownership-v27-grants'
$bindingHelper = 'scripts/provisioning/eod-ownership-v27-grants/EodOwnershipV27GrantBinding55446.ps1'
. (Join-Path $repo $bindingHelper)

$binding = Get-EodOwnershipV27GrantBinding55446
$paths = Get-EodOwnershipV27GrantPaths55446 $target
$javaName = 'EodOwnershipV27GrantOwner55446.java'
$nativeName = 'Invoke-EodOwnershipV27GrantNative55446.ps1'
$provisionerName = 'PostgresEodOwnershipGrantProvisioner'
$provisioner = Join-Path $repo $paths.Provisioner
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
$java = Join-Path $javaHome 'bin/java.exe'
$javac = Join-Path $javaHome 'bin/javac.exe'
$jar = Join-Path $javaHome 'bin/jar.exe'
$utf8 = [Text.UTF8Encoding]::new($false, $true)

function Copy-GrantInput([string] $From, [string] $To, [string] $Pin) {
    Assert-V27GrantHash $From $Pin
    [IO.File]::Copy($From, $To)
    Assert-V27GrantHash $To $Pin
}

Assert-V27GrantLocal $target $true
if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or
    [IO.Path]::GetDirectoryName($destination) -ine $target -or
    $packetName -cnotmatch '^eod-ownership-v27-grant-owner-55446-[a-z0-9]+(?:-[a-z0-9]+)*$' -or
    (Test-Path -LiteralPath $destination)) { throw 'V27_GRANT_DESTINATION_REJECTED' }
$prior = Read-EodOwnershipV27GrantBaseline55446 $target
Assert-EodOwnershipV27GrantProtected55446 $target $prior.OwnerManifest
Assert-EodOwnershipV27GrantStopped55446 $target $prior.Manifest

$process = [Diagnostics.Process]::GetCurrentProcess()
try { $shellPath = $process.MainModule.FileName }
finally { $process.Dispose() }
Assert-V27GrantHash $shellPath $prior.OwnerManifest.PowerShellSHA256
foreach ($name in @('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','CLASSPATH','JDK_JAVAC_OPTIONS')) {
    if ([Environment]::GetEnvironmentVariable($name)) { throw 'V27_GRANT_JAVA_ENVIRONMENT_OVERRIDE' }
}
$javaPins = $prior.OwnerManifest.JavaFiles
Assert-V27GrantNames @($javaPins.Keys) @('bin/java.exe','bin/server/jvm.dll','lib/modules')
foreach ($name in $javaPins.Keys) { Assert-V27GrantHash (Join-Path $javaHome $name) $javaPins[$name] }
Assert-V27GrantHash $javac 'E4CE093A11FD6DE2A9EA159A3FBC210855218304D51FE4E0C071D87E36854F36'
Assert-V27GrantHash $jar '61E6EAB1460C150CFC712BFA433B3A0941A111516B9AD43028DBBF0AA5F361D8'
Assert-V27GrantLocal $provisioner
$provisionerDigest = (Get-FileHash -LiteralPath $provisioner).Hash
$sourceNames = [ordered]@{
    'Launch.ps1' = 'Launch-EodOwnershipV27GrantOwner55446.ps1'
    $nativeName = $nativeName
    $javaName = $javaName
}
$jarMembers = @($prior.OwnerManifest.Files.Keys | Where-Object { $_ -clike 'lib/*' })
if ($jarMembers.Count -ne 9) { throw 'V27_GRANT_LIBRARY_SCOPE' }

$stage = Join-Path $target ('eod-ownership-v27-grant-stage-' + [Guid]::NewGuid().ToString('N'))
if (Test-Path -LiteralPath $stage) { throw 'V27_GRANT_STAGING_EXISTS' }
try {
    $payload = Join-Path $stage 'payload'
    $lib = Join-Path $payload 'lib'
    $classes = Join-Path $stage 'classes'
    foreach ($directory in @($lib, $classes)) {
        [void][IO.Directory]::CreateDirectory($directory)
        Assert-V27GrantLocal $directory $true
    }
    $files = [ordered]@{}
    foreach ($name in $sourceNames.Keys) {
        $path = Join-Path $source $sourceNames[$name]
        Assert-V27GrantLocal $path
        $files[$name] = (Get-FileHash -LiteralPath $path).Hash
        Copy-GrantInput $path (Join-Path $payload $name) $files[$name]
    }
    foreach ($member in $jarMembers) {
        if ($member -cnotmatch '^lib/[a-zA-Z0-9_.-]+\.jar$') { throw 'V27_GRANT_LIBRARY_SCOPE' }
        Copy-GrantInput (Join-Path $paths.BaselineOwner $member) (Join-Path $payload $member) $prior.OwnerManifest.Files[$member]
        $files[$member] = $prior.OwnerManifest.Files[$member]
    }
    $javaInput = Join-Path $stage "$provisionerName.java"
    Copy-GrantInput $provisioner $javaInput $provisionerDigest
    & $javac --release 21 -encoding UTF-8 -proc:none -implicit:none -d $classes $javaInput
    if ($LASTEXITCODE -ne 0) { throw 'V27_GRANT_PROVISIONER_COMPILE_FAILED' }
    $compiledMember = 'lib/eod-ownership-v27-grants.jar'
    $compiled = Join-Path $payload $compiledMember
    & $jar --create --file $compiled --no-manifest -C $classes .
    if ($LASTEXITCODE -ne 0) { throw 'V27_GRANT_PROVISIONER_JAR_FAILED' }
    $archive = [IO.Compression.ZipFile]::OpenRead($compiled)
    try {
        $package = 'com/kitehybrid/platform/operator/infrastructure/'
        Assert-V27GrantNames @($archive.Entries | Where-Object Name | Select-Object -ExpandProperty FullName) @(
            ($package + $provisionerName + '.class'), ($package + $provisionerName + '$Table.class'),
            ($package + $provisionerName + '$Scope.class'))
    } finally { $archive.Dispose() }
    $files[$compiledMember] = (Get-FileHash -LiteralPath $compiled).Hash
    $offline = @(& $java '-cp' (Join-Path $lib '*') (Join-Path $payload $javaName) 'Verify' $paths.Baseline $payload 2>$null)
    if ($LASTEXITCODE -ne 0 -or $offline.Count -ne 1 -or
        $offline[0] -cne 'EOD_OWNERSHIP_V27_GRANT_55446_JAVA_OFFLINE_VERIFIED') { throw 'V27_GRANT_JAVA_OFFLINE_REJECTED' }
    foreach ($name in $files.Keys) { Assert-V27GrantHash (Join-Path $payload $name) $files[$name] }
    Assert-EodOwnershipV27GrantProtected55446 $target $prior.OwnerManifest
    Assert-EodOwnershipV27GrantStopped55446 $target $prior.Manifest
    $sourceFiles = [ordered]@{}
    foreach ($name in @($bindingHelper, $paths.Provisioner)) {
        $sourceFiles[$name] = (Get-FileHash -LiteralPath (Join-Path $repo $name)).Hash
    }
    if ($sourceFiles[$paths.Provisioner] -cne $provisionerDigest) { throw 'V27_GRANT_PROVISIONER_SOURCE_CHANGED' }
    $manifest = [ordered]@{
        Format = 'EodOwnershipV27GrantOwnerBinding/v1'; PacketName = $packetName
        BaselinePacketName = $binding.BaselinePacketName; BaselineOwnerPacketName = $binding.BaselineOwnerPacketName
        BaselineManifestSHA256 = $binding.BaselineManifestSHA256; BaselineOwnerManifestSHA256 = $binding.BaselineOwnerManifestSHA256
        PriorBeginSHA256 = $binding.PriorBeginSHA256; PriorExitSHA256 = $binding.PriorExitSHA256
        BaselineReceiptPins = $binding.Receipts; ReadbackSQLSHA256 = $binding.ReadbackSQLSHA256
        TargetSystemIdentifier = $binding.TargetSystemIdentifier; StoppedControlSHA256 = $binding.StoppedControlSHA256
        StoppedConfigFiles = $binding.StoppedConfigFiles
        Port = 55446; Database = $prior.Target.database; Owner = $prior.Target.owner
        Producer = $prior.Target.producer; Reader = $prior.Target.reader
        ProducerDormant = $true; ReaderDormant = $true; StartupAuthorized = $false; RoleActivationAuthorized = $false
        PowerShellPath = $shellPath; PowerShellSHA256 = $prior.OwnerManifest.PowerShellSHA256
        OwnerSid = $prior.OwnerManifest.OwnerSid; JavaFiles = $javaPins
        ProvisionerSourceSHA256 = $provisionerDigest; SourceFiles = $sourceFiles; Files = $files
    }
    $manifestPath = Join-Path $payload 'manifest.json'
    $bytes = $utf8.GetBytes(($manifest | ConvertTo-Json -Depth 16 -Compress) + "`n")
    [IO.File]::WriteAllBytes($manifestPath, $bytes)
    $seal = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    Assert-V27GrantHash $manifestPath $seal
    [IO.Directory]::Move($payload, $destination)
} finally {
    if (Test-Path -LiteralPath $stage -PathType Container) {
        Assert-V27GrantLocal $stage $true
        $resolved = (Resolve-Path -LiteralPath $stage).Path
        if ($resolved -ine $stage -or [IO.Path]::GetDirectoryName($resolved) -ine $target -or
            [IO.Path]::GetFileName($resolved) -cnotmatch '^eod-ownership-v27-grant-stage-[0-9a-f]{32}$' -or
            @(Get-ChildItem -LiteralPath $resolved -Force -Recurse -Attributes ReparsePoint).Count) {
            throw 'V27_GRANT_STAGING_CLEANUP_SCOPE'
        }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}

[pscustomobject]@{
    Outcome = 'V27_GRANT_OWNER_BINDING_PREPARED_OFFLINE'; PacketDirectory = $destination
    ManifestSHA256 = $seal; BaselineManifestSHA256 = $binding.BaselineManifestSHA256
    BaselineOwnerManifestSHA256 = $binding.BaselineOwnerManifestSHA256
    PriorBeginSHA256 = $binding.PriorBeginSHA256; PriorExitSHA256 = $binding.PriorExitSHA256
    Port = 55446; Members = $files.Count; Database = $prior.Target.database; Owner = $prior.Target.owner
    Producer = $prior.Target.producer; Reader = $prior.Target.reader; ProducerDormant = $true; ReaderDormant = $true
    GrantScopeVerifiedOffline = $true; EffectiveGrantsVerified = $false
    StartupAttempts = 0; ExecutionClaimed = $false; StartupAuthorized = $false; RoleActivationAuthorized = $false
} | ConvertTo-Json -Compress
