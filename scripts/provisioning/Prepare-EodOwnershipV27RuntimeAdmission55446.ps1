#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $PacketDirectory
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$target = Join-Path $repo 'target'
$destination = [IO.Path]::GetFullPath($PacketDirectory, $repo)
$packetName = [IO.Path]::GetFileName($destination)
$sourceDirectory = 'scripts/provisioning/eod-ownership-v27-runtime-admission'
$source = Join-Path $repo $sourceDirectory
$evidenceHelper = "$sourceDirectory/EodOwnershipV27RuntimeAdmissionEvidence55446.ps1"

if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or
    [IO.Path]::GetDirectoryName($destination) -ine $target -or
    $packetName -cnotmatch '^v27-a1(?:-test-[0-9a-f]{32})?$' -or
    (Test-Path -LiteralPath $destination)) { throw 'V27_ADMISSION_DESTINATION_REJECTED' }

. (Join-Path $repo $evidenceHelper)
foreach ($helper in (Get-EodOwnershipV27RuntimeAdmissionGrantHelpers55446 $target)) { . $helper }
$evidence = Read-EodOwnershipV27RuntimeAdmissionEvidence55446 $target
Assert-EodOwnershipV27RuntimeAdmissionStopped55446 $target $evidence
$pins = $evidence.Pins
$grant = $evidence.GrantManifest
$grantRoot = Join-Path $target $pins.GrantPacketName

$process = [Diagnostics.Process]::GetCurrentProcess()
try { $shellPath = $process.MainModule.FileName }
finally { $process.Dispose() }
Assert-V27GrantHash $shellPath $grant.PowerShellSHA256
foreach ($name in @('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','CLASSPATH','JDK_JAVAC_OPTIONS')) {
    if ([Environment]::GetEnvironmentVariable($name)) { throw 'V27_ADMISSION_JAVA_ENVIRONMENT_OVERRIDE' }
}
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
Assert-V27GrantNames @($grant.JavaFiles.Keys) @('bin/java.exe','bin/server/jvm.dll','lib/modules')
foreach ($name in $grant.JavaFiles.Keys) {
    Assert-V27GrantHash (Join-Path $javaHome $name) $grant.JavaFiles[$name]
}

$sourceFiles = [ordered]@{}
foreach ($name in $grant.SourceFiles.Keys) {
    Assert-V27GrantHash (Join-Path $repo $name) $grant.SourceFiles[$name]
    $sourceFiles[$name] = $grant.SourceFiles[$name]
}
$sourceFiles[$evidenceHelper] = (Get-FileHash -LiteralPath (Join-Path $repo $evidenceHelper)).Hash
$payloadSources = [ordered]@{
    'A.ps1' = 'Launch-EodOwnershipV27RuntimeAdmission55446.ps1'
    'Invoke-EodOwnershipV27RuntimeAdmissionNative55446.ps1' = 'Invoke-EodOwnershipV27RuntimeAdmissionNative55446.ps1'
    'EodOwnershipV27RuntimeAdmissionOwner55446.java' = 'EodOwnershipV27RuntimeAdmissionOwner55446.java'
}
$jarMembers = @($grant.Files.Keys | Where-Object { $_ -clike 'lib/*' })
if ($jarMembers.Count -ne 10) { throw 'V27_ADMISSION_LIBRARY_SCOPE' }

$stage = Join-Path $target ('v27-a1-stage-' + [Guid]::NewGuid().ToString('N'))
if (Test-Path -LiteralPath $stage) { throw 'V27_ADMISSION_STAGING_EXISTS' }
try {
    $lib = Join-Path $stage 'lib'
    [void][IO.Directory]::CreateDirectory($lib)
    Assert-V27GrantLocal $lib $true
    $files = [ordered]@{}
    foreach ($member in $payloadSources.Keys) {
        $file = Join-Path $source $payloadSources[$member]
        Assert-V27GrantLocal $file
        $files[$member] = (Get-FileHash -LiteralPath $file).Hash
        [IO.File]::Copy($file, (Join-Path $stage $member))
    }
    foreach ($member in $jarMembers) {
        $file = Join-Path $grantRoot $member
        Assert-V27GrantHash $file $grant.Files[$member]
        $files[$member] = $grant.Files[$member]
        [IO.File]::Copy($file, (Join-Path $stage $member))
    }
    $hbaName = 'pg_hba.runtime-admission.conf'
    $hbaBytes = Get-EodOwnershipV27RuntimeAdmissionHbaBytes55446
    $hbaHash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($hbaBytes))
    [IO.File]::WriteAllBytes((Join-Path $stage $hbaName), $hbaBytes)
    $files[$hbaName] = $hbaHash
    foreach ($member in $files.Keys) { Assert-V27GrantHash (Join-Path $stage $member) $files[$member] }

    $manifest = [ordered]@{
        Format = 'EodOwnershipV27RuntimeAdmissionOwnerBinding/v1'
        PacketName = $packetName
        Port = 55446
        Database = $grant.Database
        Owner = $grant.Owner
        Producer = $grant.Producer
        Reader = $grant.Reader
        OwnerSid = $grant.OwnerSid
        Authentication = 'scram-sha-256'
        RuntimeHost = '127.0.0.1/32'
        ProducerDormant = $true
        ReaderDormant = $true
        StartupAuthorized = $false
        RoleActivationAuthorized = $false
        GrantChangesAllowed = $false
        MigrationsAllowed = $false
        MigrationVersions = @(1,2,3,4,5,6,7,8,9,10,27)
        GrantPacketName = $pins.GrantPacketName
        GrantManifestSHA256 = $pins.GrantManifestSHA256
        GrantBeginSHA256 = $pins.GrantBeginSHA256
        GrantExitSHA256 = $pins.GrantExitSHA256
        GrantReceiptPins = $pins.GrantReceiptPins
        TargetSystemIdentifier = $pins.TargetSystemIdentifier
        StoppedControlSHA256 = $pins.StoppedControlSHA256
        StoppedConfigFiles = $grant.StoppedConfigFiles
        AdmissionHbaSHA256 = $hbaHash
        PowerShellPath = $shellPath
        PowerShellSHA256 = $grant.PowerShellSHA256
        JavaFiles = $grant.JavaFiles
        SourceFiles = $sourceFiles
        Files = $files
    }
    $manifestPath = Join-Path $stage 'manifest.json'
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $manifest.PacketName = [IO.Path]::GetFileName($stage)
    $stagedBytes = $utf8.GetBytes(($manifest | ConvertTo-Json -Compress -Depth 16) + [char]10)
    [IO.File]::WriteAllBytes($manifestPath, $stagedBytes)
    $stageSeal = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stagedBytes))

    $verify = @(& $shellPath -NoLogo -NoProfile -NonInteractive -File (Join-Path $stage 'A.ps1') -ManifestSHA256 $stageSeal)
    if ($LASTEXITCODE -ne 0 -or $verify.Count -ne 1) { throw 'V27_ADMISSION_STAGED_VERIFY_FAILED' }
    $checked = $verify[0] | ConvertFrom-Json -AsHashtable
    if ($checked.Outcome -cne 'OFFLINE_V27_RUNTIME_ADMISSION_55446_VERIFIED' -or
        $checked.ManifestSHA256 -cne $stageSeal -or $checked.AdmissionHbaSHA256 -cne $hbaHash -or
        $checked.GrantBeginSHA256 -cne $pins.GrantBeginSHA256 -or $checked.GrantExitSHA256 -cne $pins.GrantExitSHA256 -or
        !$checked.TargetStoppedVerified -or !$checked.ProtectedBoundaryVerified -or !$checked.PlannedScramLoginVerified -or
        !$checked.UnchangedGrantsPlanned -or !$checked.UnchangedHistoryPlanned -or
        $checked.StartupAttempts -ne 0 -or $checked.ExecutionClaimed -or $checked.EffectiveRuntimeAdmissionVerified) {
        throw 'V27_ADMISSION_STAGED_VERIFY_SCOPE'
    }
    $manifest.PacketName = $packetName
    $bytes = $utf8.GetBytes(($manifest | ConvertTo-Json -Compress -Depth 16) + [char]10)
    [IO.File]::WriteAllBytes($manifestPath, $bytes)
    $seal = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    Assert-V27GrantHash $manifestPath $seal
    [IO.Directory]::Move($stage, $destination)
} finally {
    if (Test-Path -LiteralPath $stage -PathType Container) {
        Assert-V27GrantLocal $stage $true
        $resolved = (Resolve-Path -LiteralPath $stage).Path
        if ($resolved -ine $stage -or [IO.Path]::GetDirectoryName($resolved) -ine $target -or
            [IO.Path]::GetFileName($resolved) -cnotmatch '^v27-a1-stage-[0-9a-f]{32}$' -or
            @(Get-ChildItem -LiteralPath $resolved -Force -Recurse -Attributes ReparsePoint).Count) {
            throw 'V27_ADMISSION_STAGING_CLEANUP_SCOPE'
        }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}

[ordered]@{
    Outcome = 'V27_RUNTIME_ADMISSION_55446_PREPARED_OFFLINE'
    PacketDirectory = $destination
    Entry = 'A.ps1'
    ManifestSHA256 = $seal
    Port = 55446
    GrantManifestSHA256 = $pins.GrantManifestSHA256
    GrantBeginSHA256 = $pins.GrantBeginSHA256
    GrantExitSHA256 = $pins.GrantExitSHA256
    AdmissionHbaSHA256 = $hbaHash
    Members = $files.Count
    StartupAttempts = 0
    ExecutionClaimed = $false
    EffectiveRuntimeAdmissionVerified = $false
} | ConvertTo-Json -Compress

