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
$baselineName = 'protective-v25-baseline-packet-55445-20261220'
$baseline = Join-Path $targetRoot $baselineName
$baselineDigest = '305A071F88720B4634B9D44234751BB561EAEE71D751F54CF3F0136B2B0D6AF2'
$verifier = 'scripts/provisioning/Prepare-ProtectiveV25BaselinePacket.ps1'
$bindingSource = 'scripts/provisioning/Prepare-ProtectiveV25BaselineOwner55445.ps1'
$source = Join-Path $PSScriptRoot 'protective-v25-baseline'
$javaName = 'ProtectiveV25BaselineOwner55445.java'
$nativeName = 'Invoke-ProtectiveV25BaselineNative55445.ps1'
$javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
$java = Join-Path $javaHome 'bin/java.exe'
$utf8 = [Text.UTF8Encoding]::new($false, $true)

function Assert-LocalPath([string] $Path, [bool] $Directory = $false) {
    if (![IO.Path]::IsPathFullyQualified($Path) -or [IO.Path]::GetPathRoot($Path) -cnotmatch '^[A-Za-z]:\\$') {
        throw 'V25_OWNER_LOCAL_PATH_REQUIRED'
    }
    $item = Get-Item -LiteralPath $Path -Force
    if (($item -is [IO.DirectoryInfo]) -ne $Directory) { throw 'V25_OWNER_PATH_KIND' }
    while ($null -ne $item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'V25_OWNER_REPARSE_PATH' }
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
    if ((Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash -cne $Hash) { throw 'V25_OWNER_HASH_MISMATCH' }
}

function Get-ProtectedBoundary {
    $service = Get-CimInstance Win32_Service -Filter "Name='postgresql-x64-18'" -OperationTimeoutSec 5
    if (!$service -or $service.State -cne 'Running' -or $service.ProcessId -le 0) {
        throw 'V25_OWNER_PROTECTED_5432_SERVICE'
    }
    $serviceProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$($service.ProcessId)" -OperationTimeoutSec 5
    $listeners = @(Get-NetTCPConnection -State Listen)
    $protectedListeners = @($listeners | Where-Object LocalPort -eq 5432)
    $addresses = @($protectedListeners.LocalAddress | Sort-Object)
    $pids = @($protectedListeners.OwningProcess | Select-Object -Unique)
    if ($protectedListeners.Count -ne 2 -or $pids.Count -ne 1 -or $pids[0] -le 0 -or
        $addresses -notcontains '::1' -or $addresses -notcontains '127.0.0.1') {
        throw 'V25_OWNER_PROTECTED_5432_LISTENERS'
    }
    $postgresProcesses = @(Get-CimInstance Win32_Process -Filter "Name='postgres.exe'" -OperationTimeoutSec 5)
    $postmaster = @($postgresProcesses | Where-Object ProcessId -eq $pids[0])
    if (!$serviceProcess -or $postmaster.Count -ne 1 -or $postmaster[0].ParentProcessId -ne $service.ProcessId) {
        throw 'V25_OWNER_PROTECTED_5432_IDENTITY'
    }

    $evidencePins = [ordered]@{
        'signed-limit-grant-owner-55443-20261217/manifest.json' = 'EE18AFC8274E2A8F58A46F448A533A12DFA93C25FD2369296F78D3EF28AA757E'
        'signed-limit-grant-owner-55443-20261217/execution/exit.json' = '9AEED12506263E9EEFD637987838224C87640171248A9FA6189B117F6E810F79'
        'signed-limit-v24-baseline-owner-55444-20261219/manifest.json' = '00457B2C6519D9407C8D18893F11B9B43361A9E188CA5703C87F6F5F4A93197E'
        'signed-limit-v24-baseline-owner-55444-20261219/execution/exit.json' = 'ACFAE5B95A0A6217E8175D51347FC0E3E2C25CCB33C514D759D903C58253413F'
        'signed-limit-v24-grant-owner-55444-20261219/manifest.json' = '7BA2365F313033AF291EBBA0D96F560A8888D8DC2FDB3B5B07014439182EFA0D'
        'signed-limit-v24-grant-owner-55444-20261219/execution/exit.json' = '478FB5F4DDC7D49D7A1C0B3A81BEA979A1BF2F6D57C48974AF13E8CBDE1A1DEC'
        'signed-limit-v24-writer-admission-owner-55444-20261219/manifest.json' = 'DBE49AF6A27DA6B19CA423FC1E6A6CBFA541CE6C603993CD29D0D52D747D22A1'
        'signed-limit-v24-writer-admission-owner-55444-20261219/execution/exit.json' = '740141CDFEEE88270009499D56A0F82E49950751D3D78296696DD5E7C06C726E'
        'signed-limit-v24-writer-admission-owner-55444-r2-20261219/manifest.json' = '28CB70E88BB6707E6EEBCC56406DEBBD3503CEAC094F163E361D94B8F624AF7D'
    }
    $evidence = @{}
    foreach ($name in $evidencePins.Keys) {
        $bytes = Read-Bytes (Join-Path $targetRoot $name)
        if ((Get-Digest $bytes) -cne $evidencePins[$name]) { throw 'V25_OWNER_PRIOR_EVIDENCE_CHANGED' }
        $evidence[$name] = $bytes
    }
    $r2 = Join-Path $targetRoot 'signed-limit-v24-writer-admission-owner-55444-r2-20261219'
    if ((Test-Path -LiteralPath (Join-Path $r2 'execution.claim.json')) -or
        (Test-Path -LiteralPath (Join-Path $r2 'execution'))) { throw 'V25_OWNER_PRIOR_EVIDENCE_CHANGED' }

    $privateParent = [Environment]::GetFolderPath('LocalApplicationData')
    $stopped = @(
        @{ Port = 55443; Leaf = 'KiteSignedLimitBaseline-01'
           Receipt = 'signed-limit-grant-owner-55443-20261217/execution/exit.json'
           Format = 'SignedLimitGrantNativeReceipt/v1'; Outcome = 'GRANTS_VERIFIED_CLEAN_STOP'
           Control = 'F8A5FCEDEE2F673245CBC1BBAC8A74539568C67AFE2FFD80DF043229EF236AF0'
           Hba = '3E427B44ED809074BE2C27559DD8E32964817C739603FC5383A1FD6CB2357F05' }
        @{ Port = 55444; Leaf = 'KiteSignedLimitReviewBaseline-01'
           Receipt = 'signed-limit-v24-baseline-owner-55444-20261219/execution/exit.json'
           Format = 'SignedLimitV24BaselineNativeReceipt/v1'; Outcome = 'BASELINE_VERIFIED_CLEAN_STOP'
           Control = 'ECE6DE890CC522C17CACC3A6E4A0AD6C6D5E8CD5D34752487AC7F143D558ECE4'
           Hba = '8C156B03DBE23FB791E463C6070B4AF3D2CFD398865BD537CBA2F85312FCF7E0' }
    )
    $controlTool = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'PostgreSQL/18/bin/pg_controldata.exe'
    Assert-Hash $controlTool 'F82B31E5CB116BB7BB4EF1594F1D65F70C4111BA045D646C96AF08B500987EE6'
    foreach ($cluster in $stopped) {
        $receipt = $utf8.GetString($evidence[$cluster.Receipt]) | ConvertFrom-Json -AsHashtable
        if ($receipt.Port -ne $cluster.Port -or $receipt.Format -cne $cluster.Format -or $receipt.Kind -cne 'exit.json' -or
            $receipt.SystemIdentifier -cnotmatch '^[1-9][0-9]{18,19}$' -or $receipt.Detail.Outcome -cne $cluster.Outcome -or
            !$receipt.Detail.CleanStop -or !$receipt.Detail.ProtectedPreserved) {
            throw 'V25_OWNER_PROTECTED_RECEIPT_SCOPE'
        }
        $data = Join-Path $privateParent "$($cluster.Leaf)/data"
        Assert-LocalPath $data $true
        if ((Test-Path -LiteralPath (Join-Path $data 'postmaster.pid')) -or
            @($listeners | Where-Object LocalPort -eq $cluster.Port).Count -or
            @($postgresProcesses | Where-Object { $_.CommandLine -and
                $_.CommandLine.Replace('/', '\').Contains($data, [StringComparison]::OrdinalIgnoreCase) }).Count) {
            throw 'V25_OWNER_PROTECTED_STOPPED_TARGET_ACTIVE'
        }
        Assert-Hash (Join-Path $data 'global/pg_control') $cluster.Control
        Assert-Hash (Join-Path $data 'pg_hba.conf') $cluster.Hba
        $control = @(& $controlTool $data 2>$null)
        if ($LASTEXITCODE -ne 0 -or
            @($control | Where-Object { $_ -cmatch "^Database system identifier:\s+$($receipt.SystemIdentifier)\s*$" }).Count -ne 1 -or
            @($control | Where-Object { $_ -cmatch '^Database cluster state:\s+shut down\s*$' }).Count -ne 1) {
            throw 'V25_OWNER_PROTECTED_CONTROL_IDENTITY'
        }
    }
    [ordered]@{
        ServicePID = $service.ProcessId
        ServiceStartUtcTicks = [string]$serviceProcess.CreationDate.ToUniversalTime().Ticks
        ListenerPID = $pids[0]
        ListenerStartUtcTicks = [string]$postmaster[0].CreationDate.ToUniversalTime().Ticks
        StoppedClustersVerified = $stopped.Count
        PriorEvidenceVerified = $evidencePins.Count
    }
}

if ($PSVersionTable.PSEdition -cne 'Core' -or !$IsWindows) { throw 'V25_OWNER_POWERSHELL_SCOPE' }
Assert-LocalPath $targetRoot $true
if ($Mode -ceq 'VerifyProtection') {
    if ($PSBoundParameters.ContainsKey('PacketDirectory')) { throw 'V25_OWNER_PROTECTION_SCOPE' }
    Get-ProtectedBoundary | ConvertTo-Json -Compress
    return
}

if ([string]::IsNullOrWhiteSpace($PacketDirectory)) { throw 'V25_OWNER_DESTINATION_REQUIRED' }
$destination = [IO.Path]::GetFullPath($PacketDirectory, $repo)
$packetName = [IO.Path]::GetFileName($destination)
if ([IO.Path]::GetDirectoryName($destination) -ine $targetRoot -or
    $packetName -cnotmatch '^protective-v25-baseline-owner-55445-[a-z0-9]+(?:-[a-z0-9]+)*$' -or
    (Test-Path -LiteralPath $destination)) { throw 'V25_OWNER_DESTINATION_REJECTED' }

$baselineBytes = Read-Bytes (Join-Path $baseline 'manifest.json')
if ((Get-Digest $baselineBytes) -cne $baselineDigest) { throw 'V25_OWNER_BASELINE_SEAL' }
$baselineManifest = $utf8.GetString($baselineBytes) | ConvertFrom-Json -AsHashtable
Assert-Hash (Join-Path $repo $verifier) $baselineManifest.preparationScriptSHA256
$check = & (Join-Path $repo $verifier) -Mode Verify -PacketDirectory $baseline -ExpectedManifestSha256 $baselineDigest |
    ConvertFrom-Json -AsHashtable
if ($check.outcome -cne 'OFFLINE_V25_BASELINE_INPUTS_VERIFIED' -or $check.manifestSha256 -cne $baselineDigest -or
    $check.host -cne '127.0.0.1' -or $check.port -ne 55445 -or $check.database -cne 'protective_v25_baseline' -or
    $check.owner -cne 'protective_v25_owner' -or $check.runtime -cne 'protective_v25_runtime' -or !$check.rolePlanVerified -or
    ($check.migrations -join ',') -cne '1,2,3,4,5,6,7,8,9,10,25' -or
    $check.clusterInitialized -or $check.effectiveDatabaseRolesVerified -or
    $check.initAuthorized -or $check.startupAuthorized -or $check.roleActivationAuthorized) { throw 'V25_OWNER_BASELINE_SCOPE' }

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
    if ([Environment]::GetEnvironmentVariable($name)) { throw 'V25_OWNER_JAVA_ENVIRONMENT_OVERRIDE' }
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
    'Launch.ps1' = 'Launch-ProtectiveV25BaselineOwner55445.ps1'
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
    if ($files[$member] -cne $jarPins[$relative]) { throw 'V25_OWNER_LIBRARY_DIGEST' }
}
$sources = [ordered]@{}
foreach ($name in @($verifier, $bindingSource)) { $sources[$name] = Get-Digest (Read-Bytes (Join-Path $repo $name)) }

$manifest = [ordered]@{
    Format = 'ProtectiveV25BaselineOwnerBinding/v1'; PacketName = $packetName
    BaselinePacketName = $baselineName; BaselineManifestSHA256 = $baselineDigest
    Port = 55445; Database = $check.database; Owner = $check.owner; Runtime = $check.runtime
    PowerShellPath = $shellPath; PowerShellSHA256 = $shellDigest; OwnerSid = $ownerSid
    JavaFiles = $javaPins; Files = $files; SourceFiles = $sources; ProtectedBoundary = $protection
    InitAuthorized = $false; StartupAuthorized = $false; RoleActivationAuthorized = $false
    RoutineCommissioningAuthorized = $false
}
$payload['manifest.json'] = $utf8.GetBytes(($manifest | ConvertTo-Json -Compress -Depth 10) + "`n")
$digest = Get-Digest $payload['manifest.json']

$stage = Join-Path $targetRoot ('protective-v25-owner-stage-' + [Guid]::NewGuid().ToString('N'))
if (Test-Path -LiteralPath $stage) { throw 'V25_OWNER_STAGING_EXISTS' }
$stageLib = Join-Path $stage 'lib'
try {
    [void][IO.Directory]::CreateDirectory($stageLib)
    Assert-LocalPath $stageLib $true
    foreach ($name in $payload.Keys) { [IO.File]::WriteAllBytes((Join-Path $stage $name), $payload[$name]) }
    foreach ($name in $files.Keys) { Assert-Hash (Join-Path $stage $name) $files[$name] }
    Assert-Hash (Join-Path $stage 'manifest.json') $digest
    $offline = @(& $java '-cp' (Join-Path $stageLib '*') (Join-Path $stage $javaName) 'Verify' $baseline 2>$null)
    if ($LASTEXITCODE -ne 0 -or $offline.Count -ne 1 -or
        $offline[0] -cne 'PROTECTIVE_V25_BASELINE_55445_JAVA_OFFLINE_VERIFIED') { throw 'V25_OWNER_JAVA_OFFLINE_REJECTED' }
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
    Outcome = 'V25_OWNER_BINDING_PREPARED_OFFLINE'; PacketDirectory = $destination
    ManifestSHA256 = $digest; BaselineManifestSHA256 = $baselineDigest; Members = $files.Count
    Port = 55445; Owner = $check.owner; Runtime = $check.runtime; MigrationCount = 11
    ProtectedBoundaryVerified = $true; ProtectedEvidenceCount = $protection.PriorEvidenceVerified
    InitializationAttempts = 0; StartupAttempts = 0; EffectiveDatabaseRolesVerified = $false
    InitAuthorized = $false; StartupAuthorized = $false; RoleActivationAuthorized = $false
    RoutineCommissioningAuthorized = $false
} | ConvertTo-Json -Compress
