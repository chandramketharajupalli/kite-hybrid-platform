# Prepare only the basic application account/database on the already-running local cluster.
# Passwords use local masked input, an anonymous Java stdin pipe and Windows DPAPI at rest.
# This script never starts/stops PostgreSQL, resets an existing password or runs migrations.
[CmdletBinding()]
param(
    [Security.SecureString]$BootstrapPassword,
    [string]$JavaHome,
    [ValidateRange(1024, 65535)][int]$Port = 8080,
    [switch]$Start
)

function Find-LocalApplicationJdk([string]$RequestedHome) {
    $candidates = [Collections.Generic.List[string]]::new()
    if (-not [string]::IsNullOrWhiteSpace($RequestedHome)) {
        $candidates.Add($RequestedHome)
    } else {
        if ($env:JAVA_HOME) { $candidates.Add($env:JAVA_HOME) }
        $javaCommand = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if ($null -ne $javaCommand) {
            $candidates.Add((Split-Path -Parent (Split-Path -Parent $javaCommand.Source)))
        }
        foreach ($vendor in @('Eclipse Adoptium', 'Java', 'Microsoft', 'Amazon Corretto', 'Zulu')) {
            if (-not $env:ProgramFiles) { continue }
            $vendorRoot = Join-Path $env:ProgramFiles $vendor
            if (Test-Path -LiteralPath $vendorRoot -PathType Container) {
                foreach ($directory in @(Get-ChildItem -LiteralPath $vendorRoot -Directory -ErrorAction SilentlyContinue)) {
                    $candidates.Add($directory.FullName)
                }
            }
        }
    }
    foreach ($candidate in @($candidates | Select-Object -Unique)) {
        $release = Join-Path $candidate 'release'
        if ((Test-Path -LiteralPath (Join-Path $candidate 'bin/java.exe') -PathType Leaf) -and
            (Test-Path -LiteralPath (Join-Path $candidate 'bin/javac.exe') -PathType Leaf) -and
            (Test-Path -LiteralPath $release -PathType Leaf) -and
            (Get-Content -LiteralPath $release -Raw) -match '(?m)^JAVA_VERSION="21(?:\.|\")') {
            return (Get-Item -LiteralPath $candidate).FullName
        }
    }
    throw 'An existing JDK 21 is required. Pass its directory with -JavaHome; no installation or global Java change was made.'
}

function Invoke-LocalApplicationBuildEnvironment {
    param([string]$SelectedJdk, [scriptblock]$Action)
    # The build and helper must not inherit unrelated Spring, provider or Java overrides.
    $pattern = '^(SPRING_|SERVER_|MANAGEMENT_|LOGGING_|OPERATOR_|KITE_|TRADING_|RISK_|DB_|REDIS_|UNIVERSE_|PG[A-Z_]*$|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|CLASSPATH$|MAVEN_OPTS$|MAVEN_ARGS$|MAVEN_BASEDIR$|MAVEN_PROJECTBASEDIR$|MVND_OPTS$|MVND_JAVA_OPTS$|ENABLE_LIVE_TRADING$|EMERGENCY_STOP$)'
    $names = @([Environment]::GetEnvironmentVariables('Process').Keys | Where-Object { $_ -match $pattern }) +
        @('JAVA_HOME', 'MAVEN_SKIP_RC')
    $names = @($names | Sort-Object -Unique)
    $previous = @{}
    foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
    try {
        foreach ($name in $names) {
            [Environment]::SetEnvironmentVariable($name, [NullString]::Value, 'Process')
        }
        [Environment]::SetEnvironmentVariable('JAVA_HOME', $SelectedJdk, 'Process')
        [Environment]::SetEnvironmentVariable('MAVEN_SKIP_RC', 'true', 'Process')
        & $Action
    } finally {
        foreach ($name in $names) {
            if ($null -eq $previous[$name]) {
                [Environment]::SetEnvironmentVariable($name, [NullString]::Value, 'Process')
            } else {
                [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process')
            }
        }
    }
}

function Invoke-LocalApplicationNativeCheck {
    param([string]$Executable, [string[]]$Arguments, [string]$Stage)
    # In Windows PowerShell, capturing native stderr can turn a harmless JVM warning into an error.
    $ErrorActionPreference = 'Continue'
    & $Executable @Arguments
    $nativeExit = $LASTEXITCODE
    if ($nativeExit -ne 0) { throw "$Stage failed with exit code $nativeExit. Database setup was not attempted." }
}

function Assert-LocalApplicationPrivatePath([string]$Path) {
    $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
    for ($ancestor = $item; $null -ne $ancestor; ) {
        if ($ancestor.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'The runtime credential location must not traverse a reparse point.'
        }
        $ancestor = if ($ancestor -is [IO.FileInfo]) { $ancestor.Directory } else { $ancestor.Parent }
    }
    $allowed = @([Security.Principal.WindowsIdentity]::GetCurrent().User.Value, 'S-1-5-18', 'S-1-5-32-544')
    $acl = Get-Acl -LiteralPath $item.FullName -ErrorAction Stop
    if ($acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $allowed) {
        throw 'The runtime credential location has an unexpected owner.'
    }
    foreach ($rule in $acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier])) {
        if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $allowed) {
            throw 'The runtime credential location must be private to the Windows owner, SYSTEM and Administrators.'
        }
    }
}

function New-LocalApplicationPrivateDirectory([string]$Path) {
    if (Test-Path -LiteralPath $Path) {
        if (-not (Test-Path -LiteralPath $Path -PathType Container)) { throw 'A credential directory path is occupied by a file.' }
        Assert-LocalApplicationPrivatePath $Path
        return
    }
    $parent = Split-Path -Parent $Path
    if (-not (Test-Path -LiteralPath $parent -PathType Container)) {
        New-LocalApplicationPrivateDirectory $parent
    }
    # Inspect ancestors before creating anything; never repair permissions on an existing directory.
    for ($item = Get-Item -LiteralPath $parent -Force; $null -ne $item; $item = $item.Parent) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'The runtime credential directory must not traverse a reparse point.'
        }
    }
    $owner = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl = [Security.AccessControl.DirectorySecurity]::new()
    $acl.SetOwner($owner)
    $acl.SetAccessRuleProtection($true, $false)
    foreach ($sid in @($owner.Value, 'S-1-5-18', 'S-1-5-32-544')) {
        $identity = [Security.Principal.SecurityIdentifier]::new($sid)
        $rule = [Security.AccessControl.FileSystemAccessRule]::new($identity, 'FullControl',
            'ContainerInherit, ObjectInherit', 'None', 'Allow')
        $acl.AddAccessRule($rule)
    }
    $directory = [IO.DirectoryInfo]::new($Path)
    if ($PSVersionTable.PSEdition -eq 'Core') {
        [IO.FileSystemAclExtensions]::Create($directory, $acl)
    } else {
        $directory.Create($acl)
    }
    Assert-LocalApplicationPrivatePath $Path
}

function Save-LocalApplicationCredential {
    param([string]$Path, [Security.SecureString]$Password)
    if ($null -eq $Password -or $Password.Length -eq 0) { throw 'Cannot save an empty runtime credential.' }
    if (Test-Path -LiteralPath $Path) { throw 'An existing runtime credential will not be overwritten.' }
    $parent = Split-Path -Parent $Path
    Assert-LocalApplicationPrivatePath $parent
    $temporaryPath = Join-Path $parent ([Guid]::NewGuid().ToString('N') + '.credential.tmp')
    try {
        $credential = [Management.Automation.PSCredential]::new('phase1447o_app_runtime', $Password)
        $credential | Export-Clixml -LiteralPath $temporaryPath -Depth 3 -Encoding UTF8 -NoClobber -ErrorAction Stop
        Assert-LocalApplicationPrivatePath $temporaryPath
        [IO.File]::Move($temporaryPath, $Path)
        Assert-LocalApplicationPrivatePath $Path
    } catch {
        throw 'Could not save the encrypted runtime credential in its private Windows directory. Existing credentials were not overwritten.'
    } finally {
        if (Test-Path -LiteralPath $temporaryPath -PathType Leaf) {
            Remove-Item -LiteralPath $temporaryPath -Force -ErrorAction SilentlyContinue
        }
    }
}

function New-LocalApplicationPassword {
    $bytes = [byte[]]::new(32)
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $random.GetBytes($bytes)
        return ConvertTo-SecureString -String ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
    } finally {
        [Array]::Clear($bytes, 0, $bytes.Length)
        $random.Dispose()
    }
}

function ConvertTo-LocalApplicationSecretLine([Security.SecureString]$Secret) {
    if ($null -eq $Secret) { return '' }
    $pointer = [IntPtr]::Zero
    $characters = [char[]]::new($Secret.Length)
    $bytes = $null
    try {
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($Secret)
        [Runtime.InteropServices.Marshal]::Copy($pointer, $characters, 0, $characters.Length)
        $bytes = [Text.UTF8Encoding]::new($false, $true).GetBytes($characters)
        return [Convert]::ToBase64String($bytes)
    } finally {
        [Array]::Clear($characters, 0, $characters.Length)
        if ($null -ne $bytes) { [Array]::Clear($bytes, 0, $bytes.Length) }
        if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeGlobalAllocUnicode($pointer) }
    }
}

function Invoke-LocalApplicationDatabase {
    param([string]$JavaExecutable, [string]$Classpath,
          [ValidateSet('inspect', 'prepare', 'verify')][string]$Mode,
          [Security.SecureString]$AdminSecret, [Security.SecureString]$RuntimeSecret)
    if ($Classpath -match '["\r\n]') { throw 'Invalid Java classpath.' }
    $process = [Diagnostics.Process]::new()
    $process.StartInfo.FileName = $JavaExecutable
    $process.StartInfo.Arguments = '-Duser.timezone=UTC -cp "' + $Classpath + '" LocalApplicationDatabase ' + $Mode
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.CreateNoWindow = $true
    $process.StartInfo.RedirectStandardInput = $true
    $process.StartInfo.RedirectStandardOutput = $true
    $process.StartInfo.RedirectStandardError = $true
    $started = $false
    $outputTask = $null
    $errorTask = $null
    try {
        $started = $process.Start()
        if (-not $started) { throw 'The local database helper could not start.' }
        $outputTask = $process.StandardOutput.ReadToEndAsync()
        $errorTask = $process.StandardError.ReadToEndAsync()
        $process.StandardInput.WriteLine((ConvertTo-LocalApplicationSecretLine $AdminSecret))
        $process.StandardInput.WriteLine((ConvertTo-LocalApplicationSecretLine $RuntimeSecret))
        $process.StandardInput.Close()
        if (-not $process.WaitForExit(45000)) {
            $process.Kill()
            $null = $process.WaitForExit(5000)
            throw 'Local database setup exceeded 45 seconds. Only its Java client was stopped; PostgreSQL and any completed setup are preserved.'
        }
        if (-not $outputTask.Wait(2000) -or -not $errorTask.Wait(2000)) {
            throw 'The local database helper did not close its output streams in time.'
        }
        $output = $outputTask.Result
        if ($output.Length -gt 65536) { throw 'The local database helper returned an invalid result.' }
        try { $result = $output | ConvertFrom-Json -ErrorAction Stop }
        catch { throw 'The local database helper failed before returning a structured result. No credential output is displayed.' }
        if ($process.ExitCode -ne 0 -or $result.status -eq 'ERROR') {
            $stage = if ([string]$result.stage -match '^[A-Za-z0-9_-]{1,64}$') { $result.stage } else { 'unknown' }
            $code = if ([string]$result.code -match '^[A-Za-z0-9_-]{1,96}$') { $result.code } else { 'HELPER_FAILED' }
            $sqlState = if ([string]$result.sqlState -match '^[A-Z0-9]{5}$') { $result.sqlState } else { 'none' }
            throw "Local database setup failed at $stage ($code; SQLSTATE $sqlState). The existing cluster and passwords were not reset."
        }
        return $result
    } finally {
        if ($started -and -not $process.HasExited) {
            $process.Kill()
            $null = $process.WaitForExit(5000)
        }
        $process.Dispose()
    }
}

function Initialize-LocalApplication {
    param([Security.SecureString]$AdminPassword, [string]$RequestedJdk,
          [int]$HttpPort = 8080, [switch]$StartAfterSetup)
    $ErrorActionPreference = 'Stop'
    if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
        throw 'Run this command on Windows with PowerShell 7 or Windows PowerShell 5.1.'
    }
    $repositoryRoot = Split-Path -Parent $PSScriptRoot
    $launcher = Join-Path $PSScriptRoot 'Start-LocalApplication.ps1'
    # Imported entry-script parameter names differ from this function's local parameters.
    . $launcher
    $selectedJdk = Find-LocalApplicationJdk $RequestedJdk
    $javaExecutable = Join-Path $selectedJdk 'bin/java.exe'
    $compiler = Join-Path $selectedJdk 'bin/javac.exe'
    $wrapper = Join-Path $repositoryRoot 'mvnw.cmd'
    $helperSource = Join-Path $PSScriptRoot 'local-development/LocalApplicationDatabase.java'
    $helperTest = Join-Path $PSScriptRoot 'local-development/tests/LocalApplicationDatabaseTest.java'
    foreach ($required in @($wrapper, $helperSource, $helperTest)) {
        if (-not (Test-Path -LiteralPath $required -PathType Leaf)) { throw 'The local application setup source is incomplete. Sync the complete develop change first.' }
    }
    $listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
    if (-not @($listeners | Where-Object { $_.Port -eq 55434 -and $_.Address.Equals([Net.IPAddress]::Loopback) }).Count) {
        throw 'The existing PostgreSQL server is not listening on 127.0.0.1:55434. Start that existing server; do not reset its working password.'
    }
    if ($StartAfterSetup -and @($listeners | Where-Object Port -eq $HttpPort).Count) {
        throw "Application port $HttpPort is already in use. The existing process was left running."
    }
    if ([string]::IsNullOrWhiteSpace($env:LOCALAPPDATA) -or $env:LOCALAPPDATA -notmatch '^[A-Za-z]:[\\/]') {
        throw 'A local Windows application-data directory is required for the encrypted credential.'
    }
    $credentialDirectory = Join-Path $env:LOCALAPPDATA 'KiteLocalDevelopment/postgres18-55434/application'
    $credentialPath = Join-Path $credentialDirectory 'phase1447o-app-runtime.credential.xml'
    $buildDirectory = Join-Path $repositoryRoot 'apps/trading-core/target/local-development'
    $classesDirectory = Join-Path $buildDirectory 'classes'
    $classpathFile = Join-Path $buildDirectory 'runtime-classpath.txt'
    $null = New-Item -ItemType Directory -Path $classesDirectory -Force
    # Scriptblocks execute in a child scope; keep owned secret references in one
    # shared holder so the outer finally can dispose them on every failure path.
    $secrets = @{ Admin = $AdminPassword; OwnedAdmin = $null; Runtime = $null }
    Push-Location -LiteralPath $repositoryRoot
    try {
        Invoke-LocalApplicationBuildEnvironment $selectedJdk {
            Write-Host 'Checking the application binding and local setup tests before database setup.'
            Invoke-LocalApplicationNativeCheck $wrapper @('-pl', 'apps/trading-core',
                '-Dtest=DevelopmentDataSourceGuardTest,DevelopmentDataSourceStartupTest,EntraDevelopmentAuthenticationConfigurationTest,EntraDevelopmentRegistryDataSourceGuardTest', 'test') 'Application binding tests'
            Invoke-LocalApplicationNativeCheck $compiler @('-encoding', 'UTF-8', '-d', $classesDirectory,
                $helperSource, $helperTest) 'Database helper compilation'
            Invoke-LocalApplicationNativeCheck $javaExecutable @('-cp', $classesDirectory,
                'LocalApplicationDatabaseTest') 'Database helper tests'
            & (Join-Path $PSScriptRoot 'Test-LocalApplication.ps1')
            Invoke-LocalApplicationNativeCheck $wrapper @('-pl', 'apps/trading-core', 'dependency:build-classpath',
                '-DincludeScope=runtime', "-Dmdep.outputFile=$classpathFile") 'Runtime dependency classpath'
            if (-not (Test-Path -LiteralPath $classpathFile -PathType Leaf)) { throw 'The runtime dependency classpath was not generated.' }
            $runtimeClasspath = (Get-Content -LiteralPath $classpathFile -Raw).Trim()
            if ($runtimeClasspath -notmatch 'postgresql-42\.7\.11\.jar' -or $runtimeClasspath -match '["\r\n]') {
                throw 'The runtime classpath does not contain the pinned PostgreSQL JDBC driver.'
            }
            $helperClasspath = $classesDirectory + [IO.Path]::PathSeparator + $runtimeClasspath
            New-LocalApplicationPrivateDirectory $credentialDirectory
            if ($null -eq $secrets.Admin) {
                $secrets.OwnedAdmin = Read-Host 'Existing password for PostgreSQL bootstrap role phase1456_cluster_admin' -AsSecureString
                $secrets.Admin = $secrets.OwnedAdmin
            }
            if ($secrets.Admin.Length -eq 0) { throw 'The existing bootstrap password is required.' }
            $inspection = Invoke-LocalApplicationDatabase $javaExecutable $helperClasspath 'inspect' $secrets.Admin $null
            if ($inspection.status -ne 'INSPECTED' -or
                $inspection.state -notin @('empty', 'managed-partial', 'complete-existing')) {
                throw 'The database helper did not return a recognized inspection state.'
            }
            $credentialSaved = Test-Path -LiteralPath $credentialPath -PathType Leaf
            if ($credentialSaved) {
                $secrets.Runtime = Read-LocalApplicationCredential $credentialPath
            } elseif ($inspection.runtimeExists -eq $true) {
                $secrets.Runtime = Read-Host 'Existing password for application role phase1447o_app_runtime' -AsSecureString
            } else {
                $secrets.Runtime = New-LocalApplicationPassword
                # Save before CREATE ROLE so a later failure cannot lose the generated password.
                Save-LocalApplicationCredential $credentialPath $secrets.Runtime
                $credentialSaved = $true
            }
            if ($null -eq $secrets.Runtime -or $secrets.Runtime.Length -eq 0) { throw 'The application runtime password is required.' }
            $prepared = Invoke-LocalApplicationDatabase $javaExecutable $helperClasspath 'prepare' $secrets.Admin $secrets.Runtime
            if ($prepared.runtimeVerified -ne $true) { throw 'The application runtime connection was not verified.' }
            if (-not $credentialSaved) {
                # An existing account's supplied password is saved only after successful authentication.
                Save-LocalApplicationCredential $credentialPath $secrets.Runtime
            }
            Write-Host 'Application database connection verified: phase1447o_app_runtime at 127.0.0.1:55434/phase1447o_app_dev.'
            Write-Host 'The runtime credential is encrypted for this Windows user. No schema migration was run.'
        }
        # Setup secrets are no longer needed during the application's foreground lifetime.
        if ($null -ne $secrets.Runtime) { $secrets.Runtime.Dispose(); $secrets.Runtime = $null }
        if ($null -ne $secrets.OwnedAdmin) { $secrets.OwnedAdmin.Dispose(); $secrets.OwnedAdmin = $null }
        $secrets.Admin = $null
        if ($StartAfterSetup) {
            & $launcher -JavaHome $selectedJdk -RuntimeCredentialFile $credentialPath -Port $HttpPort
        } else {
            Write-Host 'Setup complete. Start the application with scripts/Start-LocalApplication.ps1 and the saved RuntimeCredentialFile.'
        }
    } finally {
        if ($null -ne $secrets.Runtime) { $secrets.Runtime.Dispose() }
        if ($null -ne $secrets.OwnedAdmin) { $secrets.OwnedAdmin.Dispose() }
        Pop-Location
    }
}

if ($MyInvocation.InvocationName -ne '.') {
    Initialize-LocalApplication -AdminPassword $BootstrapPassword -RequestedJdk $JavaHome -HttpPort $Port -StartAfterSetup:$Start
}
