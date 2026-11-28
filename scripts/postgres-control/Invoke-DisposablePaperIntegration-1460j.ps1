# Verify is read-only. Execute requires separate owner approval of the supplied seal.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidateSet('Verify','Execute')][string]$Mode,
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Fa-f0-9]{64}$')][string]$SealSha256,
    [string]$Approval=''
)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest

function Assert-PacketHash([string]$path,[string]$expected) {
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ine $expected) { throw 'PACKET_HASH_CHANGED' }
}
function Get-InputsDigest([string]$root) {
    $files = @(Get-Item -LiteralPath (Join-Path $root 'pom.xml'),(Join-Path $root 'apps/trading-core/pom.xml'))
    foreach ($subdir in @('apps/trading-core/src','.mvn')) {
        $files += @(Get-ChildItem -LiteralPath (Join-Path $root $subdir) -Recurse -Force -File -ErrorAction Stop)
    }
    $rows = [Collections.Generic.List[string]]::new()
    foreach ($item in $files) {
        $relative = $item.FullName.Substring($root.Length + 1).Replace('\','/')
        $rows.Add($relative + '|' + (Get-FileHash -LiteralPath $item.FullName -Algorithm SHA256).Hash)
    }
    $rows.Sort([StringComparer]::Ordinal)
    $hash = [Security.Cryptography.SHA256]::Create()
    try { return [BitConverter]::ToString($hash.ComputeHash([Text.Encoding]::UTF8.GetBytes(($rows -join [char]10)))).Replace('-','') }
    finally { $hash.Dispose() }
}
function Get-PrivateHelper($ast,[string]$name) {
    $nodes=@($ast.FindAll({param($node) $node -is [Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -ceq $name},$true))
    if ($nodes.Count -ne 1) { throw 'PRIVATE_HELPER_SHAPE_REJECTED' }
    return [scriptblock]::Create($nodes[0].Extent.Text)
}
function RemainingMs([int]$cap,[int]$reserve=0) {
    $remaining=($deadline-[datetime]::UtcNow).TotalMilliseconds-$reserve
    if ($remaining -le 0) { throw 'DISPOSABLE_DEADLINE' }
    return [int][Math]::Min($cap,$remaining)
}
function Invoke-PgUtility([string]$name,[string[]]$arguments,[int]$limit,[int]$reserve,[switch]$Capture) {
    $out=Invoke-BoundedNativeClient -Executable (Join-Path $pgBin $name) -ArgumentList $arguments -TimeoutMilliseconds (RemainingMs $limit $reserve) -CaptureOutput:$Capture -TerminateOwnedRoot
    if (!$out.Exited -or $out.Reason -cne 'SUCCESS' -or $out.ExitCode -ne 0) { throw 'PG_UTILITY_FAILED' }
    if ($Capture) {
        if (!$out.OutputComplete) { throw 'PG_OUTPUT_INCOMPLETE' }
        return $out.Stdout
    }
}
function Read-StoppedIdentity {
    $output=Invoke-PgUtility 'pg_controldata.exe' @('-D',$data) 30000 15000 -Capture
    $id=[regex]::Match($output,'(?m)^Database system identifier:\s+([0-9]{19,20})\s*$')
    if (!$id.Success -or $output -notmatch '(?m)^Database cluster state:\s+shut down\s*$' -or
        $output -notmatch '(?m)^Data page checksum version:\s+1\s*$' -or
        $id.Groups[1].Value -in @('7703302551191064340','7713151317417665228')) { throw 'CONTROL_IDENTITY_REJECTED' }
    $id.Groups[1].Value
}
function Save-Protection([string]$stage) {
    $file=Join-Path $PSScriptRoot 'Save-DisposableProtectedSnapshot-1460i.ps1'
    $argsList=@('-NoProfile','-NonInteractive','-ExecutionPolicy','Bypass','-File',$file,'-Stage',$stage,'-Approval',$Approval)
    $reserve=if ($stage -ceq 'Before') { 240000 } else { 0 }
    $capture=Invoke-BoundedNativeClient -Executable (Join-Path $PSHOME 'powershell.exe') -ArgumentList $argsList -TimeoutMilliseconds (RemainingMs 150000 $reserve) -CaptureOutput -TerminateOwnedRoot
    $expect=if ($stage -ceq 'Before') { 'PROTECTED_BEFORE_PERSISTED' } else { 'PROTECTED_SNAPSHOT_UNCHANGED' }
    if (!$capture.Exited -or $capture.ExitCode -ne 0 -or $capture.Reason -cne 'SUCCESS' -or !$capture.OutputComplete -or $capture.Stdout.Trim() -cne $expect) { throw 'PROTECTED_CAPTURE_OR_COMPARISON_FAILED' }
}
function Get-RetainedServer([datetime]$startUtc) {
    $observed=GetDisposableIdentity $startUtc
    $handle=[Diagnostics.Process]::GetProcessById($observed.Pid)
    try {
        $null=$handle.Handle
        if ($handle.HasExited -or $handle.StartTime.ToUniversalTime().Ticks -ne $observed.StartTicks) { throw 'SERVER_HANDLE_MISMATCH' }
        return $handle
    } catch { $handle.Dispose(); throw }
}
function Start-Target {
    $options='-h 127.0.0.1 -p 55437 -c timezone=UTC -c log_timezone=UTC -c fsync=on -c synchronous_commit=on -c full_page_writes=on -c logging_collector=off'
    Invoke-PgUtility 'pg_ctl.exe' @('start','-D',$data,'-p',(Join-Path $pgBin 'postgres.exe'),'-l',(Join-Path $evidence 'server.log'),'-o',$options,'-w','-t','60') 65000 180000
}
function Stop-Target([datetime]$startUtc,$retained,[string]$systemIdentifier) {
    $observed=GetDisposableIdentity $startUtc
    if ($retained.HasExited -or $retained.Id -ne $observed.Pid -or $retained.StartTime.ToUniversalTime().Ticks -ne $observed.StartTicks) { throw 'STOP_IDENTITY_REJECTED' }
    Invoke-PgUtility 'pg_ctl.exe' @('stop','-D',$data,'-m','fast','-w','-t','60') 65000 45000
    if (!$retained.WaitForExit((RemainingMs 5000 30000)) -or (Read-StoppedIdentity) -cne $systemIdentifier -or
        (Test-Path -LiteralPath (Join-Path $data 'postmaster.pid')) -or
        @(Get-NetTCPConnection -ErrorAction Stop | Where-Object { $_.LocalPort -eq 55437 -and $_.State -eq 'Listen' }).Count) { throw 'CLEAN_SHUTDOWN_UNCONFIRMED' }
}
function Save-RunResult($result) {
    WritePrivate (Join-Path $evidence 'outcome.json') ([Text.Encoding]::UTF8.GetBytes(($result|ConvertTo-Json -Depth 5)))
}
function Invoke-OneDisposableRun {
    $state=[ordered]@{ Before='UNAVAILABLE'; SystemIdentifier=''; Tests=$null; Shutdown='NO_START'; After='UNAVAILABLE'; CredentialLease='UNKNOWN'; Failures=@() }
    $credential=$null; $startUtc=$null; $retained=$null; $stage='Before'
    try {
        Save-Protection 'Before'
        $state.Before='PERSISTED'
        $stage='Initdb'
        Initialize-DisposableCredential -Approval $Approval -CredentialResult ([ref]$credential) -DeadlineUtc $deadline.AddMinutes(-4)
        if ($credential -isnot [Security.SecureString] -or (Test-Path -LiteralPath $leaseFile)) { throw 'INIT_CREDENTIAL_REJECTED' }
        $stage='InitialControl'
        $state.SystemIdentifier=Read-StoppedIdentity
        WritePrivate (Join-Path $evidence 'initialized-control.json') ([Text.Encoding]::UTF8.GetBytes((@{
            SystemIdentifier=$state.SystemIdentifier; ControlSHA256=(Get-FileHash -LiteralPath (Join-Path $data 'global/pg_control')).Hash
        } | ConvertTo-Json -Compress)))
        $stage='Startup'
        $startUtc=[datetime]::UtcNow
        Start-Target
        $stage='ServerIdentity'
        $retained=Get-RetainedServer $startUtc
        $stage='Maven'
        $state.Tests=Invoke-DisposableMaven -Credential $credential -SystemIdentifier $state.SystemIdentifier -DeadlineUtc $deadline.AddMinutes(-4) -Approval $Approval
    } catch {
        $reason=$_.Exception.Message
        if ($reason -cnotmatch '^[A-Z][A-Z0-9_]{1,100}$') { $reason='OPERATION_ERROR' }
        $state.Failures += "$stage/$reason"
    } finally {
        if ($null -ne $credential) { $credential.Dispose() }
        if ($null -ne $startUtc) {
            $state.Shutdown='UNCONFIRMED'
            try {
                if ($null -eq $retained) { $retained=Get-RetainedServer $startUtc }
                Stop-Target $startUtc $retained $state.SystemIdentifier
                $state.Shutdown='VERIFIED_CLEAN'
            } catch { $state.Failures += 'Shutdown/UNCONFIRMED' }
            finally { if ($null -ne $retained) { $retained.Dispose() } }
        }
        try {
            if (Test-Path -LiteralPath $leaseFile -ErrorAction Stop) { throw 'LEASE_PRESENT' }
            $state.CredentialLease='ABSENT'
        } catch { $state.Failures += 'Credential/REMOVAL_UNVERIFIED' }
        try {
            if ($state.Before -ceq 'PERSISTED' -or (Test-Path -LiteralPath (Join-Path $evidence 'protected-before.json'))) {
                Save-Protection 'After'
                $state.After='UNCHANGED'
            }
        } catch { $state.Failures += 'After/COMPARISON_FAILED' }
        Save-RunResult $state
    }
    if ($state.Failures.Count -gt 0) { throw ('DISPOSABLE_RUN_FAILED ' + ($state.Failures -join ',')) }
    Write-Output 'DISPOSABLE_RUN_PASSED'
}

# Resolve all relative inputs from the reviewed checkout, independent of the caller's directory.
$repo='D:\Yogendra\kite-hybrid-platform'
$controlDir=Join-Path $repo 'scripts\postgres-control'
if ($PSScriptRoot -ine $controlDir) { throw 'WRONG_CHECKOUT' }
$sealPath=Join-Path $controlDir 'disposable-paper-1460j.seal.json'
Assert-PacketHash $sealPath $SealSha256
$seal=Get-Content -LiteralPath $sealPath -Encoding UTF8 -Raw | ConvertFrom-Json
foreach ($file in $seal.Scripts.PSObject.Properties) {
    if ($file.Name -notmatch '^[A-Za-z0-9._-]+$') { throw 'INVALID_SEAL_ENTRY' }
    Assert-PacketHash (Join-Path $controlDir $file.Name) $file.Value
}
if ((Get-InputsDigest $repo) -cne $seal.BuildInputsSHA256) { throw 'BUILD_INPUTS_CHANGED' }
if ($Mode -ceq 'Execute' -and $Approval -cne 'PHASE-14.60H-NATIVE-PAPER-DB-01') { throw 'EXECUTION_APPROVAL_REQUIRED' }
if ($PSVersionTable.PSEdition -ne 'Desktop' -or $PSVersionTable.PSVersion.ToString() -notlike '5.1.*' -or ![Environment]::Is64BitProcess) { throw 'WINDOWS_POWERSHELL_51_REQUIRED' }
$owner=[Security.Principal.SecurityIdentifier]::new('S-1-5-21-3594510421-3482233528-791799643-1001')
$system=[Security.Principal.SecurityIdentifier]::new('S-1-5-18')
$me=[Security.Principal.WindowsIdentity]::GetCurrent()
if ($me.User.Value -cne $owner.Value -or ([Security.Principal.WindowsPrincipal]$me).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'OWNER_OR_ELEVATION_REJECTED' }
if (@(Get-ChildItem Env: | Where-Object { $_.Name -like 'PG*' -or $_.Name -in @('ICU_DATA','ICU_TIMEZONE_FILES_DIR','OPENSSL_CONF','OPENSSL_MODULES','SSL_CERT_FILE','SSL_CERT_DIR','XML_CATALOG_FILES','LD_PRELOAD','LD_LIBRARY_PATH','PAPER_FIXTURE_DB_PASSWORD','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','JDK_JAVA_OPTIONS','MAVEN_OPTS','MAVEN_ARGS') }).Count) { throw 'ENVIRONMENT_OVERRIDE_REJECTED' }
$pgBin='C:\Program Files\PostgreSQL\18\bin'
$privateRoot='C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60h-01'
$data=Join-Path $privateRoot 'data'
$evidence=Join-Path $privateRoot 'evidence'
$leaseFile=Join-Path $evidence 'initdb.pw'
if (Test-Path -LiteralPath $privateRoot) { throw 'DISPOSABLE_TARGET_ALREADY_EXISTS' }
$tcp=@(Get-NetTCPConnection -ErrorAction Stop)
if (@($tcp | Where-Object LocalPort -in @(55434,55437)).Count) { throw 'PORT_IN_USE' }
if (Test-Path -LiteralPath 'C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\data\postmaster.pid') { throw 'OWNER_MANUAL_ATTEMPT_ACTIVE' }

$initializer='C:\Users\Chandram K\AppData\Local\KiteSourcePreservation-14.60b-01\ignored\local-initialization-14.59rb\Initialize-FreshLocalCluster.ps1'
Assert-PacketHash $initializer 'B9157EF47F699D87930C6C75AF4F9F82155055C1049DCE8F1E42F2380FBEF1BF'
$tokens=$null; $parseErrors=$null
$ast=[Management.Automation.Language.Parser]::ParseFile($initializer,[ref]$tokens,[ref]$parseErrors)
if (@($parseErrors).Count) { throw 'PRIVATE_HELPER_PARSE_FAILED' }
foreach ($name in @('NoReparse','PrivateAcl','NewPrivateDirectory','NewPrivateFile','WritePrivate')) {
    . (Get-PrivateHelper $ast $name)
}
NoReparse ([IO.Path]::GetDirectoryName($privateRoot))
$binPins=@{
    'pg_ctl.exe'='329DACA106CAB8F02ABE15B3A2EA9D833C60F94995D57A54161C218A940F9193'
    'pg_controldata.exe'='F82B31E5CB116BB7BB4EF1594F1D65F70C4111BA045D646C96AF08B500987EE6'
    'postgres.exe'='8B8BF5D400487159E3E117053D3F5A89FAD0C740B310A3AC69E5720CE4F818E1'
    'initdb.exe'='D59423EA6106821670EA7289B6D5476FEB8741D5FDC8537DE25F22DDA1F13532'
}
foreach ($name in $binPins.Keys) {
    $file=Join-Path $pgBin $name
    NoReparse $file
    if ((Get-Item -LiteralPath $file).VersionInfo.FileVersion -cne '18.6') { throw 'PG_VERSION_REJECTED' }
    Assert-PacketHash $file $binPins[$name]
}
$support=Join-Path $repo 'apps/trading-core/target/local-initialization-14.59rb/support-comparison.csv'
Assert-PacketHash $support '1260863F52D7CD772EF968D7E63F11C23092643C705547D854B003121610F2B7'
$pins=@(Import-Csv -LiteralPath $support)
if ($pins.Count -ne 775) { throw 'SUPPORT_INVENTORY_REJECTED' }
foreach ($row in $pins) {
    if ($row.Path -match '(^|/)\.\.(/|$)|[:\\]' -or $row.Match -cne 'True' -or $row.ReferenceSHA256 -cne $row.InstalledSHA256) { throw 'SUPPORT_PIN_REJECTED' }
    $file=Join-Path ([IO.Path]::GetDirectoryName($pgBin)) $row.Path
    NoReparse $file
    Assert-PacketHash $file $row.ReferenceSHA256
}

. (Join-Path $controlDir 'Invoke-DisposableMaven-1460j.ps1')
$null=New-DisposableMavenStartInfo '0000000000000000000' (Join-Path $evidence 'failsafe-reports')
if ($Mode -ceq 'Verify') { Write-Output 'DISPOSABLE_PACKET_VERIFIED_STARTUP_COUNT_0'; return }
$deadline=[datetime]::UtcNow.AddMinutes(30)
Import-Module (Join-Path $controlDir 'NativeClient.psm1') -Force
. (Join-Path $controlDir 'Test-DisposableTargetIdentity-1460j.ps1')
. (Join-Path $controlDir 'Initialize-DisposableCredential-1460j.ps1')

NewPrivateDirectory $privateRoot
NewPrivateDirectory $evidence
WritePrivate (Join-Path $evidence 'approval.json') ([Text.Encoding]::UTF8.GetBytes((@{
    Reference=$Approval; SealSha256=$SealSha256; DeadlineUtc=$deadline.ToString('O')
} | ConvertTo-Json -Compress)))
Invoke-OneDisposableRun
