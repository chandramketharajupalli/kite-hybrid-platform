#Requires -Version 7.2
function Invoke-EodOwnershipV27GrantNative55446 {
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
    $priorManifest = 'E206F93CFAB5F3736153C234015CAFD14C5DE783D8ABE357812E9F5A8DFADF01'
    $priorBegin = 'C5D5348E0110D04065B4675CC4197CD816D707980DE28947EE2123248C6B0CC3'
    $priorExit = '230DF027E5AA4F5BD39601F18DAAE446585E002055B771CA9DB943FB170D160D'
    $stoppedControl = '9555F1F81B86F18165D67A860CE5A85254B0549A8ED3FD066A0739F34FAF3E17'
    $hbaSeal = '0F1665FF68B9156AA90466974C03FC8C458FF8BD122488889EC89438C8DA9CF5'
    $identSeal = 'E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855'
    $systemID = '7721695678574917308'
    $baselinePacket = 'eod-ownership-v27-baseline-packet-55446-v1'
    $baselineOwnerPacket = 'eod-ownership-v27-baseline-owner-55446-v1'
    $database = 'eod_ownership_v27_baseline'
    $administrator = 'eod_ownership_v27_bootstrap'
    $databaseOwner = 'eod_ownership_v27_owner'
    $producer = 'eod_ownership_v27_producer'
    $reader = 'eod_ownership_v27_reader'
    $prefix = 'EOD_OWNERSHIP_V27_GRANT_55446'
    $receiptFormat = 'EodOwnershipV27GrantNativeReceipt/v1'
    $port = 55446
    $session = $null
    $ownerSid = $null
    $localAppData = [Environment]::GetFolderPath('LocalApplicationData')
    $programFiles = [Environment]::GetFolderPath('ProgramFiles')
    $data = Join-Path $localAppData 'KiteEodOwnershipV27Baseline-01/data'
    $bin = Join-Path $programFiles 'PostgreSQL/18/bin'
    $execution = Join-Path $OwnerRoot 'execution'
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $options = @('-h', '127.0.0.1', '-p', [string]$port,
        '-c', 'unix_socket_directories=', '-c', 'default_transaction_read_only=on',
        '-c', 'fsync=on', '-c', 'full_page_writes=on', '-c', 'synchronous_commit=on',
        '-c', 'timezone=UTC', '-c', 'log_timezone=UTC', '-c', 'logging_collector=off',
        '-c', 'log_statement=none', '-c', 'log_min_error_statement=panic')
    $postgres = Join-Path $bin 'postgres.exe'
    $pgctl = Join-Path $bin 'pg_ctl.exe'
    $nativeName = 'Invoke-EodOwnershipV27GrantNative55446.ps1'
    $javaName = 'EodOwnershipV27GrantOwner55446.java'
    $jarNames = @('jackson-annotations-2.21.jar', 'jackson-core-2.21.4.jar', 'jackson-databind-2.21.4.jar',
        'jackson-dataformat-toml-2.21.4.jar', 'jackson-datatype-jsr310-2.21.4.jar', 'flyway-core-11.7.2.jar',
        'flyway-database-postgresql-11.7.2.jar', 'postgresql-42.7.11.jar', 'slf4j-api-2.0.18.jar',
        'eod-ownership-v27-grants.jar')
    $configNames = @('PG_VERSION', 'postgresql.conf', 'postgresql.auto.conf', 'pg_hba.conf', 'pg_ident.conf')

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

    function Assert-JavaPayload {
        $entry = if ($isR2) { 'G.ps1' } else { 'Launch.ps1' }
        $expected = @($jarNames | ForEach-Object { "lib/$_" }) + @($entry, $nativeName, $javaName)
        if ($isR2) { $expected += 'handoff-no-match.json' }
        $actual = @(Get-ChildItem -LiteralPath (Assert-Local $lib $true) -Force | Select-Object -ExpandProperty Name)
        if (@($ownerBinding.Files.Keys).Count -ne $expected.Count -or
            @(Compare-Object -CaseSensitive $expected @($ownerBinding.Files.Keys)).Count -or
            $actual.Count -ne $jarNames.Count -or @(Compare-Object -CaseSensitive $jarNames $actual).Count) {
            throw 'JAVA_LIBRARY_SCOPE'
        }
        foreach ($name in $expected) {
            Assert-Hash (Join-Path $OwnerRoot $name) $ownerBinding.Files[$name]
        }
        $javaHome = [IO.Path]::GetFullPath((Join-Path (Split-Path -Parent $JavaPath) '..'))
        $javaRuntimeNames = @('bin/java.exe','bin/server/jvm.dll','lib/modules')
        if (@($ownerBinding.JavaFiles.Keys).Count -ne $javaRuntimeNames.Count -or
            @(Compare-Object -CaseSensitive $javaRuntimeNames @($ownerBinding.JavaFiles.Keys)).Count) {
            throw 'JAVA_RUNTIME_SCOPE'
        }
        foreach ($name in $javaRuntimeNames) {
            Assert-Hash (Join-Path $javaHome $name) $ownerBinding.JavaFiles[$name]
        }
    }

    function Assert-OriginalGrantEvidenceR2 {
        $originalName = 'eod-ownership-v27-grant-owner-55446-v1'
        $originalSeal = 'EAB2B1B648908E2C711EBD8EDABD5B5E58BE23C07F54A1B23E2D75A445C02A4E'
        $evidenceName = 'handoff-no-match.json'
        if ($ownerBinding.OriginalGrantPacketName -cne $originalName -or
            $ownerBinding.OriginalGrantManifestSHA256 -cne $originalSeal -or
            $ownerBinding.NoMatchEvidenceSHA256 -cne $ownerBinding.Files[$evidenceName]) {
            throw 'ORIGINAL_GRANT_EVIDENCE_SCOPE'
        }
        Assert-Hash (Join-Path $OwnerRoot $evidenceName) $ownerBinding.NoMatchEvidenceSHA256
        $originalRoot = Join-Path $packetParent $originalName
        $original = Read-SealedJson (Join-Path $originalRoot 'manifest.json') $originalSeal
        if ((Test-Path -LiteralPath (Join-Path $originalRoot 'execution.claim.json')) -or
            (Test-Path -LiteralPath (Join-Path $originalRoot 'execution'))) { throw 'ORIGINAL_GRANT_ALREADY_USED' }
        foreach ($name in @($jarNames | ForEach-Object { "lib/$_" }) + @($javaName)) {
            if ($ownerBinding.Files[$name] -cne $original.Files[$name]) { throw 'ORIGINAL_GRANT_JAVA_SCOPE' }
        }
    }

    function Assert-TargetConfigs {
        foreach ($name in $configNames) {
            Assert-Hash (Join-Path $data $name) $configPins[$name]
        }
        if ($baseline.files['pg_hba.conf'] -cne $hbaSeal -or $configPins['pg_hba.conf'] -cne $hbaSeal) {
            throw 'HBA_SCOPE'
        }
        Assert-Hash (Join-Path $BaselineRoot 'pg_hba.conf') $hbaSeal
        Assert-Hash (Join-Path $data 'pg_hba.conf') $hbaSeal
        if ($baseline.files['pg_ident.conf'] -cne $identSeal -or $configPins['pg_ident.conf'] -cne $identSeal) {
            throw 'IDENT_SCOPE'
        }
        Assert-Hash (Join-Path $BaselineRoot 'pg_ident.conf') $identSeal
        Assert-Hash (Join-Path $data 'pg_ident.conf') $identSeal
        foreach ($name in @('recovery.signal', 'standby.signal')) {
            if (Test-Path -LiteralPath (Join-Path $data $name)) { throw 'RECOVERY_SIGNAL_PRESENT' }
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

    function Write-Receipt([string]$Directory, [string]$Name, [object]$Detail) {
        $file = Join-Path (Assert-Local $Directory $true) $Name
        $record = [ordered]@{
            Format = $receiptFormat; Kind = $Name
            ManifestSHA256 = $ManifestSHA256; BaselineManifestSHA256 = $baselineSeal
            PriorOwnerManifestSHA256 = $priorManifest; PriorBeginSHA256 = $priorBegin; PriorExitSHA256 = $priorExit
            Port = $port; LauncherPID = $PID; SystemIdentifier = $systemID
            RecordedUtc = [DateTime]::UtcNow.ToString('O'); Detail = $Detail
        }
        if ($isR2) {
            $record['OriginalGrantPacketName'] = $ownerBinding.OriginalGrantPacketName
            $record['OriginalGrantManifestSHA256'] = $ownerBinding.OriginalGrantManifestSHA256
            $record['NoMatchEvidenceSHA256'] = $ownerBinding.NoMatchEvidenceSHA256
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
        $ownerDirectory = Assert-Local $OwnerRoot $true
        $baselineDirectory = Assert-Local $BaselineRoot $true
        $ownerPacket = Split-Path -Leaf $ownerDirectory
        $packetParent = Split-Path -Parent $ownerDirectory
        $isR2 = $ownerPacket -cmatch '^v27-g2(?:-test-[0-9a-f]{32})?$'
        if ($ownerDirectory -ine $PSScriptRoot -or (Split-Path -Leaf $packetParent) -cne 'target' -or
            (!$isR2 -and $ownerPacket -cnotmatch '^eod-ownership-v27-grant-owner-55446-[a-z0-9]+(?:-[a-z0-9]+)*$') -or
            $baselineDirectory -ine (Join-Path $packetParent $baselinePacket)) { throw 'PACKET_PATH_SCOPE' }
        $bindingFormat = 'EodOwnershipV27GrantOwnerBinding/v1'
        if ($isR2) {
            $prefix = 'EOD_OWNERSHIP_V27_GRANT_R2_55446'
            $receiptFormat = 'EodOwnershipV27GrantR2NativeReceipt/v1'
            $bindingFormat = 'EodOwnershipV27GrantR2OwnerBinding/v1'
        }
        $ownerBinding = Read-SealedJson (Join-Path $OwnerRoot 'manifest.json') $ManifestSHA256
        if ($ownerBinding.Format -cne $bindingFormat -or
            $ownerBinding.PacketName -cne $ownerPacket -or $ownerBinding.BaselinePacketName -cne $baselinePacket -or
            $ownerBinding.BaselineManifestSHA256 -cne $baselineSeal -or
            $ownerBinding.BaselineOwnerManifestSHA256 -cne $priorManifest -or
            $ownerBinding.PriorBeginSHA256 -cne $priorBegin -or $ownerBinding.PriorExitSHA256 -cne $priorExit -or
            $ownerBinding.Port -ne $port -or $ownerBinding.Database -cne $database -or
            $ownerBinding.Owner -cne $databaseOwner -or $ownerBinding.Producer -cne $producer -or
            $ownerBinding.Reader -cne $reader -or
            $ownerBinding.ProducerDormant -isnot [bool] -or !$ownerBinding.ProducerDormant -or
            $ownerBinding.ReaderDormant -isnot [bool] -or !$ownerBinding.ReaderDormant -or
            $ownerBinding.StartupAuthorized -isnot [bool] -or $ownerBinding.StartupAuthorized -or
            $ownerBinding.RoleActivationAuthorized -isnot [bool] -or
            $ownerBinding.RoleActivationAuthorized -cne $false -or $ownerBinding.StoppedControlSHA256 -cne $stoppedControl -or
            [string]$ownerBinding.TargetSystemIdentifier -cne $systemID) { throw 'OWNER_TARGET_SCOPE' }
        $process = [Diagnostics.Process]::GetCurrentProcess()
        $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
        try {
            if (!$IsWindows -or $PSVersionTable.PSEdition -cne 'Core' -or
                $identity.User.Value -cne $ownerBinding.OwnerSid -or
                ([Security.Principal.WindowsPrincipal]::new($identity)).IsInRole(
                    [Security.Principal.WindowsBuiltInRole]::Administrator) -or
                ![Environment]::UserInteractive -or $Host.Name -cne 'ConsoleHost' -or
                $process.MainModule.FileName -ine $ownerBinding.PowerShellPath) {
                throw 'NATIVE_CONSOLE_SCOPE'
            }
            Assert-Hash $process.MainModule.FileName $ownerBinding.PowerShellSHA256
            $session = $process.SessionId
            $ownerSid = $identity.User.Value
        } finally {
            $identity.Dispose()
            $process.Dispose()
        }
        $baseline = Read-SealedJson (Join-Path $BaselineRoot 'manifest.json') $baselineSeal
        $target = Read-SealedJson (Join-Path $BaselineRoot 'target.json') $baseline.files['target.json']
        if ($baseline.format -cne 'EodOwnershipV27BaselineManifest/v1' -or
            $target.format -cne 'EodOwnershipV27BaselineTarget/v1' -or
            $target.host -cne '127.0.0.1' -or $target.port -ne $port -or $target.administrator -cne $administrator -or
            $target.database -cne $database -or $target.owner -cne $databaseOwner -or
            $target.producer -cne $producer -or $target.reader -cne $reader -or
            $target.serverMajor -ne 18 -or $target.dataChecksumsRequired -cne $true -or $target.defaultTransactionReadOnly -cne $true -or
            $target.runtimeInitiallyNoLogin -cne $true -or $target.runtimeInitialDatabasePrivilege -cne 'CONNECT' -or
            @($target.runtimeInitialSchemaOrObjectPrivileges).Count -or ($target.migrationVersions -join ',') -cne '1,2,3,4,5,6,7,8,9,10,27' -or
            $target.flywayTarget -cne '27' -or $target.identFileRelativeToPacket -cne 'pg_ident.conf' -or
            $target.dataDirectory.Replace('/', '\') -ine $data -or $target.postgresBinDirectory.Replace('/', '\') -ine $bin -or
            $target.hbaFileRelativeToPacket -cne 'pg_hba.conf' -or $target.clusterInitialized -cne $false -or
            $target.initAuthorized -cne $false -or $target.startupAuthorized -cne $false -or
            $target.roleActivationAuthorized -cne $false -or $target.grantCommissioningAuthorized -cne $false -or
            $null -ne $target.systemIdentifier) { throw 'BASELINE_TARGET_SCOPE' }
        foreach ($name in @('postgres.exe','pg_ctl.exe','pg_controldata.exe')) { [void](Assert-NativeImage $name) }
        $priorRoot = Join-Path $packetParent $baselineOwnerPacket
        Assert-Hash (Join-Path $priorRoot 'manifest.json') $priorManifest
        $priorStart = Read-SealedJson (Join-Path $priorRoot 'execution/begin.json') $priorBegin
        $prior = Read-SealedJson (Join-Path $priorRoot 'execution/exit.json') $priorExit
        if ($priorStart.Format -cne 'EodOwnershipV27BaselineNativeReceipt/v1' -or $prior.Format -cne $priorStart.Format -or
            $priorStart.Kind -cne 'begin.json' -or $prior.Kind -cne 'exit.json' -or $priorStart.Port -ne $port -or
            $priorStart.ManifestSHA256 -cne $priorManifest -or $priorStart.BaselineManifestSHA256 -cne $baselineSeal -or
            $priorStart.Detail.FirstAttempt -cne $true -or $priorStart.Detail.FreshPrivateRoot -cne $true -or
            $priorStart.LauncherPID -ne $prior.LauncherPID -or $prior.SystemIdentifier -cne $systemID -or $prior.Port -ne $port -or
            $prior.ManifestSHA256 -cne $priorManifest -or $prior.BaselineManifestSHA256 -cne $baselineSeal -or
            $prior.Detail.Outcome -cne 'BASELINE_VERIFIED_CLEAN_STOP' -or $prior.Detail.CleanStop -cne $true -or
            $prior.Detail.ProtectedPreserved -cne $true -or $prior.Detail.CleanupFailed -cne $false -or
            $null -ne $prior.Detail.FailureStage) { throw 'PRIOR_BASELINE_SCOPE' }
        foreach ($native in @($prior.Detail.Initdb, $prior.Detail.Start, $prior.Detail.Java, $prior.Detail.Stop)) {
            if ($native.Calls -ne 1 -or $native.ExitObserved -cne $true -or $native.ExitCode -ne 0 -or
                $native.TimedOut -cne $false) { throw 'PRIOR_BASELINE_NATIVE_SCOPE' }
        }
        $javaSource = Assert-Local (Join-Path $OwnerRoot $javaName)
        $lib = Assert-Local (Join-Path $OwnerRoot 'lib') $true
        if ($JavaPath -ine (Join-Path $programFiles 'Java/jdk-21.0.12.1/bin/java.exe') -or
            $session -le 0 -or [Console]::IsInputRedirected -or [Console]::IsOutputRedirected -or [Console]::IsErrorRedirected) {
            throw 'NATIVE_CONSOLE_SCOPE'
        }
        [void](Assert-Local $JavaPath)
        Assert-JavaPayload

        $stage = 'STOPPED_TARGET'
        $configPins = $ownerBinding.StoppedConfigFiles
        if (@($configPins.Keys).Count -ne $configNames.Count -or
            @(Compare-Object -CaseSensitive $configNames @($configPins.Keys)).Count) { throw 'CONFIGURATION_SCOPE' }
        Assert-TargetConfigs
        Assert-CleanStop
        Assert-Hash (Join-Path $data 'global/pg_control') $stoppedControl
        $stage = 'PRE_CLAIM_PROTECTION'
        & $ProtectionCheck | Out-Null
        if ($isR2) { Assert-OriginalGrantEvidenceR2 }
        if ((Test-Path -LiteralPath $execution) -or (Test-Path -LiteralPath (Join-Path $OwnerRoot 'execution.claim.json'))) {
            throw 'ATTEMPT_NOT_FRESH'
        }
        $stage = 'CLAIM'
        [void](Write-Receipt $OwnerRoot 'execution.claim.json' @{ StartupBudget = 1; JavaBudget = 1; ShutdownBudget = 1 })
        [void](New-Item -ItemType Directory -Path $execution)
        [void](Assert-Local $execution $true)
        $receiptDirectory = $true
        $begin = Write-Receipt $execution 'begin.json' @{
            FirstAttempt = $true; ControlBeforeSHA256 = $stoppedControl; ConfigurationSHA256 = $configPins
        }
        Write-Host "${prefix}_LAUNCHER_BEGIN SHA256=$begin"

        $stage = 'NATIVE_START'
        [void](Assert-NativeImage 'postgres.exe')
        [void](Assert-NativeImage 'pg_ctl.exe')
        Assert-TargetConfigs
        Assert-CleanStop
        Assert-Hash (Join-Path $data 'global/pg_control') $stoppedControl
        $logPath = Join-Path $execution 'server.log'
        if (Test-Path -LiteralPath $logPath) { throw 'NEW_SERVER_LOG_REQUIRED' }
        $startTime = [DateTimeOffset]::UtcNow
        Invoke-OneProcess 'start' $pgctl @('start', '-D', $data, '-p', $postgres, '-o', ($options -join ' '),
            '-l', $logPath, '-w', '-t', '45') 55 $start

        $stage = 'OWNED_POSTMASTER'
        $server = Open-OwnedPostmaster $startTime $true
        $serverPID = $server.Id
        Assert-Control 'in production'
        Assert-TargetConfigs
        $stage = 'START_PROTECTION'
        & $ProtectionCheck | Out-Null
        [void](Write-Receipt $execution 'postmaster.json' @{ PID = $serverPID; Session = $session
            CreatedUtc = $server.StartTime.ToUniversalTime().ToString('O'); OnlyLoopback = $true })

        $stage = 'JAVA_GRANTS'
        Assert-Hash (Join-Path $OwnerRoot 'manifest.json') $ManifestSHA256
        Assert-JavaPayload
        Invoke-OneProcess 'java' $JavaPath @('-cp', (Join-Path $lib '*'), $javaSource, 'Execute', $BaselineRoot, $OwnerRoot, $systemID) 240 $java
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
                Assert-CleanStop
                $afterControl = Get-Digest (Join-Path $data 'global/pg_control')
                $cleanStop = $true
            } catch { $cleanupFailed = $true }
            finally { if ($server) { $server.Dispose() } }
        }
    }

    if ($receiptDirectory) {
        $configsPreserved = $false
        try { Assert-TargetConfigs; $configsPreserved = $true } catch {
            if (!$failedStage) { $failedStage = 'FINAL_CONFIGURATION' }
        }
        try { & $ProtectionCheck | Out-Null; $protectedPreserved = $true } catch {
            if (!$failedStage) { $failedStage = 'FINAL_PROTECTION' }
        }
        $ok = !$failedStage -and !$cleanupFailed -and $cleanStop -and $configsPreserved -and $protectedPreserved -and
            $start.ExitObserved -and $start.ExitCode -eq 0 -and $java.ExitObserved -and $java.ExitCode -eq 0 -and
            $stop.ExitObserved -and $stop.ExitCode -eq 0
        $outcome = if ($ok) { 'GRANTS_VERIFIED_CLEAN_STOP' } else { 'GRANTS_UNVERIFIED' }
        try {
            $hash = Write-Receipt $execution 'exit.json' @{
                Outcome = $outcome; FailureStage = $failedStage; CleanupFailed = $cleanupFailed
                CleanStop = $cleanStop; ProtectedPreserved = $protectedPreserved; ConfigurationPreserved = $configsPreserved
                PostmasterPID = $serverPID; ControlBeforeSHA256 = $stoppedControl; ControlAfterSHA256 = $afterControl
                Start = $start; Java = $java; Stop = $stop
            }
            Write-Host "${prefix}_LAUNCHER_RECEIPT Outcome=$outcome SHA256=$hash"
            if ($ok) { return 0 }
        } catch { $failedStage = 'EXIT_RECEIPT' }
    }
    if (!$failedStage) { $failedStage = 'CLEANUP' }
    Write-Host "${prefix}_LAUNCHER_ERROR Stage=$failedStage"
    return 2
}
