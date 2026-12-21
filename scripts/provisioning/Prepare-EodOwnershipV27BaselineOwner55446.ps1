#Requires -Version 7.2
[CmdletBinding()]
param(
    [ValidateSet('Prepare', 'VerifyProtection', IgnoreCase = $false)][string] $Mode = 'Prepare',
    [string] $PacketDirectory
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$targetRoot = Join-Path $repo 'target'
$baselineName = 'eod-ownership-v27-baseline-packet-55446-v1'
$baseline = Join-Path $targetRoot $baselineName
$baselineDigest = '36C4379B7B61DE8F0B1526A262A44F41DA71A823C4F49FE80210F8DDF2AB3FC3'
$verifier = 'scripts/provisioning/Prepare-EodOwnershipV27BaselinePacket.ps1'
$bindingSource = 'scripts/provisioning/Prepare-EodOwnershipV27BaselineOwner55446.ps1'
$protectionSource = 'scripts/provisioning/Prepare-ProtectiveV25BaselineOwner55445.ps1'
$source = Join-Path $PSScriptRoot 'eod-ownership-v27-baseline'
$javaName = 'EodOwnershipV27BaselineOwner55446.java'
$nativeName = 'Invoke-EodOwnershipV27BaselineNative55446.ps1'
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
$java = Join-Path $javaHome 'bin/java.exe'
$utf8 = [Text.UTF8Encoding]::new($false, $true)

function Assert-LocalPath([string] $Path, [bool] $Directory = $false) {
    if (![IO.Path]::IsPathFullyQualified($Path) -or [IO.Path]::GetPathRoot($Path) -cnotmatch '^[A-Za-z]:\\$') {
        throw 'V27_OWNER_LOCAL_PATH_REQUIRED'
    }
    $item = Get-Item -LiteralPath $Path -Force
    if (($item -is [IO.DirectoryInfo]) -ne $Directory) { throw 'V27_OWNER_PATH_KIND' }
    while ($null -ne $item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'V27_OWNER_REPARSE_PATH' }
        $item = if ($item -is [IO.DirectoryInfo]) { $item.Parent } else { $item.Directory }
    }
}

function Get-Digest([byte[]] $Bytes) {
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Bytes))
}

function Read-Bytes([string] $Path) {
    Assert-LocalPath $Path
    return ,([IO.File]::ReadAllBytes($Path))
}

function Assert-Hash([string] $Path, [string] $Hash) {
    Assert-LocalPath $Path
    if ((Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash -cne $Hash) { throw 'V27_OWNER_HASH_MISMATCH' }
}

function Get-ProtectedBoundary {
    # Use the existing 5432, 55443, 55444 and receipt protection check.
    & (Join-Path $repo $protectionSource) -Mode VerifyProtection | ConvertFrom-Json -AsHashtable
}
if ($PSVersionTable.PSEdition -cne 'Core' -or !$IsWindows) { throw 'V27_OWNER_POWERSHELL_SCOPE' }
Assert-LocalPath $targetRoot $true
if ($Mode -ceq 'VerifyProtection') {
    if ($PSBoundParameters.ContainsKey('PacketDirectory')) { throw 'V27_OWNER_PROTECTION_SCOPE' }
    Get-ProtectedBoundary | ConvertTo-Json -Compress
    return
}

if ([string]::IsNullOrWhiteSpace($PacketDirectory)) { throw 'V27_OWNER_DESTINATION_REQUIRED' }
$destination = [IO.Path]::GetFullPath($PacketDirectory, $repo)
$packetName = [IO.Path]::GetFileName($destination)
if ([IO.Path]::GetDirectoryName($destination) -ine $targetRoot -or
    $packetName -cnotmatch '^eod-ownership-v27-baseline-owner-55446-[a-z0-9]+(?:-[a-z0-9]+)*$' -or
    (Test-Path -LiteralPath $destination)) { throw 'V27_OWNER_DESTINATION_REJECTED' }

$baselineBytes = Read-Bytes (Join-Path $baseline 'manifest.json')
if ((Get-Digest $baselineBytes) -cne $baselineDigest) { throw 'V27_OWNER_BASELINE_SEAL' }
$baselineManifest = $utf8.GetString($baselineBytes) | ConvertFrom-Json -AsHashtable
Assert-Hash (Join-Path $repo $verifier) $baselineManifest.preparationScriptSHA256
$check = & (Join-Path $repo $verifier) -Mode Verify -PacketDirectory $baseline -ExpectedManifestSha256 $baselineDigest |
    ConvertFrom-Json -AsHashtable
if ($check.outcome -cne 'OFFLINE_V27_BASELINE_INPUTS_VERIFIED' -or $check.manifestSha256 -cne $baselineDigest -or
    $check.host -cne '127.0.0.1' -or $check.port -ne 55446 -or $check.database -cne 'eod_ownership_v27_baseline' -or
    $check.owner -cne 'eod_ownership_v27_owner' -or $check.producer -cne 'eod_ownership_v27_producer' -or
    $check.reader -cne 'eod_ownership_v27_reader' -or !$check.rolePlanVerified -or
    ($check.migrations -join ',') -cne '1,2,3,4,5,6,7,8,9,10,27' -or
    $check.clusterInitialized -or $check.effectiveDatabaseRolesVerified -or
    $check.initAuthorized -or $check.startupAuthorized -or $check.roleActivationAuthorized) { throw 'V27_OWNER_BASELINE_SCOPE' }

$protection = Get-ProtectedBoundary
$shell = [Diagnostics.Process]::GetCurrentProcess()
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
try {
    $shellPath = $shell.MainModule.FileName
    $ownerSid = $identity.User.Value
} finally {
    $identity.Dispose()
    $shell.Dispose()
}
$shellDigest = 'F2833E07A5A7D59153FFC63DB83BD6B62F6C63FFD8B5B5099A2FEADF6B605336'
Assert-Hash $shellPath $shellDigest
foreach ($name in @('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) {
    if ([Environment]::GetEnvironmentVariable($name)) { throw 'V27_OWNER_JAVA_ENVIRONMENT_OVERRIDE' }
}
$javaPins = [ordered]@{
    'bin/java.exe' = '5CABACD1CF1C303F0E0D06A7C2475B16F6C908EEE958AF5B8B4E5909C6500EF1'
    'bin/server/jvm.dll' = '578DD20464CDE6B6D0E65D891485075C242F1788816A573AE67FC3524CE8EB19'
    'lib/modules' = '6033B3C99C2BE48143ED6345BB2CDDA3E6B1FC32DC38F44E58EE135E3DD495D7'
}
foreach ($name in $javaPins.Keys) { Assert-Hash (Join-Path $javaHome $name) $javaPins[$name] }
$jarPins = [ordered]@{
    'org/flywaydb/flyway-core/11.7.2/flyway-core-11.7.2.jar' = 'FF01FAB3BCFD79E9345DF191ECF82CBE1F9F65A757266158BD691564B1C1282C'
    'org/flywaydb/flyway-database-postgresql/11.7.2/flyway-database-postgresql-11.7.2.jar' = '1D586E14EA772C75613DF2C27DDC20F5C065E8A32283815338611AF82E48F9A2'
    'org/postgresql/postgresql/42.7.11/postgresql-42.7.11.jar' = '1981B31D3993C58702783C1CDDF10A34E48C1F413D70FF1CB6DEF0A143484647'
    'com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar' = '53CA085F4A150F703F49E1AABD935BD03B43E1EA3D55D135438292AF22CEF56B'
    'com/fasterxml/jackson/core/jackson-core/2.21.4/jackson-core-2.21.4.jar' = '4B40A06396F239F8DE2DA57419ADDE6E94E5EDC18A2171D471EA05EEED4E5C2D'
    'com/fasterxml/jackson/core/jackson-databind/2.21.4/jackson-databind-2.21.4.jar' = '3888E9E69AB66FBACAACC9AEA0E9FFBF15368288E4ACA468B024DBA11C09FBF9'
    'com/fasterxml/jackson/dataformat/jackson-dataformat-toml/2.21.4/jackson-dataformat-toml-2.21.4.jar' = 'C22E9F650A45D5697116E9BEB85CB218792F03D19CF79134E692FE1A65F50CC6'
    'com/fasterxml/jackson/datatype/jackson-datatype-jsr310/2.21.4/jackson-datatype-jsr310-2.21.4.jar' = 'D1AC4B98B70304E56448423589FDE5E775B100889643AD1EAD62CC7811633684'
    'org/slf4j/slf4j-api/2.0.18/slf4j-api-2.0.18.jar' = '44508FD1576500688C790B190ACDD16FEC4F8C79A3E0B900AFD70503CF055F55'
}
$mavenCache = Join-Path ([Environment]::GetFolderPath('UserProfile')) '.m2/repository'
$sourceNames = [ordered]@{
    'Launch.ps1' = 'Launch-EodOwnershipV27BaselineOwner55446.ps1'
    $nativeName = $nativeName
    $javaName = $javaName
}
$payload = [ordered]@{}
$files = [ordered]@{}
foreach ($name in $sourceNames.Keys) {
    $payload[$name] = Read-Bytes (Join-Path $source $sourceNames[$name])
    $files[$name] = Get-Digest $payload[$name]
}
foreach ($relative in $jarPins.Keys) {
    $member = 'lib/' + (Split-Path -Leaf $relative)
    $payload[$member] = Read-Bytes (Join-Path $mavenCache $relative)
    $files[$member] = Get-Digest $payload[$member]
    if ($files[$member] -cne $jarPins[$relative]) { throw 'V27_OWNER_LIBRARY_DIGEST' }
}
$sources = [ordered]@{}
foreach ($name in @($verifier, $bindingSource, $protectionSource)) { $sources[$name] = Get-Digest (Read-Bytes (Join-Path $repo $name)) }

$manifest = [ordered]@{
    Format = 'EodOwnershipV27BaselineOwnerBinding/v1'; PacketName = $packetName
    BaselinePacketName = $baselineName; BaselineManifestSHA256 = $baselineDigest
    Port = 55446; Database = $check.database; Owner = $check.owner; Producer = $check.producer; Reader = $check.reader
    PowerShellPath = $shellPath; PowerShellSHA256 = $shellDigest; OwnerSid = $ownerSid
    JavaFiles = $javaPins; Files = $files; SourceFiles = $sources; ProtectedBoundary = $protection
    InitAuthorized = $false; StartupAuthorized = $false; RoleActivationAuthorized = $false
    GrantCommissioningAuthorized = $false
}
$payload['manifest.json'] = $utf8.GetBytes(($manifest | ConvertTo-Json -Compress -Depth 10) + "`n")
$digest = Get-Digest $payload['manifest.json']

$stage = Join-Path $targetRoot ('eod-ownership-v27-owner-stage-' + [Guid]::NewGuid().ToString('N'))
if (Test-Path -LiteralPath $stage) { throw 'V27_OWNER_STAGING_EXISTS' }
$stageLib = Join-Path $stage 'lib'
try {
    [void][IO.Directory]::CreateDirectory($stageLib)
    Assert-LocalPath $stageLib $true
    foreach ($name in $payload.Keys) { [IO.File]::WriteAllBytes((Join-Path $stage $name), $payload[$name]) }
    foreach ($name in $files.Keys) { Assert-Hash (Join-Path $stage $name) $files[$name] }
    Assert-Hash (Join-Path $stage 'manifest.json') $digest
    $offline = @(& $java '-cp' (Join-Path $stageLib '*') (Join-Path $stage $javaName) 'Verify' $baseline 2>$null)
    if ($LASTEXITCODE -ne 0 -or $offline.Count -ne 1 -or
        $offline[0] -cne 'EOD_OWNERSHIP_V27_BASELINE_55446_JAVA_OFFLINE_VERIFIED') { throw 'V27_OWNER_JAVA_OFFLINE_REJECTED' }
    $finalProtection = Get-ProtectedBoundary
    foreach ($field in $protection.Keys) {
        if ($finalProtection[$field] -cne $protection[$field]) { throw 'V27_OWNER_PROTECTED_BOUNDARY_CHANGED' }
    }
    [IO.Directory]::Move($stage, $destination)
} finally {
    if (Test-Path -LiteralPath $stage -PathType Container) {
        Assert-LocalPath $stage $true
        if (Test-Path -LiteralPath $stageLib -PathType Container) { Assert-LocalPath $stageLib $true }
        foreach ($name in $payload.Keys) {
            $file = Join-Path $stage $name
            if (Test-Path -LiteralPath $file -PathType Leaf) {
                Assert-LocalPath $file
                [IO.File]::Delete($file)
            }
        }
        if (Test-Path -LiteralPath $stageLib) { [IO.Directory]::Delete($stageLib) }
        [IO.Directory]::Delete($stage)
    }
}

[pscustomobject]@{
    Outcome = 'V27_OWNER_BINDING_PREPARED_OFFLINE'; PacketDirectory = $destination
    ManifestSHA256 = $digest; BaselineManifestSHA256 = $baselineDigest; Members = $files.Count
    Port = 55446; Owner = $check.owner; Producer = $check.producer; Reader = $check.reader; MigrationCount = 11
    ProtectedBoundaryVerified = $true; ProtectedEvidenceCount = $protection.PriorEvidenceVerified
    InitializationAttempts = 0; StartupAttempts = 0; EffectiveDatabaseRolesVerified = $false
    InitAuthorized = $false; StartupAuthorized = $false; RoleActivationAuthorized = $false
    GrantCommissioningAuthorized = $false
} | ConvertTo-Json -Compress
