#Requires -Version 7.2
function Invoke-EodOwnershipV27RuntimeAdmissionNative55446 {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string] $OwnerRoot,
        [Parameter(Mandatory)][ValidatePattern('^[0-9A-F]{64}$')][string] $ManifestSHA256,
        [Parameter(Mandatory)][string] $JavaPath,
        [Parameter(Mandatory)][System.Collections.IDictionary] $Evidence
    )

    Set-StrictMode -Version Latest
    $ErrorActionPreference = 'Stop'
    $prefix = 'EOD_OWNERSHIP_V27_ADMISSION_55446'
    $receiptFormat = 'EodOwnershipV27RuntimeAdmissionNativeReceipt/v1'
    $port = 55446
    $systemID = $Evidence.Pins.TargetSystemIdentifier
    $stoppedControl = $Evidence.Pins.StoppedControlSHA256
    $baseline = $Evidence.Baseline.Manifest
    $baselineDirectory = $Evidence.Paths.Baseline
    $data = $Evidence.Paths.Data
    $bin = $Evidence.Paths.Bin
    $configPins = $Evidence.GrantManifest.StoppedConfigFiles
    $hbaSeal = $configPins['pg_hba.conf']
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $targetRoot = [IO.Path]::GetDirectoryName($OwnerRoot)
    $execution = Join-Path $OwnerRoot 'execution'
    $lib = Join-Path $OwnerRoot 'lib'
    $postgres = Join-Path $bin 'postgres.exe'
    $pgctl = Join-Path $bin 'pg_ctl.exe'
    $hbaName = 'pg_hba.runtime-admission.conf'
    $nativeName = 'Invoke-EodOwnershipV27RuntimeAdmissionNative55446.ps1'
    $javaName = 'EodOwnershipV27RuntimeAdmissionOwner55446.java'
    $javaSource = Join-Path $OwnerRoot $javaName
    $admissionPath = Join-Path $OwnerRoot $hbaName
    $admissionBytes = [byte[]](Get-EodOwnershipV27RuntimeAdmissionHbaBytes55446)
    $admissionSeal = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($admissionBytes))
    $nativeHba = $admissionPath.Replace('\', '/')
    $options = @('-h', '127.0.0.1', '-p', [string]$port,
        '-c', 'unix_socket_directories=', '-c', 'default_transaction_read_only=on',
        '-c', 'fsync=on', '-c', 'full_page_writes=on', '-c', 'synchronous_commit=on',
        '-c', 'timezone=UTC', '-c', 'log_timezone=UTC', '-c', 'logging_collector=off',
        '-c', 'log_statement=none', '-c', 'log_min_error_statement=panic',
        '-c', "hba_file=$nativeHba")
    $configNames = @('PG_VERSION','postgresql.conf','postgresql.auto.conf','pg_hba.conf','pg_ident.conf')

    function Assert-Local([string]$Path, [bool]$Directory = $false) {
        $full = [IO.Path]::GetFullPath($Path)
        if ($full -cnotmatch '^[A-Za-z]:[\\/]' -or $full -ine $Path.Replace('/', '\')) {
            throw 'LOCAL_CANONICAL_PATH_REQUIRED'
        }
        $item = Get-Item -LiteralPath $full -Force
        if ($item.PSIsContainer -ne $Directory) { throw 'PATH_KIND' }
        while ($item) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'REPARSE_PATH' }
            $item = if ($item -is [IO.FileInfo]) { $item.Directory } else { $item.Parent }
        }
        return $full
    }

    function Get-Digest([string]$Path) {
        return (Get-FileHash -LiteralPath (Assert-Local $Path) -Algorithm SHA256).Hash
    }

    function Read-SealedJson([string]$Path, [string]$ExpectedHash) {
        $bytes = [IO.File]::ReadAllBytes((Assert-Local $Path))
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -cne $ExpectedHash) {
            throw 'INPUT_DIGEST_MISMATCH'
        }
        return $utf8.GetString($bytes) | ConvertFrom-Json -AsHashtable -Depth 16
    }

    function Assert-Hash([string]$Path, [string]$ExpectedHash) {
        if ($ExpectedHash -cnotmatch '^[0-9A-F]{64}$' -or (Get-Digest $Path) -cne $ExpectedHash) {
            throw 'INPUT_DIGEST_MISMATCH'
        }
    }

    function Assert-NativeImage([string]$Name) {
        $path = Assert-Local (Join-Path $bin $Name)
        Assert-Hash $path $baseline.nativeExecutables[$Name]
        return $path
    }

    function Assert-TargetConfigs([string] $CurrentHba = $hbaSeal) {
        if ($baseline.files['pg_hba.conf'] -cne $hbaSeal -or $nativeHba -cnotmatch '^[A-Za-z]:/[A-Za-z0-9_./-]+$') {
            throw 'HBA_SCOPE'
        }
        foreach ($name in $configNames) {
            $pin = if ($name -ceq 'pg_hba.conf') { $CurrentHba } else { $configPins[$name] }
            Assert-Hash (Join-Path $data $name) $pin
        }
        Assert-Hash (Join-Path $baselineDirectory 'pg_hba.conf') $hbaSeal
        Assert-Hash $admissionPath $admissionSeal
        foreach ($name in @('recovery.signal','standby.signal')) {
            if (Test-Path -LiteralPath (Join-Path $data $name)) { throw 'RECOVERY_SIGNAL_PRESENT' }
        }
    }

    function Assert-JavaPayload {
        $runtimeNames = @('bin/java.exe','bin/server/jvm.dll','lib/modules')
        $javaHome = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'Java/jdk-21.0.12.1'
        if ($JavaPath -ine (Join-Path $javaHome 'bin/java.exe')) { throw 'NATIVE_JAVA_PATH_SCOPE' }
        Assert-V27GrantNames @($ownerBinding.JavaFiles.Keys) $runtimeNames
        foreach ($name in $runtimeNames) {
            if ($ownerBinding.JavaFiles[$name] -cne $Evidence.GrantManifest.JavaFiles[$name]) { throw 'NATIVE_JAVA_IMAGE_SCOPE' }
            Assert-Hash (Join-Path $javaHome $name) $ownerBinding.JavaFiles[$name]
        }
        $jarMembers = @($Evidence.GrantManifest.Files.Keys | Where-Object { $_ -clike 'lib/*' })
        $expected = @('A.ps1',$nativeName,$javaName,$hbaName) + $jarMembers
        Assert-V27GrantNames @($ownerBinding.Files.Keys) $expected
        Assert-V27GrantNames @(Get-ChildItem -LiteralPath (Assert-Local $lib $true) -Force -Name) @(
            $jarMembers | ForEach-Object { [IO.Path]::GetFileName($_) })
        foreach ($name in $jarMembers) {
            if ($ownerBinding.Files[$name] -cne $Evidence.GrantManifest.Files[$name]) { throw 'NATIVE_JAVA_LIBRARY_SCOPE' }
        }
        foreach ($name in $expected) { Assert-Hash (Join-Path $OwnerRoot $name) $ownerBinding.Files[$name] }
    }

    function Assert-RetainedEvidence {
        $current = Read-EodOwnershipV27RuntimeAdmissionEvidence55446 $targetRoot
        foreach ($name in @('GrantManifestSHA256','GrantBeginSHA256','GrantExitSHA256','StoppedControlSHA256')) {
            if ($current.Pins[$name] -cne $Evidence.Pins[$name]) { throw 'GRANT_EVIDENCE_CHANGED' }
        }
    }

    function Replace-HbaOnProvenStoppedTarget([byte[]]$Contents, [string]$Before, [string]$After) {
        $root = Assert-Local $data $true
        $destination = Assert-Local (Join-Path $root 'pg_hba.conf')
        $stagePath = Join-Path $root ('pg_hba.runtime-admission-' + [Guid]::NewGuid().ToString('N') + '.stage')
        $stageCreated = $false
        try {
            $stream = [IO.File]::Open($stagePath, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
            $stageCreated = $true
            try {
                $stream.Write($Contents, 0, $Contents.Length)
                $stream.Flush($true)
            } finally { $stream.Dispose() }
            Assert-Hash $stagePath $After
            Assert-CleanStop
            Assert-Hash (Join-Path $root 'global/pg_control') $afterControl
            Assert-Hash $destination $Before
            [IO.File]::Replace((Assert-Local $stagePath), (Assert-Local $destination),
                [System.Management.Automation.Language.NullString]::Value, $false)
        } finally {
            if ($stageCreated -and (Test-Path -LiteralPath $stagePath)) {
                [IO.File]::Delete((Assert-Local $stagePath))
            }
        }
    }

    function Read-Listeners {
        Get-NetTCPConnection -State Listen | Where-Object LocalPort -eq $port
    }

    function Read-ScopedProcesses {
        $pattern = '(?i)(?:^|\s)"?-D"?\s+"' + [regex]::Escape($data) + '"(?:\s|$)'
        Get-CimInstance Win32_Process -Filter "Name='postgres.exe'" -OperationTimeoutSec 5 |
            Where-Object { $_.CommandLine -and $_.CommandLine.Replace('/', '\') -match $pattern }
    }

    function Assert-Control([string]$State) {
        $controlTool = Assert-NativeImage 'pg_controldata.exe'
        $control = @(& $controlTool (Assert-Local $data $true) 2>$null)
        if ($LASTEXITCODE -ne 0) { throw 'CONTROL_UNAVAILABLE' }
        foreach ($pattern in @("^Database cluster state:\s+$State\s*$",
                '^Catalog version number:\s+202506291\s*$', '^Data page checksum version:\s+1\s*$',
                "^Database system identifier:\s+$systemID\s*$")) {
            if (@($control | Where-Object { $_ -cmatch $pattern }).Count -ne 1) { throw 'CONTROL_SCOPE' }
        }
    }

    function Read-OptionTokens([string]$Path) {
        $line = [IO.File]::ReadAllText((Assert-Local $Path)).Trim()
        foreach ($item in [regex]::Matches($line, '"([^"]*)"|([^\s"]+)')) {
            if ($item.Groups[1].Success) { $item.Groups[1].Value } else { $item.Groups[2].Value }
        }
    }

    function Open-OwnedPostmaster([DateTimeOffset]$Started, [bool]$Ready) {
        $lines = @(Get-Content -LiteralPath (Assert-Local (Join-Path $data 'postmaster.pid')) -TotalCount 8)
        if ($lines.Count -lt 6 -or $lines[0] -cnotmatch '^[1-9][0-9]{0,8}$' -or
            $lines[1].Replace('/', '\') -ine $data -or $lines[2] -cnotmatch '^[0-9]{1,12}$' -or
            [long]$lines[2] -lt $Started.ToUnixTimeSeconds() -or [long]$lines[2] -gt [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() -or
            $lines[3] -cne [string]$port -or $lines[5] -cne '127.0.0.1' -or
            ($Ready -and ($lines.Count -lt 8 -or $lines[7].Trim() -cne 'ready'))) { throw 'POSTMASTER_PID_SCOPE' }
        $candidates = @(Read-ScopedProcesses)
        if ($candidates.Count -ne 1 -or [int]$candidates[0].ProcessId -ne [int]$lines[0]) { throw 'POSTMASTER_PROCESS_COUNT' }
        $process = [Diagnostics.Process]::GetProcessById([int]$lines[0])
        try {
            [void]$process.SafeHandle
            if ($process.HasExited -or $process.SessionId -ne $session -or $process.MainModule.FileName -ine $postgres -or
                $process.StartTime.ToUniversalTime() -lt $Started.UtcDateTime.AddSeconds(-1) -or
                [Math]::Abs(([DateTimeOffset]::new($process.StartTime.ToUniversalTime()).ToUnixTimeSeconds() - [long]$lines[2])) -gt 2) {
                throw 'POSTMASTER_PROCESS_SCOPE'
            }
            $owner = Invoke-CimMethod -InputObject $candidates[0] -MethodName GetOwnerSid -OperationTimeoutSec 5
            if ($owner.ReturnValue -ne 0 -or $owner.Sid -cne $ownerSid) { throw 'POSTMASTER_OWNER_SCOPE' }
            if ($Ready) {
                [string[]]$tokens = @(Read-OptionTokens (Join-Path $data 'postmaster.opts'))
                $dataOption = [Array]::IndexOf($tokens, '-D')
                if ($dataOption -lt 1 -or $tokens.Count -ne ($dataOption + 2 + $options.Count) -or
                    (($tokens[0..($dataOption - 1)] -join ' ').Replace('/', '\')) -ine $postgres -or
                    $tokens[$dataOption + 1].Replace('/', '\') -ine $data) { throw 'POSTMASTER_OPTIONS_SCOPE' }
                for ($i = 0; $i -lt $options.Count; $i++) {
                    if ($tokens[$dataOption + 2 + $i] -cne $options[$i]) { throw 'POSTMASTER_OPTIONS_CHANGED' }
                }
            }
            $listeners = @(Read-Listeners)
            if (($Ready -and $listeners.Count -ne 1) -or
                @($listeners | Where-Object { $_.LocalAddress -cne '127.0.0.1' -or $_.OwningProcess -ne $process.Id }).Count) {
                throw 'POSTMASTER_LISTENER_SCOPE'
            }
            $foreignListeners = @(Get-NetTCPConnection -State Listen |
                Where-Object { $_.OwningProcess -eq $process.Id -and $_.LocalPort -ne $port })
            if ($foreignListeners.Count) { throw 'POSTMASTER_EXTRA_LISTENER' }
            $retained = $process
            $process = $null
            return $retained
        } finally { if ($process) { $process.Dispose() } }
    }

    function Assert-CleanStop {
        if ((Test-Path -LiteralPath (Join-Path $data 'postmaster.pid')) -or @(Read-Listeners).Count -or
            @(Read-ScopedProcesses).Count) { throw 'STOP_NOT_CONFIRMED' }
        Assert-Control 'shut down'
    }

    function Write-Receipt([string] $Directory, [string] $Name, [object] $Detail) {
        $file = Join-Path (Assert-Local $Directory $true) $Name
        $record = [ordered]@{
            Format = $receiptFormat; Kind = $Name; ManifestSHA256 = $ManifestSHA256
            GrantManifestSHA256 = $Evidence.Pins.GrantManifestSHA256
            GrantBeginSHA256 = $Evidence.Pins.GrantBeginSHA256; GrantExitSHA256 = $Evidence.Pins.GrantExitSHA256
            BaselineManifestSHA256 = $Evidence.GrantManifest.BaselineManifestSHA256
            NoMatchEvidenceSHA256 = $Evidence.GrantManifest.NoMatchEvidenceSHA256
            OriginalGrantManifestSHA256 = $Evidence.GrantManifest.OriginalGrantManifestSHA256
            Port = $port; LauncherPID = $PID; SystemIdentifier = $systemID
            RecordedUtc = [DateTime]::UtcNow.ToString('O'); Detail = $Detail
        }
        $bytes = $utf8.GetBytes(($record | ConvertTo-Json -Compress -Depth 9) + "`n")
        $stream = [IO.File]::Open($file, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::Read)
        try {
            $stream.Write($bytes, 0, $bytes.Length)
            $stream.Flush($true)
        } finally { $stream.Dispose() }
        return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    }

    function New-NativeState {
        return [ordered]@{ Calls = 0; PID = $null; TimedOut = $false; ExitObserved = $false
            ExitCode = $null; AttemptSHA256 = $null; ExitSHA256 = $null }
    }

    function Invoke-OneProcess([string]$Kind, [string]$Executable, [string[]]$Arguments, [int]$Seconds,
        [System.Collections.IDictionary]$Native) {
        if ($Native.Calls -ne 0 -or $Native.AttemptSHA256) { throw 'NATIVE_ATTEMPT_BUDGET' }
        $info = [Diagnostics.ProcessStartInfo]::new()
        $info.FileName = Assert-Local $Executable
        $info.UseShellExecute = $false
        $info.CreateNoWindow = $false
        $info.WorkingDirectory = $execution
        foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
        foreach ($variable in @($info.Environment.Keys)) {
            if ($variable -imatch '^PG' -or
                $variable -in @('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'JDK_JAVAC_OPTIONS', 'CLASSPATH')) {
                [void]$info.Environment.Remove($variable)
            }
        }
        $Native.AttemptSHA256 = Write-Receipt $execution "$Kind-attempt.json" @{
            WaitSeconds = $Seconds; InheritedConsole = $true; AttemptBudget = 1
        }
        Write-Host ("${prefix}_{0}_ATTEMPT SHA256={1}" -f $Kind.ToUpperInvariant(), $Native.AttemptSHA256)
        $child = $null
        try {
            $Native.Calls = 1
            $child = [Diagnostics.Process]::Start($info)
            if (!$child) { throw 'PROCESS_CREATION' }
            [void]$child.SafeHandle
            $Native.PID = $child.Id
            if (!$child.WaitForExit($Seconds * 1000)) {
                $Native.TimedOut = $true
                if (!$child.HasExited) { $child.Kill($false) }
                if (!$child.WaitForExit(5000)) { throw 'PROCESS_EXIT_UNCONFIRMED' }
            }
            $Native.ExitObserved = $true
            $Native.ExitCode = $child.ExitCode
            if ($Native.TimedOut -or $Native.ExitCode -ne 0) { throw 'PROCESS_NON_SUCCESS' }
        } finally {
            if ($child) { $child.Dispose() }
            $Native.ExitSHA256 = Write-Receipt $execution "$Kind-exit.json" $Native
            Write-Host ("${prefix}_{0}_EXIT Observed={1} Code={2} SHA256={3}" -f $Kind.ToUpperInvariant(),
                $Native.ExitObserved, $Native.ExitCode, $Native.ExitSHA256)
        }
    }

    $stage = 'NATIVE_INPUTS'
    $failedStage = $null
    $cleanupFailed = $false
    $receiptDirectory = $false
    $startTime = $null
    $server = $null
    $serverPID = $null
    $cleanStop = $false
    $afterControl = $null
    $protectedPreserved = $false
    $start = New-NativeState
    $java = New-NativeState
    $stop = New-NativeState
    try {
        if ((Assert-Local $OwnerRoot $true) -ine $PSScriptRoot -or
            [IO.Path]::GetFileName($targetRoot) -cne 'target' -or
            [IO.Path]::GetFileName($OwnerRoot) -cne 'v27-a1' -or
            $Evidence.GrantRoot -ine (Join-Path $targetRoot 'v27-g2') -or
            $data -ine (Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteEodOwnershipV27Baseline-01/data') -or
            $bin -ine (Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'PostgreSQL/18/bin')) { throw 'NATIVE_TARGET_SCOPE' }
        $ownerBinding = Read-SealedJson (Join-Path $OwnerRoot 'manifest.json') $ManifestSHA256
        if ($ownerBinding.Format -cne 'EodOwnershipV27RuntimeAdmissionOwnerBinding/v1' -or
            $ownerBinding.PacketName -cne 'v27-a1' -or $ownerBinding.Port -ne $port -or
            $ownerBinding.TargetSystemIdentifier -cne $systemID -or $ownerBinding.StoppedControlSHA256 -cne $stoppedControl -or
            $ownerBinding.AdmissionHbaSHA256 -cne $admissionSeal -or $ownerBinding.Files[$hbaName] -cne $admissionSeal -or
            $ownerBinding.GrantManifestSHA256 -cne $Evidence.Pins.GrantManifestSHA256 -or
            $ownerBinding.GrantBeginSHA256 -cne $Evidence.Pins.GrantBeginSHA256 -or
            $ownerBinding.GrantExitSHA256 -cne $Evidence.Pins.GrantExitSHA256 -or
            $ownerBinding.StartupAuthorized -cne $false -or $ownerBinding.RoleActivationAuthorized -cne $false -or
            $ownerBinding.GrantChangesAllowed -cne $false -or $ownerBinding.MigrationsAllowed -cne $false) {
            throw 'NATIVE_ADMISSION_SCOPE'
        }

        $stage = 'NATIVE_OWNER_CONSOLE'
        $process = [Diagnostics.Process]::GetCurrentProcess()
        $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
        try {
            if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or
                $identity.User.Value -cne $ownerBinding.OwnerSid -or $identity.User.Value -cne $Evidence.Baseline.OwnerManifest.OwnerSid -or
                ([Security.Principal.WindowsPrincipal]::new($identity)).IsInRole(
                    [Security.Principal.WindowsBuiltInRole]::Administrator) -or
                ![Environment]::UserInteractive -or $Host.Name -cne 'ConsoleHost' -or $process.SessionId -le 0 -or
                [Console]::IsInputRedirected -or [Console]::IsOutputRedirected -or [Console]::IsErrorRedirected -or
                $process.MainModule.FileName -ine $ownerBinding.PowerShellPath -or
                $ownerBinding.PowerShellSHA256 -cne $Evidence.GrantManifest.PowerShellSHA256) { throw 'NATIVE_CONSOLE_SCOPE' }
            Assert-Hash $process.MainModule.FileName $ownerBinding.PowerShellSHA256
            $session = $process.SessionId
            $ownerSid = $identity.User.Value
        } finally {
            $identity.Dispose()
            $process.Dispose()
        }

        $stage = 'STOPPED_TARGET'
        Assert-JavaPayload
        foreach ($name in @('postgres.exe','pg_ctl.exe','pg_controldata.exe')) { [void](Assert-NativeImage $name) }
        Assert-V27GrantNames @($configPins.Keys) $configNames
        Assert-TargetConfigs
        Assert-CleanStop
        Assert-Hash (Join-Path $data 'global/pg_control') $stoppedControl
        $oldHbaBytes = [IO.File]::ReadAllBytes((Assert-Local (Join-Path $baselineDirectory 'pg_hba.conf')))
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($oldHbaBytes)) -cne $hbaSeal) { throw 'HBA_BASELINE_CHANGED' }

        $stage = 'PRE_CLAIM_PROTECTION'
        Assert-RetainedEvidence
        if ((Test-Path -LiteralPath $execution) -or (Test-Path -LiteralPath (Join-Path $OwnerRoot 'execution.claim.json'))) {
            throw 'ATTEMPT_NOT_FRESH'
        }
        $stage = 'CLAIM'
        [void](Write-Receipt $OwnerRoot 'execution.claim.json' @{
            StartupBudget = 1; JavaBudget = 1; ShutdownBudget = 1; HbaInstallBudget = 1
        })
        [void](New-Item -ItemType Directory -Path $execution)
        [void](Assert-Local $execution $true)
        $receiptDirectory = $true
        $begin = Write-Receipt $execution 'begin.json' @{
            FirstAttempt = $true; ControlBeforeSHA256 = $stoppedControl; ConfigurationSHA256 = $configPins
            TemporaryHbaSHA256 = $admissionSeal
        }
        Write-Host "$($prefix)_LAUNCHER_BEGIN SHA256=$begin"

        $stage = 'NATIVE_START'
        [void](Assert-NativeImage 'postgres.exe')
        [void](Assert-NativeImage 'pg_ctl.exe')
        Assert-TargetConfigs
        Assert-CleanStop
        Assert-Hash (Join-Path $data 'global/pg_control') $stoppedControl
        $logPath = Join-Path $execution 'server.log'
        if (Test-Path -LiteralPath $logPath) { throw 'NEW_SERVER_LOG_REQUIRED' }
        $startTime = [DateTimeOffset]::UtcNow
        Invoke-OneProcess 'start' $pgctl @('start','-D',$data,'-p',$postgres,'-o',($options -join ' '),
            '-l',$logPath,'-w','-t','45') 55 $start

        $stage = 'OWNED_POSTMASTER'
        $server = Open-OwnedPostmaster $startTime $true
        $serverPID = $server.Id
        Assert-Control 'in production'
        Assert-TargetConfigs
        Assert-EodOwnershipV27GrantProtected55446 $targetRoot $Evidence.Baseline.OwnerManifest
        [void](Write-Receipt $execution 'postmaster.json' @{
            PID = $serverPID; Session = $session; CreatedUtc = $server.StartTime.ToUniversalTime().ToString('O')
            OnlyLoopback = $true; TemporaryHbaSHA256 = $admissionSeal
        })

        $stage = 'JAVA_ADMISSION'
        Assert-Hash (Join-Path $OwnerRoot 'manifest.json') $ManifestSHA256
        Assert-JavaPayload
        Invoke-OneProcess 'java' $JavaPath @('-cp',(Join-Path $lib '*'),$javaSource,'Execute',
            $baselineDirectory,$Evidence.GrantRoot,$admissionPath) 240 $java
    } catch {
        $failedStage = $stage
    } finally {
        if ($start.Calls) {
            try {
                if (!$start.ExitObserved) { throw 'START_CLIENT_EXIT_UNCONFIRMED' }
                if ($java.Calls -and !$java.ExitObserved) { throw 'JAVA_EXIT_UNCONFIRMED' }
                if (!$server -and (Test-Path -LiteralPath (Join-Path $data 'postmaster.pid'))) {
                    $server = Open-OwnedPostmaster $startTime $false
                    $serverPID = $server.Id
                }
                if ($server -and !$server.HasExited) {
                    $current = Open-OwnedPostmaster $startTime $false
                    try {
                        if ($current.Id -ne $server.Id -or $current.StartTime -ne $server.StartTime -or $server.HasExited) {
                            throw 'POSTMASTER_CHANGED'
                        }
                        [void](Assert-NativeImage 'pg_ctl.exe')
                        Invoke-OneProcess 'stop' $pgctl @('stop','-D',$data,'-m','fast','-w','-t','45') 55 $stop
                        if (!$server.WaitForExit(5000)) { throw 'POSTMASTER_EXIT_UNCONFIRMED' }
                    } finally { $current.Dispose() }
                }
                Assert-CleanStop
                $afterControl = Get-Digest (Join-Path $data 'global/pg_control')
                $cleanStop = $true
            } catch { $cleanupFailed = $true }
            finally { if ($server) { $server.Dispose() } }
        }
    }

    if ($receiptDirectory) {
        $configsPreserved = $false
        $hbaAfter = $null
        $installReceipt = $null
        $hbaRestored = $false
        try {
            Assert-TargetConfigs
            $hbaAfter = $hbaSeal
            $configsPreserved = $true
        } catch {
            if (!$failedStage) { $failedStage = 'FINAL_CONFIGURATION' }
        }
        try { Assert-RetainedEvidence; $protectedPreserved = $true } catch {
            if (!$failedStage) { $failedStage = 'FINAL_PROTECTION' }
        }
        $javaVerified = $java.Calls -eq 1 -and $java.ExitObserved -and !$java.TimedOut -and $java.ExitCode -eq 0
        $readyToInstall = !$failedStage -and !$cleanupFailed -and $cleanStop -and $configsPreserved -and $protectedPreserved -and
            $start.Calls -eq 1 -and $start.ExitObserved -and !$start.TimedOut -and $start.ExitCode -eq 0 -and $javaVerified -and
            $stop.Calls -eq 1 -and $stop.ExitObserved -and !$stop.TimedOut -and $stop.ExitCode -eq 0
        if ($readyToInstall) {
            $publishStage = 'HBA_INSTALL'
            try {
                $installReceipt = Write-Receipt $execution 'hba-install-attempt.json' @{
                    ControlAfterSHA256 = $afterControl; HbaBeforeSHA256 = $hbaSeal
                    TemporaryHbaSHA256 = $admissionSeal; CleanStop = $true; JavaExitCode = 0; AttemptBudget = 1
                }
                Assert-TargetConfigs
                Replace-HbaOnProvenStoppedTarget $admissionBytes $hbaSeal $admissionSeal
                $publishStage = 'HBA_READBACK'
                Assert-TargetConfigs $admissionSeal
                Assert-CleanStop
                Assert-Hash (Join-Path $data 'global/pg_control') $afterControl
                $hbaAfter = Get-Digest (Join-Path $data 'pg_hba.conf')
                if ($hbaAfter -cne $admissionSeal) { throw 'HBA_READBACK_SCOPE' }
                $publishStage = 'FINAL_PROTECTION'
                $protectedPreserved = $false
                Assert-RetainedEvidence
                $protectedPreserved = $true
                $publishStage = 'EXIT_RECEIPT'
                $hash = Write-Receipt $execution 'exit.json' @{
                    Outcome = 'RUNTIME_ADMISSION_VERIFIED_CLEAN_STOP'; FailureStage = $null; CleanupFailed = $false
                    CleanStop = $true; ProtectedPreserved = $true; OtherConfigurationPreserved = $true
                    PostmasterPID = $serverPID; ControlBeforeSHA256 = $stoppedControl; ControlAfterSHA256 = $afterControl
                    HbaBeforeSHA256 = $hbaSeal; HbaAfterSHA256 = $hbaAfter; HbaInstalled = $true
                    TemporaryHbaSHA256 = $admissionSeal; HbaInstallAttemptSHA256 = $installReceipt
                    EffectiveRuntimeAdmissionVerified = $true; BothScramLoginsVerified = $true; GrantsUnchanged = $true; MigrationHistoryUnchanged = $true
                    Start = $start; Java = $java; Stop = $stop
                }
            } catch {
                $failedStage = $publishStage
                try {
                    $hbaAfter = Get-Digest (Join-Path $data 'pg_hba.conf')
                    if ($hbaAfter -ceq $admissionSeal) {
                        Replace-HbaOnProvenStoppedTarget $oldHbaBytes $admissionSeal $hbaSeal
                        $hbaAfter = Get-Digest (Join-Path $data 'pg_hba.conf')
                        if ($hbaAfter -cne $hbaSeal) { throw 'HBA_RESTORE_UNVERIFIED' }
                        $hbaRestored = $true
                    } elseif ($hbaAfter -cne $hbaSeal) { throw 'HBA_SCOPE_CHANGED' }
                } catch { $cleanupFailed = $true }
            }
            if (!$failedStage) {
                Write-Host "${prefix}_LAUNCHER_RECEIPT Outcome=RUNTIME_ADMISSION_VERIFIED_CLEAN_STOP SHA256=$hash"
                return 0
            }
        }
        if (!$failedStage) { $failedStage = 'CLEANUP' }
        $runtimeCatalogStatus = if ($javaVerified) { 'ACTIVE_VERIFIED_BEFORE_SHUTDOWN' }
            elseif ($java.Calls) { 'UNKNOWN_AFTER_JAVA' } else { 'NOT_ATTEMPTED' }
        try {
            $hash = Write-Receipt $execution 'exit.json' @{
                Outcome = 'RUNTIME_ADMISSION_UNVERIFIED'; FailureStage = $failedStage; CleanupFailed = $cleanupFailed
                CleanStop = $cleanStop; ProtectedPreserved = $protectedPreserved
                PostmasterPID = $serverPID; ControlBeforeSHA256 = $stoppedControl; ControlAfterSHA256 = $afterControl
                HbaBeforeSHA256 = $hbaSeal; HbaAfterSHA256 = $hbaAfter
                RetainedHbaScope = if ($hbaAfter -ceq $hbaSeal) { 'HISTORICAL' }
                    elseif ($hbaAfter -ceq $admissionSeal) { 'ADMISSION' } else { 'UNVERIFIED' }
                HbaRestoredAfterFailure = $hbaRestored; TemporaryHbaSHA256 = $admissionSeal
                HbaInstallAttemptSHA256 = $installReceipt; EffectiveRuntimeAdmissionVerified = $false
                RuntimeCatalogStatus = $runtimeCatalogStatus
                Start = $start; Java = $java; Stop = $stop
            }
            Write-Host "${prefix}_LAUNCHER_RECEIPT Outcome=RUNTIME_ADMISSION_UNVERIFIED SHA256=$hash"
        } catch {
            Write-Host "${prefix}_EXIT_RECEIPT_ERROR Stage=EXIT_RECEIPT"
        }
    }
    if (!$failedStage) { $failedStage = 'CLEANUP' }
    Write-Host "${prefix}_LAUNCHER_ERROR Stage=$failedStage"
    return 2
}

