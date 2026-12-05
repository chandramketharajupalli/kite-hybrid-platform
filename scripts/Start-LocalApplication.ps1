# Start the basic native development application against the verified local cluster.
# This does not provision a database, migrate schemas, start PostgreSQL or contact Kite.
[CmdletBinding()]
param(
    [Security.SecureString]$RuntimePassword,
    [string]$RuntimeCredentialFile,
    [string]$JavaHome = $env:JAVA_HOME,
    [ValidateRange(1024, 65535)][int]$Port = 8080
)

function Get-LocalApplicationEnvironment([int]$HttpPort) {
    return [ordered]@{
        'SPRING_PROFILES_ACTIVE' = 'development'
        'SPRING_CONFIG_NAME' = 'application'
        'SPRING_CONFIG_LOCATION' = 'classpath:/'
        'SPRING_FLYWAY_ENABLED' = 'false'
        'SPRING_FLYWAY_CLEAN_DISABLED' = 'true'
        'SPRING_SQL_INIT_MODE' = 'never'
        'DB_URL' = 'jdbc:postgresql://127.0.0.1:55434/phase1447o_app_dev'
        'DB_USER' = 'phase1447o_app_runtime'
        'SERVER_ADDRESS' = '127.0.0.1'
        'SERVER_PORT' = [string]$HttpPort
        'SERVER_SSL_ENABLED' = 'false'
        'OPERATOR_ENTRA_DEVELOPMENT_ENABLED' = 'false'
        'TRADING_MODE' = 'PAPER'
        'ENABLE_LIVE_TRADING' = 'false'
        'EMERGENCY_STOP' = 'true'
        'RISK_ENABLED' = 'false'
        'KITE_REST_ENABLED' = 'false'
        'KITE_MARKET_DATA_ENABLED' = 'false'
        'KITE_MARKET_DATA_DIAGNOSTIC_ENABLED' = 'false'
        'KITE_TRADING_READ_ENABLED' = 'false'
        'KITE_TRADING_READ_DIAGNOSTIC_ENABLED' = 'false'
        'KITE_ORDER_EXECUTION_ENABLED' = 'false'
        'KITE_OPERATOR_CONTROL_ENABLED' = 'false'
        'KITE_LIVE_TEST_ENABLED' = 'false'
        'UNIVERSE_DIAGNOSTIC_ENABLED' = 'false'
        'TRADING_FOUNDATION_API_ENABLED' = 'false'
        'MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE' = 'health,info'
        'MANAGEMENT_ENDPOINT_HEALTH_ENABLED' = 'true'
        'MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED' = 'true'
        'MANAGEMENT_ENDPOINT_HEALTH_GROUP_READINESS_INCLUDE' = 'readinessState,db'
        'MANAGEMENT_HEALTH_DB_ENABLED' = 'true'
        'MANAGEMENT_HEALTH_REDIS_ENABLED' = 'false'
        'MAVEN_SKIP_RC' = 'true'
    }
}

function Get-LocalApplicationMavenArguments {
    # These are literal arguments; no credential is placed on a command line.
    return @('-pl', 'apps/trading-core',
        '-Dspring-boot.run.main-class=com.kitehybrid.platform.bootstrap.TradingCoreApplication',
        '-Dspring-boot.run.jvmArguments=-Duser.timezone=UTC', 'spring-boot:run')
}

function Invoke-LocalApplicationEnvironment {
    param([Collections.IDictionary]$Settings,
          [Security.SecureString]$Password,
          [string]$SelectedJavaHome,
          [scriptblock]$Action)
    if ($null -eq $Password -or $Password.Length -eq 0) {
        throw 'An application runtime password is required.'
    }
    $pattern = '^(SPRING_|SERVER_|MANAGEMENT_|LOGGING_|OPERATOR_|KITE_|TRADING_|RISK_|DB_|REDIS_|UNIVERSE_|PG[A-Z_]*$|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|CLASSPATH$|MAVEN_OPTS$|MAVEN_ARGS$|MAVEN_BASEDIR$|MAVEN_PROJECTBASEDIR$|MVND_OPTS$|MVND_JAVA_OPTS$|ENABLE_LIVE_TRADING$|EMERGENCY_STOP$)'
    $names = @([Environment]::GetEnvironmentVariables('Process').Keys |
        Where-Object { $_ -match $pattern }) + @($Settings.Keys) + @('DB_PASSWORD', 'JAVA_HOME')
    $names = @($names | Sort-Object -Unique)
    $previous = @{}
    foreach ($name in $names) {
        $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }
    try {
        foreach ($name in $names) {
            [Environment]::SetEnvironmentVariable($name, [NullString]::Value, 'Process')
        }
        foreach ($name in $Settings.Keys) {
            [Environment]::SetEnvironmentVariable($name, [string]$Settings[$name], 'Process')
        }
        [Environment]::SetEnvironmentVariable('JAVA_HOME', $SelectedJavaHome, 'Process')
        # A process-local environment is required by Spring's existing DB_PASSWORD binding.
        # Keep it only for this foreground Maven/application lifetime and restore in finally.
        [Environment]::SetEnvironmentVariable('DB_PASSWORD',
            ([Net.NetworkCredential]::new('', $Password)).Password, 'Process')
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

function Read-LocalApplicationCredential([string]$Path) {
    try {
        if ([string]::IsNullOrWhiteSpace($Path) -or $Path -notmatch '^[A-Za-z]:[\\/]' -or
            $Path.StartsWith('\\')) { throw 'Invalid local credential path.' }
        $file = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
        if ($file.PSIsContainer -or $file.Length -eq 0 -or $file.Length -gt 65536) {
            throw 'Invalid credential file.'
        }
        for ($item = $file; $null -ne $item; ) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Reparse point.' }
            $item = if ($item -is [IO.FileInfo]) { $item.Directory } else { $item.Parent }
        }
        $allowed = @([Security.Principal.WindowsIdentity]::GetCurrent().User.Value,
            'S-1-5-18', 'S-1-5-32-544')
        foreach ($entry in @($file.FullName, $file.DirectoryName)) {
            $acl = Get-Acl -LiteralPath $entry -ErrorAction Stop
            if ($acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $allowed) {
                throw 'Unexpected credential owner.'
            }
            foreach ($rule in $acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier])) {
                if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $allowed) {
                    throw 'Credential location is not private.'
                }
            }
        }
        $credential = Import-Clixml -LiteralPath $file.FullName -ErrorAction Stop
        if ($credential -isnot [Management.Automation.PSCredential] -or
            $credential.UserName -cne 'phase1447o_app_runtime' -or
            $credential.Password.Length -eq 0) { throw 'Unexpected credential identity.' }
        return $credential.Password
    } catch {
        # Import/DPAPI/parser errors must not disclose the encrypted file or its contents.
        throw 'Cannot load the runtime credential. Use the current Windows user and an owner-private Export-Clixml PSCredential for phase1447o_app_runtime.'
    }
}

function Start-LocalApplication {
    param([Security.SecureString]$RuntimePassword,
          [string]$RuntimeCredentialFile,
          [string]$JavaHome = $env:JAVA_HOME,
          [ValidateRange(1024, 65535)][int]$Port = 8080)
    $ErrorActionPreference = 'Stop'
    if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
        throw 'Run this launcher in the existing Windows PowerShell session.'
    }
    if ($null -ne $RuntimePassword -and -not [string]::IsNullOrWhiteSpace($RuntimeCredentialFile)) {
        throw 'Supply either RuntimePassword or RuntimeCredentialFile, not both.'
    }
    $repositoryRoot = Split-Path -Parent $PSScriptRoot
    $wrapper = Join-Path $repositoryRoot 'mvnw.cmd'
    if (-not (Test-Path -LiteralPath $wrapper -PathType Leaf)) { throw 'The repository Maven wrapper is missing.' }
    if ([string]::IsNullOrWhiteSpace($JavaHome)) { throw 'Select an existing JDK 21 with -JavaHome or this process JAVA_HOME.' }
    $release = Join-Path $JavaHome 'release'
    if (-not (Test-Path -LiteralPath (Join-Path $JavaHome 'bin/java.exe') -PathType Leaf) -or
        -not (Test-Path -LiteralPath (Join-Path $JavaHome 'bin/javac.exe') -PathType Leaf) -or
        -not (Test-Path -LiteralPath $release -PathType Leaf) -or
        (Get-Content -LiteralPath $release -Raw) -notmatch '(?m)^JAVA_VERSION="21(?:\.|\")') {
        throw 'The selected Java home must be an existing JDK 21; no toolchain was installed or changed.'
    }
    $listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
    if (@($listeners | Where-Object Port -eq $Port).Count) {
        throw "Local application port $Port is already in use. Keep the existing process and select an available -Port if appropriate."
    }
    if (-not @($listeners | Where-Object { $_.Port -eq 55434 -and
                $_.Address.Equals([Net.IPAddress]::Loopback) }).Count) {
        throw 'The existing PostgreSQL server is not listening on 127.0.0.1:55434. Start that existing server first.'
    }
    if ($null -eq $RuntimePassword -and [string]::IsNullOrWhiteSpace($RuntimeCredentialFile) -and
        $env:LOCALAPPDATA -match '^[A-Za-z]:[\\/]') {
        $savedCredential = Join-Path $env:LOCALAPPDATA 'KiteLocalDevelopment/postgres18-55434/application/phase1447o-app-runtime.credential.xml'
        if (Test-Path -LiteralPath $savedCredential) {
            # Reuse the initializer's DPAPI credential through the same custody/identity checks.
            $RuntimeCredentialFile = $savedCredential
        }
    }
    $ownedPassword = $null
    try {
        if (-not [string]::IsNullOrWhiteSpace($RuntimeCredentialFile)) {
            $ownedPassword = Read-LocalApplicationCredential $RuntimeCredentialFile
            $RuntimePassword = $ownedPassword
        } elseif ($null -eq $RuntimePassword) {
            $ownedPassword = Read-Host 'Password for application role phase1447o_app_runtime (not the bootstrap account)' -AsSecureString
            $RuntimePassword = $ownedPassword
        }
        $settings = Get-LocalApplicationEnvironment $Port
        $arguments = @(Get-LocalApplicationMavenArguments)
        Push-Location -LiteralPath $repositoryRoot
        try {
            Invoke-LocalApplicationEnvironment $settings $RuntimePassword $JavaHome {
                Write-Output "Starting the local application at http://127.0.0.1:$Port with trading and Kite requests disabled."
                # Do not capture/redirect native stderr: PowerShell 5.1 can misclassify harmless warnings.
                $ErrorActionPreference = 'Continue'
                & $wrapper @arguments
                $applicationExit = $LASTEXITCODE
                if ($applicationExit -ne 0) {
                    throw "Application process exited with code $applicationExit. Review the startup error above."
                }
            }
        } finally {
            Pop-Location
        }
    } finally {
        if ($null -ne $ownedPassword) { $ownedPassword.Dispose() }
    }
}

if ($MyInvocation.InvocationName -ne '.') {
    Start-LocalApplication @PSBoundParameters
}
