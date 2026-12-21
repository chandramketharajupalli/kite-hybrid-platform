#Requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string] $PacketDirectory)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$source = Join-Path $PSScriptRoot 'eod-ownership-v27-grants'
$destination = [IO.Path]::GetFullPath($PacketDirectory, $repo)
$name = [IO.Path]::GetFileName($destination)
$bindingHelper = 'scripts/provisioning/eod-ownership-v27-grants/EodOwnershipV27GrantBinding55446.ps1'
$r2Helper = 'scripts/provisioning/eod-ownership-v27-grants/EodOwnershipV27GrantR2Binding55446.ps1'
. (Join-Path $repo $bindingHelper)
. (Join-Path $repo $r2Helper)

Assert-V27GrantLocal $target $true
if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or
    [IO.Path]::GetDirectoryName($destination) -ine $target -or
    $name -cnotmatch '^v27-g2(?:-test-[0-9a-f]{32})?$' -or
    (Test-Path -LiteralPath $destination)) { throw 'R2_GRANT_DESTINATION_REJECTED' }

$original = Read-EodOwnershipV27GrantR2Original55446 $target
$originalRoot = Join-Path $target $original.PacketName
$paths = Get-EodOwnershipV27GrantPaths55446 $target
$prior = Read-EodOwnershipV27GrantBaseline55446 $target
Assert-EodOwnershipV27GrantProtected55446 $target $prior.OwnerManifest
Assert-EodOwnershipV27GrantStopped55446 $target $prior.Manifest
if ($original.OwnerSid -cne $prior.OwnerManifest.OwnerSid) { throw 'R2_GRANT_OWNER_SID' }

$process = [Diagnostics.Process]::GetCurrentProcess()
try { $shellPath = $process.MainModule.FileName }
finally { $process.Dispose() }
Assert-V27GrantHash $shellPath $original.PowerShellSHA256
foreach ($variable in @('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','CLASSPATH','JDK_JAVAC_OPTIONS')) {
    if ([Environment]::GetEnvironmentVariable($variable)) { throw 'R2_GRANT_JAVA_ENVIRONMENT_OVERRIDE' }
}
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
$java = Join-Path $javaHome 'bin/java.exe'
Assert-V27GrantNames @($original.JavaFiles.Keys) @('bin/java.exe','bin/server/jvm.dll','lib/modules')
foreach ($file in $original.JavaFiles.Keys) { Assert-V27GrantHash (Join-Path $javaHome $file) $original.JavaFiles[$file] }

$nativeName = 'Invoke-EodOwnershipV27GrantNative55446.ps1'
$javaName = 'EodOwnershipV27GrantOwner55446.java'
$jarMembers = @($original.Files.Keys | Where-Object { $_ -clike 'lib/*' })
if ($jarMembers.Count -ne 10) { throw 'R2_GRANT_LIBRARY_SCOPE' }
$stage = Join-Path $target ('v27-g2-stage-' + [Guid]::NewGuid().ToString('N'))
if (Test-Path -LiteralPath $stage) { throw 'R2_GRANT_STAGING_EXISTS' }
try {
    $lib = Join-Path $stage 'lib'
    [void][IO.Directory]::CreateDirectory($lib)
    Assert-V27GrantLocal $lib $true
    $files = [ordered]@{}
    foreach ($member in @($javaName) + $jarMembers) {
        $file = Join-Path $originalRoot $member
        Assert-V27GrantHash $file $original.Files[$member]
        [IO.File]::Copy($file, (Join-Path $stage $member))
        $files[$member] = $original.Files[$member]
    }
    $entrySources = [ordered]@{ 'G.ps1' = 'Launch-EodOwnershipV27GrantOwner55446.ps1'; $nativeName = $nativeName }
    foreach ($member in $entrySources.Keys) {
        $file = Join-Path $source $entrySources[$member]
        Assert-V27GrantLocal $file
        $files[$member] = (Get-FileHash -LiteralPath $file).Hash
        [IO.File]::Copy($file, (Join-Path $stage $member))
    }
    $evidence = Join-Path $stage 'handoff-no-match.json'
    [IO.File]::WriteAllBytes($evidence, (Get-EodOwnershipV27GrantR2EvidenceBytes55446))
    $files['handoff-no-match.json'] = (Get-FileHash -LiteralPath $evidence).Hash
    foreach ($member in $files.Keys) { Assert-V27GrantHash (Join-Path $stage $member) $files[$member] }

    $offline = @(& $java '-cp' (Join-Path $lib '*') (Join-Path $stage $javaName) 'Verify' $paths.Baseline $stage 2>$null)
    if ($LASTEXITCODE -ne 0 -or $offline.Count -ne 1 -or
        $offline[0] -cne 'EOD_OWNERSHIP_V27_GRANT_55446_JAVA_OFFLINE_VERIFIED') { throw 'R2_GRANT_JAVA_OFFLINE_REJECTED' }

    $manifest = [ordered]@{}
    foreach ($field in $original.Keys) { $manifest[$field] = $original[$field] }
    $manifest.Format = 'EodOwnershipV27GrantR2OwnerBinding/v1'
    $manifest.PacketName = $name
    $manifest.PowerShellPath = $shellPath
    $manifest.Files = $files
    $manifest.SourceFiles = [ordered]@{}
    foreach ($field in $original.SourceFiles.Keys) { $manifest.SourceFiles[$field] = $original.SourceFiles[$field] }
    $manifest.SourceFiles[$r2Helper] = (Get-FileHash -LiteralPath (Join-Path $repo $r2Helper)).Hash
    $manifest.OriginalGrantPacketName = $original.PacketName
    $manifest.OriginalGrantManifestSHA256 = 'EAB2B1B648908E2C711EBD8EDABD5B5E58BE23C07F54A1B23E2D75A445C02A4E'
    $manifest.NoMatchEvidenceSHA256 = $files['handoff-no-match.json']
    Assert-EodOwnershipV27GrantR2Evidence55446 $target $stage $manifest
    Assert-EodOwnershipV27GrantProtected55446 $target $prior.OwnerManifest
    Assert-EodOwnershipV27GrantStopped55446 $target $prior.Manifest

    $path = Join-Path $stage 'manifest.json'
    $bytes = [Text.UTF8Encoding]::new($false, $true).GetBytes(($manifest | ConvertTo-Json -Compress -Depth 16) + "`n")
    [IO.File]::WriteAllBytes($path, $bytes)
    $seal = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    Assert-V27GrantHash $path $seal
    [IO.Directory]::Move($stage, $destination)
} finally {
    if (Test-Path -LiteralPath $stage -PathType Container) {
        Assert-V27GrantLocal $stage $true
        $resolved = (Resolve-Path -LiteralPath $stage).Path
        if ($resolved -ine $stage -or [IO.Path]::GetDirectoryName($resolved) -ine $target -or
            [IO.Path]::GetFileName($resolved) -cnotmatch '^v27-g2-stage-[0-9a-f]{32}$' -or
            @(Get-ChildItem -LiteralPath $resolved -Force -Recurse -Attributes ReparsePoint).Count) {
            throw 'R2_GRANT_STAGING_CLEANUP_SCOPE'
        }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}

[pscustomobject]@{
    Outcome = 'V27_GRANT_R2_OWNER_BINDING_PREPARED_OFFLINE'; PacketDirectory = $destination; Entry = 'G.ps1'
    ManifestSHA256 = $seal; BaselineManifestSHA256 = $manifest.BaselineManifestSHA256
    BaselineOwnerManifestSHA256 = $manifest.BaselineOwnerManifestSHA256
    PriorBeginSHA256 = $manifest.PriorBeginSHA256; PriorExitSHA256 = $manifest.PriorExitSHA256
    OriginalGrantPacketName = $manifest.OriginalGrantPacketName; OriginalGrantManifestSHA256 = $manifest.OriginalGrantManifestSHA256
    NoMatchEvidenceSHA256 = $manifest.NoMatchEvidenceSHA256; NoMatchEvidenceVerified = $true
    Port = 55446; Members = $files.Count; Database = $manifest.Database; Owner = $manifest.Owner
    Producer = $manifest.Producer; Reader = $manifest.Reader; ProducerDormant = $true; ReaderDormant = $true
    GrantScopeVerifiedOffline = $true; EffectiveGrantsVerified = $false; StartupAttempts = 0
    ExecutionClaimed = $false; StartupAuthorized = $false; RoleActivationAuthorized = $false
} | ConvertTo-Json -Compress
