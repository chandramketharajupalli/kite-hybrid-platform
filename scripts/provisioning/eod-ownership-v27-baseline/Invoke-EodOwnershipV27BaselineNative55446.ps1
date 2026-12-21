#Requires -Version 7.2
function Invoke-EodOwnershipV27BaselineNative55446 {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$OwnerRoot,
        [Parameter(Mandatory)][string]$BaselineRoot,
        [Parameter(Mandatory)][ValidatePattern('^[0-9A-F]{64}$')][string]$ManifestSHA256,
        [Parameter(Mandatory)][string]$JavaPath,
        [Parameter(Mandatory)][scriptblock]$ProtectionCheck
    )

    Set-StrictMode -Version Latest
    $ErrorActionPreference = 'Stop'
    $baselineSeal = '36C4379B7B61DE8F0B1526A262A44F41DA71A823C4F49FE80210F8DDF2AB3FC3'
    $baselinePacket = 'eod-ownership-v27-baseline-packet-55446-v1'
    $prefix = 'EOD_OWNERSHIP_V27_BASELINE_55446'
    $port = 55446
    $administrator = 'eod_ownership_v27_bootstrap'
    $database = 'eod_ownership_v27_baseline'
    $databaseOwner = 'eod_ownership_v27_owner'
    $producer = 'eod_ownership_v27_producer'
    $reader = 'eod_ownership_v27_reader'
    $localAppData = [Environment]::GetFolderPath('LocalApplicationData')
    $programFiles = [Environment]::GetFolderPath('ProgramFiles')
    $privateRoot = Join-Path $localAppData 'KiteEodOwnershipV27Baseline-01'
    $data = Join-Path $privateRoot 'data'
    $bin = Join-Path $programFiles 'PostgreSQL/18/bin'
    $execution = Join-Path $OwnerRoot 'execution'
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $nativeNames = @('initdb.exe', 'postgres.exe', 'pg_ctl.exe', 'pg_controldata.exe', 'psql.exe')
    $options = @('-h', '127.0.0.1', '-p', [string]$port,
        '-c', 'unix_socket_directories=', '-c', 'default_transaction_read_only=on',
        '-c', 'fsync=on', '-c', 'full_page_writes=on', '-c', 'synchronous_commit=on',
        '-c', 'timezone=UTC', '-c', 'log_timezone=UTC', '-c', 'logging_collector=off',
        '-c', 'log_statement=none', '-c', 'log_min_error_statement=panic')
    $postgres = Join-Path $bin 'postgres.exe'
    $pgctl = Join-Path $bin 'pg_ctl.exe'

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

    function Read-CheckedBytes([string]$Path, [string]$ExpectedHash) {
        $bytes = [IO.File]::ReadAllBytes((Assert-Local $Path))
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -cne $ExpectedHash) {
            throw 'INPUT_DIGEST_MISMATCH'
        }
        return ,$bytes
    }

    function Assert-NativeImage([string]$Name) {
        $path = Assert-Local (Join-Path $bin $Name)
        if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -cne $baseline.nativeExecutables[$Name]) {
            throw 'NATIVE_IMAGE_MISMATCH'
        }
        return $path
    }

    function Read-OwnerConsole {
        $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
        $process = [Diagnostics.Process]::GetCurrentProcess()
        try {
            if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or
                $identity.User.Value -cne $ownerBinding.OwnerSid -or
                ([Security.Principal.WindowsPrincipal]::new($identity)).IsInRole(
                    [Security.Principal.WindowsBuiltInRole]::Administrator) -or
                ![Environment]::UserInteractive -or $Host.Name -cne 'ConsoleHost' -or
                $process.SessionId -le 0 -or [Console]::IsInputRedirected -or
                [Console]::IsOutputRedirected -or [Console]::IsErrorRedirected -or
                $process.MainModule.FileName -ine $ownerBinding.PowerShellPath) {
                throw 'NATIVE_CONSOLE_SCOPE'
            }
            [void](Read-CheckedBytes $process.MainModule.FileName $ownerBinding.PowerShellSHA256)
            return $process.SessionId
        } finally {
            $process.Dispose()
            $identity.Dispose()
        }
    }

    function Assert-JavaPayload {
        $javaFiles = @($ownerBinding.Files.Keys | Where-Object { $_ -like 'lib/*' })
        $expected = @($javaFiles | ForEach-Object { Split-Path -Leaf $_ })
        $actual = @(Get-ChildItem -LiteralPath (Assert-Local $lib $true) -Force | Select-Object -ExpandProperty Name)
        if ($expected.Count -ne 9 -or $actual.Count -ne $expected.Count -or
            @(Compare-Object -CaseSensitive $expected $actual).Count) { throw 'JAVA_LIBRARY_SCOPE' }
        foreach ($name in $javaFiles + @('EodOwnershipV27BaselineOwner55446.java')) {
            $path = Assert-Local (Join-Path $OwnerRoot $name)
            if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -cne $ownerBinding.Files[$name]) {
                throw 'JAVA_PAYLOAD_CHANGED'
            }
        }
        $javaHome = [IO.Path]::GetFullPath((Join-Path (Split-Path -Parent $JavaPath) '..'))
        foreach ($name in @('bin/java.exe','bin/server/jvm.dll','lib/modules')) {
            $path = Assert-Local (Join-Path $javaHome $name)
            if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -cne $ownerBinding.JavaFiles[$name]) {
                throw 'JAVA_IMAGE_CHANGED'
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

    function Read-Control([string]$State, [string]$KnownID = '') {
        $controlTool = Assert-NativeImage 'pg_controldata.exe'
        $control = @(& $controlTool (Assert-Local $data $true) 2>$null)
        if ($LASTEXITCODE -ne 0) { throw 'CONTROL_UNAVAILABLE' }
        foreach ($pattern in @("^Database cluster state:\s+$State\s*$",
                '^Catalog version number:\s+202506291\s*$', '^Data page checksum version:\s+1\s*$')) {
            if (@($control | Where-Object { $_ -cmatch $pattern }).Count -ne 1) { throw 'CONTROL_SCOPE' }
        }
        $systemIDRows = @($control | Where-Object { $_ -cmatch '^Database system identifier:\s+[1-9][0-9]{0,18}\s*$' })
        if ($systemIDRows.Count -ne 1) { throw 'SYSTEM_IDENTIFIER_SCOPE' }
        $found = ($systemIDRows[0] -split ':', 2)[1].Trim()
        if ($KnownID -and $found -cne $KnownID) { throw 'SYSTEM_IDENTIFIER_CHANGED' }
        return $found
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
            ($Ready -and ($lines.Count -lt 8 -or $lines[7].Trim() -cne 'ready'))) {
            throw 'POSTMASTER_PID_SCOPE'
        }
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

    function Assert-CleanStop([string]$KnownID) {
        if ((Test-Path -LiteralPath (Join-Path $data 'postmaster.pid')) -or @(Read-Listeners).Count -or
            @(Read-ScopedProcesses).Count) { throw 'STOP_NOT_CONFIRMED' }
        [void](Read-Control 'shut down' $KnownID)
    }

    function Write-Receipt([string]$Directory, [string]$Name, [object]$Detail) {
        $file = Join-Path (Assert-Local $Directory $true) $Name
        $record = [ordered]@{
            Format = 'EodOwnershipV27BaselineNativeReceipt/v1'; Kind = $Name
            ManifestSHA256 = $ManifestSHA256; BaselineManifestSHA256 = $baselineSeal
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
                $variable -in @('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH')) {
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
    $systemID = $null
    $serverPID = $null
    $session = $null
    $ownerSid = $null
    $cleanStop = $false
    $protectedPreserved = $false
    $init = New-NativeState
    $start = New-NativeState
    $java = New-NativeState
    $stop = New-NativeState
    try {
        $ownerDirectory = Assert-Local $OwnerRoot $true
        $baselineDirectory = Assert-Local $BaselineRoot $true
        $packetParent = Split-Path -Parent $ownerDirectory
        $ownerPacket = Split-Path -Leaf $ownerDirectory
        if ($ownerDirectory -ine $PSScriptRoot -or (Split-Path -Leaf $packetParent) -cne 'target' -or
            $ownerPacket -cnotmatch '^eod-ownership-v27-baseline-owner-55446-[a-z0-9]+(?:-[a-z0-9]+)*$' -or
            $baselineDirectory -ine (Join-Path $packetParent $baselinePacket)) { throw 'PACKET_PATH_SCOPE' }
        $ownerBinding = $utf8.GetString((Read-CheckedBytes (Join-Path $OwnerRoot 'manifest.json') $ManifestSHA256)) |
            ConvertFrom-Json -AsHashtable -Depth 12
        if ($ownerBinding.Format -cne 'EodOwnershipV27BaselineOwnerBinding/v1' -or
            $ownerBinding.PacketName -cne $ownerPacket -or $ownerBinding.BaselinePacketName -cne $baselinePacket -or
            $ownerBinding.BaselineManifestSHA256 -cne $baselineSeal -or $ownerBinding.Port -ne $port -or
            $ownerBinding.Database -cne $database -or $ownerBinding.Owner -cne $databaseOwner -or
            $ownerBinding.Producer -cne $producer -or $ownerBinding.Reader -cne $reader -or
            $ownerBinding.OwnerSid -cnotmatch '^S-1-[0-9-]+$') {
            throw 'OWNER_BINDING_SCOPE'
        }
        foreach ($flag in @('InitAuthorized', 'StartupAuthorized', 'RoleActivationAuthorized',
                'GrantCommissioningAuthorized')) {
            if ($ownerBinding[$flag] -isnot [bool] -or $ownerBinding[$flag]) {
                throw 'OWNER_BINDING_AUTHORIZATION_SCOPE'
            }
        }
        $session = Read-OwnerConsole
        $ownerSid = $ownerBinding.OwnerSid
        $nativeMember = 'Invoke-EodOwnershipV27BaselineNative55446.ps1'
        [void](Read-CheckedBytes (Join-Path $OwnerRoot $nativeMember) $ownerBinding.Files[$nativeMember])
        $baseline = $utf8.GetString((Read-CheckedBytes (Join-Path $BaselineRoot 'manifest.json') $baselineSeal)) |
            ConvertFrom-Json -AsHashtable -Depth 16
        $target = $utf8.GetString((Read-CheckedBytes (Join-Path $BaselineRoot 'target.json') $baseline.files['target.json'])) |
            ConvertFrom-Json -AsHashtable -Depth 12
        if ($baseline.format -cne 'EodOwnershipV27BaselineManifest/v1' -or $target.format -cne 'EodOwnershipV27BaselineTarget/v1' -or
            $target.host -cne '127.0.0.1' -or $target.port -ne $port -or $target.administrator -cne $administrator -or
            $target.database -cne $database -or $target.owner -cne $databaseOwner -or
            $target.producer -cne $producer -or $target.reader -cne $reader -or
            $target.dataDirectory.Replace('/', '\') -ine $data -or $target.postgresBinDirectory.Replace('/', '\') -ine $bin -or
            $target.serverMajor -ne 18 -or $target.dataChecksumsRequired -cne $true -or
            $target.defaultTransactionReadOnly -cne $true -or $target.hbaFileRelativeToPacket -cne 'pg_hba.conf' -or
            $target.identFileRelativeToPacket -cne 'pg_ident.conf' -or
            ($target.migrationVersions -join ',') -cne '1,2,3,4,5,6,7,8,9,10,27' -or
            $target.flywayTarget -cne '27' -or
            ($target.dormantRoleAttributes -join ' ') -cne
                'NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS' -or
            $target.runtimeInitiallyNoLogin -cne $true -or $target.runtimeInitialDatabasePrivilege -cne 'CONNECT' -or
            @($target.runtimeInitialSchemaOrObjectPrivileges).Count -or $target.clusterInitialized -cne $false -or
            $null -ne $target.systemIdentifier -or $target.effectiveDatabaseRolesVerified -cne $false -or
            $target.initAuthorized -cne $false -or $target.startupAuthorized -cne $false -or
            $target.roleActivationAuthorized -cne $false -or $target.grantCommissioningAuthorized -cne $false) {
            throw 'BASELINE_TARGET_SCOPE'
        }
        foreach ($name in $nativeNames) { [void](Assert-NativeImage $name) }
        $configurationNames = @('pg_hba.conf', 'pg_ident.conf')
        $configuration = @{}
        foreach ($name in $configurationNames) {
            $configuration[$name] = Read-CheckedBytes (Join-Path $BaselineRoot $name) $baseline.files[$name]
        }
        $javaSource = Assert-Local (Join-Path $OwnerRoot 'EodOwnershipV27BaselineOwner55446.java')
        $lib = Assert-Local (Join-Path $OwnerRoot 'lib') $true
        [void](Assert-Local (Split-Path -Parent $privateRoot) $true)
        if ($JavaPath -ine (Join-Path $programFiles 'Java/jdk-21.0.12.1/bin/java.exe')) {
            throw 'JAVA_PATH_SCOPE'
        }
        [void](Assert-Local $JavaPath)
        Assert-JavaPayload

        $stage = 'FRESH_PROTECTION'
        & $ProtectionCheck | Out-Null
        $stage = 'FRESH_TARGET'
        $privateLeaf = Split-Path -Leaf $privateRoot
        if (@(Get-ChildItem -Force -LiteralPath (Split-Path -Parent $privateRoot) | Where-Object Name -ieq $privateLeaf).Count -or
            (Test-Path -LiteralPath $execution) -or (Test-Path -LiteralPath (Join-Path $OwnerRoot 'execution.claim.json')) -or
            @(Get-NetTCPConnection | Where-Object LocalPort -eq $port).Count -or
            @(Read-ScopedProcesses).Count) { throw 'TARGET_OR_ATTEMPT_NOT_FRESH' }
        $stage = 'CLAIM'
        [void](Write-Receipt $OwnerRoot 'execution.claim.json' @{
            InitBudget = 1; StartupBudget = 1; JavaBudget = 1; ShutdownBudget = 1
        })
        [void](New-Item -ItemType Directory -Path $execution)
        [void](Assert-Local $execution $true)
        $receiptDirectory = $true
        $begin = Write-Receipt $execution 'begin.json' @{ FirstAttempt = $true; FreshPrivateRoot = $true }
        Write-Host "${prefix}_LAUNCHER_BEGIN SHA256=$begin"

        $stage = 'INITDB'
        [void](New-Item -ItemType Directory -Path $privateRoot)
        [void](Assert-Local $privateRoot $true)
        $initdb = Assert-NativeImage 'initdb.exe'
        Write-Host 'Choose a 20-128 character bootstrap password. Use only the masked initdb prompts, then repeat it at the separate masked Java prompt.'
        Invoke-OneProcess 'initdb' $initdb @('-D', $data, "--username=$administrator", '--encoding=UTF8',
            '--locale=C', '--data-checksums', '--auth-host=scram-sha-256', '--auth-local=scram-sha-256', '--pwprompt') 180 $init

        $stage = 'INITIALIZED_CONTROL'
        $systemID = Read-Control 'shut down'
        if (@(Get-NetTCPConnection | Where-Object LocalPort -eq $port).Count -or @(Read-ScopedProcesses).Count -or
            (Test-Path -LiteralPath (Join-Path $data 'postmaster.pid'))) { throw 'INITIALIZED_CLUSTER_NOT_STOPPED' }
        foreach ($name in $configurationNames) {
            $path = Assert-Local (Join-Path $data $name)
            $staged = Join-Path $data "$name.sealed-stage"
            $bytes = $configuration[$name]
            $stream = [IO.File]::Open($staged, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
            try {
                $stream.Write($bytes, 0, $bytes.Length)
                $stream.Flush($true)
            } finally { $stream.Dispose() }
            [IO.File]::Move($staged, $path, $true)
            [void](Read-CheckedBytes $path $baseline.files[$name])
        }
        [void](Write-Receipt $execution 'initialized.json' @{
            ControlledState = 'shut down'; Checksums = 1
            HbaSHA256 = $baseline.files['pg_hba.conf']; IdentSHA256 = $baseline.files['pg_ident.conf']
        })

        $stage = 'NATIVE_START'
        [void](Assert-NativeImage 'postgres.exe')
        [void](Assert-NativeImage 'pg_ctl.exe')
        $logPath = Join-Path $execution 'server.log'
        if (Test-Path -LiteralPath $logPath) { throw 'NEW_SERVER_LOG_REQUIRED' }
        $startTime = [DateTimeOffset]::UtcNow
        Invoke-OneProcess 'start' $pgctl @('start', '-D', $data, '-p', $postgres, '-o', ($options -join ' '),
            '-l', $logPath, '-w', '-t', '45') 55 $start
        $stage = 'OWNED_POSTMASTER'
        $server = Open-OwnedPostmaster $startTime $true
        $serverPID = $server.Id
        [void](Read-Control 'in production' $systemID)
        foreach ($name in $configurationNames) {
            [void](Read-CheckedBytes (Join-Path $data $name) $baseline.files[$name])
        }
        $stage = 'START_PROTECTION'
        & $ProtectionCheck | Out-Null
        [void](Write-Receipt $execution 'postmaster.json' @{ PID = $serverPID; Session = $session
            CreatedUtc = $server.StartTime.ToUniversalTime().ToString('O'); OnlyLoopback = $true })

        $stage = 'JAVA_BASELINE'
        [void](Read-CheckedBytes (Join-Path $OwnerRoot 'manifest.json') $ManifestSHA256)
        Assert-JavaPayload
        Invoke-OneProcess 'java' $JavaPath @('-cp', (Join-Path $lib '*'), $javaSource, 'Execute', $BaselineRoot, $systemID) 240 $java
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
                        Invoke-OneProcess 'stop' $pgctl @('stop', '-D', $data, '-m', 'fast', '-w', '-t', '45') 55 $stop
                        if (!$server.WaitForExit(5000)) { throw 'POSTMASTER_EXIT_UNCONFIRMED' }
                    } finally { $current.Dispose() }
                }
                Assert-CleanStop $systemID
                $cleanStop = $true
            } catch { $cleanupFailed = $true }
            finally { if ($server) { $server.Dispose() } }
        }
    }

    if ($receiptDirectory) {
        try {
            & $ProtectionCheck | Out-Null
            $protectedPreserved = $true
        } catch {
            if (!$failedStage) { $failedStage = 'FINAL_PROTECTION' }
        }
        $ok = !$failedStage -and !$cleanupFailed -and $cleanStop -and $protectedPreserved -and
            $init.ExitObserved -and $init.ExitCode -eq 0 -and $start.ExitObserved -and $start.ExitCode -eq 0 -and
            $java.ExitObserved -and $java.ExitCode -eq 0 -and $stop.ExitObserved -and $stop.ExitCode -eq 0
        $outcome = if ($ok) { 'BASELINE_VERIFIED_CLEAN_STOP' } else { 'BASELINE_UNVERIFIED' }
        try {
            $hash = Write-Receipt $execution 'exit.json' @{
                Outcome = $outcome; FailureStage = $failedStage; CleanupFailed = $cleanupFailed
                CleanStop = $cleanStop; ProtectedPreserved = $protectedPreserved; PostmasterPID = $serverPID
                Initdb = $init; Start = $start; Java = $java; Stop = $stop
            }
            Write-Host "${prefix}_LAUNCHER_RECEIPT Outcome=$outcome SHA256=$hash"
            if ($ok) { return 0 }
        } catch { $failedStage = 'EXIT_RECEIPT' }
    }
    if (!$failedStage) { $failedStage = 'CLEANUP' }
    Write-Host "${prefix}_LAUNCHER_ERROR Stage=$failedStage"
    return 2
}
