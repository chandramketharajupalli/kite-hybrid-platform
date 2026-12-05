# Launch an owner-assisted Kite exchange or read-only check with a real Java console.
[CmdletBinding()]
param(
    [Parameter(Mandatory)] [ValidateSet('KITE-OWNER-CONSOLE-AUTH-01','KITE-OWNER-READ-CHECK-01')] [string]$Approval,
    [Parameter(Mandatory)] [ValidatePattern('^[a-z0-9][a-z0-9-]{0,47}$')] [string]$AttemptId,
    [string]$RegisteredRedirectUrl,
    [string]$JavaHome = 'C:\Program Files\Java\jdk-21.0.12.1'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT -or
    $PSVersionTable.PSEdition -ne 'Core' -or [Console]::IsInputRedirected -or [Console]::IsOutputRedirected) {
    throw 'Run the owner-assisted command directly in a visible Windows PowerShell 7 console.'
}
$readOnlyCheck = $Approval -ceq 'KITE-OWNER-READ-CHECK-01'
$callback = $null
if (-not $readOnlyCheck -and (-not [Uri]::TryCreate($RegisteredRedirectUrl, [UriKind]::Absolute, [ref]$callback) -or
    $RegisteredRedirectUrl -cnotmatch '^http://(?:127\.0\.0\.1|localhost)(?::[0-9]{1,5})?/api/broker/kite/auth/callback$' -or
    $callback.Port -lt 1 -or $callback.Port -gt 65535)) {
    throw 'Enter the exact previously verified loopback callback URL without query or fragment.'
}

$requestedJavaHome = $JavaHome
. (Join-Path $PSScriptRoot 'Initialize-LocalApplication.ps1')
$jdk = Find-LocalApplicationJdk $requestedJavaHome
$java = Join-Path $jdk 'bin/java.exe'
$repo = Split-Path -Parent $PSScriptRoot
$wrapper = Join-Path $repo 'mvnw.cmd'
$root = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteAuthDiagnostic-55439'
$data = Join-Path $root 'data'
$identifierPath = Join-Path $root 'system-identifier.txt'
$keyPath = Join-Path $root 'token-key.credential.xml'
Assert-LocalApplicationPrivatePath $root
Assert-LocalApplicationPrivatePath $identifierPath
Assert-LocalApplicationPrivatePath $keyPath
$identifier = [IO.File]::ReadAllText($identifierPath)
if ($identifier -cnotmatch '^[0-9]{19,20}$' -or $identifier -in @('7703302551191064340','7713151317417665228','7715065384338227840')) {
    throw 'The isolated auth store setup receipt is invalid.'
}
$control = & 'C:\Program Files\PostgreSQL\18\bin\pg_controldata.exe' -D $data
if ($LASTEXITCODE -ne 0 -or -not ($control -match '^Database cluster state:\s+in production\s*$') -or
    -not ($control -match ('^Database system identifier:\s+' + $identifier + '\s*$'))) {
    throw 'The retained isolated 55439 store must be running under its verified identity.'
}
$listeners = @([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners())
$db = @($listeners | Where-Object Port -eq 55439)
if ($db.Count -ne 1 -or -not $db[0].Address.Equals([Net.IPAddress]::Loopback)) {
    throw 'The isolated auth store must listen only on 127.0.0.1:55439.'
}
if (-not $readOnlyCheck -and @($listeners | Where-Object Port -eq $callback.Port).Count) {
    throw 'The callback port must be free. This console workflow does not receive the callback over HTTP.'
}

$resultDirectory = Join-Path $repo 'target/kite-owner-console'
$null = New-Item -ItemType Directory -Path $resultDirectory -Force
$resultPath = Join-Path $resultDirectory "kite-owner-console-$AttemptId.json"
$admissionPath = Join-Path $resultDirectory "kite-owner-console-$AttemptId.admitted"
$classpathFile = Join-Path $resultDirectory "classpath-$([Guid]::NewGuid().ToString('N')).txt"
$classes = Join-Path $repo 'apps/trading-core/target/classes'
if ((Test-Path -LiteralPath $resultPath) -or (Test-Path -LiteralPath $admissionPath)) {
    throw 'This owner-assisted attempt ID has already been used.'
}

$password = $null
$key = $null
Push-Location -LiteralPath $repo
try {
    Invoke-LocalApplicationBuildEnvironment $jdk {
        & $wrapper -o -B -ntp -pl apps/trading-core '-DskipTests' compile dependency:build-classpath `
            '-DincludeScope=runtime' "-Dmdep.outputFile=$classpathFile"
        if ($LASTEXITCODE -ne 0) { throw 'The offline owner-assisted console build failed.' }
    }
    $dependencies = [IO.File]::ReadAllText($classpathFile).Trim()
    if ($dependencies -notmatch 'postgresql-42\.7\.11\.jar' -or $dependencies -match '["\r\n]') {
        throw 'The offline classpath does not contain the expected runtime dependencies.'
    }
    $classpath = $classes + [IO.Path]::PathSeparator + $dependencies
    $saved = Import-Clixml -LiteralPath $keyPath
    if ($saved -isnot [Management.Automation.PSCredential] -or
        $saved.UserName -cne 'kite_auth_diagnostic_token_key' -or $saved.Password.Length -ne 44) {
        throw 'The existing isolated Windows-encrypted token key was not verified.'
    }
    $key = $saved.Password
    $password = Read-Host 'Password for kite_auth_diagnostic_app' -AsSecureString
    if ($null -eq $password -or $password.Length -eq 0) { throw 'The isolated database password is required.' }

    $admission = [IO.File]::Open($admissionPath, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    $admission.Dispose()
    Invoke-LocalApplicationBuildEnvironment $jdk {
        $settings = @{
            KITE_OWNER_CONSOLE_APPROVAL = $Approval
            KITE_OWNER_CONSOLE_RESULT_PATH = $resultPath
            KITE_DIAGNOSTIC_SYSTEM_IDENTIFIER = $identifier
            KITE_DIAGNOSTIC_DATABASE_PASSWORD = ([Net.NetworkCredential]::new('', $password)).Password
            KITE_TOKEN_ENCRYPTION_KEY = ([Net.NetworkCredential]::new('', $key)).Password
            ENABLE_LIVE_TRADING = 'false'
            TRADING_ENABLE_LIVE_TRADING = 'false'
            EMERGENCY_STOP = 'true'
        }
        if ($readOnlyCheck) {
            $main = 'com.kitehybrid.platform.broker.infrastructure.kite.KiteOwnerConsoleReadCheck'
            $returnMarker = 'KITE_OWNER_READ_CHECK_RETURN'
        } else {
            $settings.KITE_REDIRECT_URL = $RegisteredRedirectUrl
            $main = 'com.kitehybrid.platform.broker.infrastructure.kite.KiteOwnerConsoleAuthentication'
            $returnMarker = 'KITE_OWNER_CONSOLE_RETURN'
        }
        try {
            foreach ($name in $settings.Keys) {
                [Environment]::SetEnvironmentVariable($name, [string]$settings[$name], 'Process')
            }
            & $java '-Duser.timezone=UTC' '-Dsun.net.http.retryPost=false' -cp $classpath $main
            $javaExit = $LASTEXITCODE
            Write-Host "$returnMarker ExitCode=$javaExit"
            if ($javaExit -ne 0) { throw 'The owner-assisted Kite command did not verify. Leave the attempt at one.' }
        } finally {
            foreach ($name in $settings.Keys) {
                [Environment]::SetEnvironmentVariable($name, [NullString]::Value, 'Process')
            }
            $settings.Clear()
        }
    }
} finally {
    if ($null -ne $password) { $password.Dispose() }
    if ($null -ne $key) { $key.Dispose() }
    Pop-Location
}
