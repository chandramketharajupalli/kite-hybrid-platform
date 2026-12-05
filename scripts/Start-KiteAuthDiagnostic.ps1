# Start the existing isolated, single-attempt Java login flow.
[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string]$RegisteredRedirectUrl,
    [string]$JavaHome = 'C:\Program Files\Java\jdk-21.0.12.1'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT -or
    $PSVersionTable.PSEdition -ne 'Core' -or [Console]::IsInputRedirected) {
    throw 'Run this in a visible local Windows PowerShell 7 console.'
}
$callback = $null
if (-not [Uri]::TryCreate($RegisteredRedirectUrl, [UriKind]::Absolute, [ref]$callback) -or
    $RegisteredRedirectUrl -cnotmatch '^http://(?:127\.0\.0\.1|localhost)(?::[0-9]{1,5})?/api/broker/kite/auth/callback$' -or
    $callback.Port -lt 1 -or $callback.Port -gt 65535) {
    throw 'The verified portal URL must be HTTP on localhost or 127.0.0.1, with a free port and the exact callback path.'
}

$requestedJavaHome = $JavaHome
. (Join-Path $PSScriptRoot 'Initialize-LocalApplication.ps1')
$jdk = Find-LocalApplicationJdk $requestedJavaHome
$repo = Split-Path -Parent $PSScriptRoot
$wrapper = Join-Path $repo 'mvnw.cmd'
$root = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteAuthDiagnostic-55439'
$data = Join-Path $root 'data'
$identifierPath = Join-Path $root 'system-identifier.txt'
$keyPath = Join-Path $root 'token-key.credential.xml'
Assert-LocalApplicationPrivatePath $root
Assert-LocalApplicationPrivatePath $identifierPath
$identifier = [IO.File]::ReadAllText($identifierPath)
if ($identifier -cnotmatch '^[0-9]{19,20}$' -or $identifier -in @('7703302551191064340','7713151317417665228','7715065384338227840')) {
    throw 'The isolated auth store setup receipt is invalid.'
}
$control = & 'C:\Program Files\PostgreSQL\18\bin\pg_controldata.exe' -D $data
if ($LASTEXITCODE -ne 0 -or -not ($control -match '^Database cluster state:\s+in production\s*$') -or
    -not ($control -match ('^Database system identifier:\s+' + $identifier + '\s*$'))) {
    throw 'The running isolated auth store identity did not match.'
}
$listeners = @([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners())
$db = @($listeners | Where-Object Port -eq 55439)
if ($db.Count -ne 1 -or -not $db[0].Address.Equals([Net.IPAddress]::Loopback)) {
    throw 'The isolated auth store must listen only on 127.0.0.1:55439.'
}
if (@($listeners | Where-Object Port -eq $callback.Port).Count) {
    throw 'The registered callback port is already occupied. Leave the existing listener running.'
}

$key = $null
$apiKey = $null
$apiSecret = $null
$databasePassword = $null
try {
    if (-not (Test-Path -LiteralPath $keyPath)) {
        $key = New-LocalApplicationPassword
        [Management.Automation.PSCredential]::new('kite_auth_diagnostic_token_key', $key) |
            Export-Clixml -LiteralPath $keyPath -Depth 3 -NoClobber
        $key.Dispose()
        $key = $null
    }
    Assert-LocalApplicationPrivatePath $keyPath
    $saved = Import-Clixml -LiteralPath $keyPath
    if ($saved -isnot [Management.Automation.PSCredential] -or
        $saved.UserName -cne 'kite_auth_diagnostic_token_key' -or $saved.Password.Length -ne 44) {
        throw 'The saved isolated encryption key was not verified.'
    }
    $key = $saved.Password
    $databasePassword = Read-Host 'Password for kite_auth_diagnostic_app' -AsSecureString
    $apiKey = Read-Host 'API key of the existing registered Kite app' -AsSecureString
    $apiSecret = Read-Host 'API secret of the same Kite app' -AsSecureString
    foreach ($secret in @($databasePassword, $apiKey, $apiSecret)) {
        if ($null -eq $secret -or $secret.Length -eq 0) { throw 'A required local credential was empty.' }
    }
    $settings = @{
        SPRING_PROFILES_ACTIVE = 'kite-isolated-diagnostic'
        SPRING_CONFIG_NAME = 'application'
        SPRING_CONFIG_LOCATION = 'classpath:/'
        SPRING_FLYWAY_ENABLED = 'false'
        SPRING_SQL_INIT_MODE = 'never'
        SERVER_ADDRESS = '127.0.0.1'
        SERVER_PORT = [string]$callback.Port
        SERVER_FORWARD_HEADERS_STRATEGY = 'none'
        SERVER_TOMCAT_ACCESSLOG_ENABLED = 'false'
        KITE_DIAGNOSTIC_ENABLED = 'true'
        KITE_DIAGNOSTIC_APPROVAL = 'PHASE-14.60I-KITE-DIAGNOSTIC-01'
        KITE_DIAGNOSTIC_SYSTEM_IDENTIFIER = $identifier
        KITE_DIAGNOSTIC_DATABASE_PASSWORD = ([Net.NetworkCredential]::new('', $databasePassword)).Password
        KITE_API_KEY = ([Net.NetworkCredential]::new('', $apiKey)).Password
        KITE_API_SECRET = ([Net.NetworkCredential]::new('', $apiSecret)).Password
        KITE_TOKEN_ENCRYPTION_KEY = ([Net.NetworkCredential]::new('', $key)).Password
        KITE_REDIRECT_URL = $RegisteredRedirectUrl
        KITE_REST_ENABLED = 'false'
        KITE_MARKET_DATA_ENABLED = 'false'
        KITE_ORDER_EXECUTION_ENABLED = 'false'
        ENABLE_LIVE_TRADING = 'false'
        TRADING_ENABLE_LIVE_TRADING = 'false'
        EMERGENCY_STOP = 'true'
    }
    Push-Location -LiteralPath $repo
    try {
        Invoke-LocalApplicationBuildEnvironment $jdk {
            try {
                foreach ($name in $settings.Keys) {
                    [Environment]::SetEnvironmentVariable($name, [string]$settings[$name], 'Process')
                }
                Write-Host "Starting the isolated Kite login listener on port $($callback.Port)."
                & $wrapper -o -pl apps/trading-core '-Dspring-boot.run.main-class=com.kitehybrid.platform.broker.infrastructure.kite.KiteDiagnosticApplication' '-Dspring-boot.run.jvmArguments=-Duser.timezone=UTC' spring-boot:run
                if ($LASTEXITCODE -ne 0) { throw 'The isolated login application exited with an error.' }
            } finally {
                foreach ($name in $settings.Keys) {
                    [Environment]::SetEnvironmentVariable($name, [NullString]::Value, 'Process')
                }
            }
        }
    } finally {
        $settings.Clear()
        Pop-Location
    }
} finally {
    foreach ($secret in @($databasePassword, $apiKey, $apiSecret, $key)) {
        if ($null -ne $secret) { $secret.Dispose() }
    }
}
