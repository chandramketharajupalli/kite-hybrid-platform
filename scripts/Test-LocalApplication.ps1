# Inert launcher regressions. The credential fixture uses synthetic input and is deleted.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Start-LocalApplication.ps1')
. (Join-Path $PSScriptRoot 'Initialize-LocalApplication.ps1')

function Assert-LocalApplication([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
}

$fixture = ConvertTo-SecureString 'synthetic-runtime-password-fixture' -AsPlainText -Force
$touched = @('SPRING_APPLICATION_JSON', 'SPRING_CONFIG_LOCATION', 'SPRING_PROFILES_ACTIVE',
    'KITE_REST_ENABLED', 'KITE_API_SECRET', 'OPERATOR_ENTRA_DEVELOPMENT_ENABLED',
    'DB_PASSWORD', 'JAVA_HOME', 'JDK_JAVA_OPTIONS', 'MAVEN_ARGS', 'MAVEN_SKIP_RC', 'PGPASSWORD',
    'LOCAL_APPLICATION_TEST_KEEP')
$before = @{}
foreach ($name in $touched) { $before[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
$passed = 0
try {
    $settings = Get-LocalApplicationEnvironment 8099
    Assert-LocalApplication ($settings['DB_URL'] -ceq 'jdbc:postgresql://127.0.0.1:55434/phase1447o_app_dev') 'Wrong application target.'
    Assert-LocalApplication ($settings['DB_USER'] -ceq 'phase1447o_app_runtime') 'Bootstrap identity used for runtime.'
    Assert-LocalApplication ($settings['SPRING_PROFILES_ACTIVE'] -ceq 'development') 'Unexpected profile.'
    Assert-LocalApplication ($settings['SPRING_CONFIG_NAME'] -ceq 'application' -and $settings['SPRING_CONFIG_LOCATION'] -ceq 'classpath:/') 'External Spring configuration can override the local binding.'
    Assert-LocalApplication ($settings['SERVER_ADDRESS'] -ceq '127.0.0.1' -and $settings['SERVER_PORT'] -ceq '8099') 'Wrong HTTP binding.'
    Assert-LocalApplication ($settings['SPRING_FLYWAY_ENABLED'] -ceq 'false' -and $settings['SPRING_SQL_INIT_MODE'] -ceq 'never') 'Startup can perform DDL.'
    Assert-LocalApplication ($settings['TRADING_MODE'] -ceq 'PAPER' -and $settings['EMERGENCY_STOP'] -ceq 'true') 'Trading defaults changed.'
    Assert-LocalApplication ($settings['MANAGEMENT_ENDPOINT_HEALTH_ENABLED'] -ceq 'true' -and $settings['MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED'] -ceq 'true') 'Readiness endpoint is disabled.'
    Assert-LocalApplication ($settings['MANAGEMENT_ENDPOINT_HEALTH_GROUP_READINESS_INCLUDE'] -ceq 'readinessState,db' -and $settings['MANAGEMENT_HEALTH_DB_ENABLED'] -ceq 'true') 'Readiness does not require a real database connection.'
    Assert-LocalApplication ($settings['MANAGEMENT_HEALTH_REDIS_ENABLED'] -ceq 'false') 'Readiness requires Redis.'
    foreach ($name in @('ENABLE_LIVE_TRADING', 'KITE_REST_ENABLED', 'KITE_MARKET_DATA_ENABLED',
        'KITE_MARKET_DATA_DIAGNOSTIC_ENABLED', 'KITE_TRADING_READ_ENABLED',
        'KITE_TRADING_READ_DIAGNOSTIC_ENABLED', 'KITE_ORDER_EXECUTION_ENABLED',
        'KITE_OPERATOR_CONTROL_ENABLED', 'KITE_LIVE_TEST_ENABLED', 'RISK_ENABLED',
        'UNIVERSE_DIAGNOSTIC_ENABLED', 'OPERATOR_ENTRA_DEVELOPMENT_ENABLED')) {
        Assert-LocalApplication ($settings[$name] -ceq 'false') 'An operational feature is enabled.'
    }
    $passed++

    $arguments = @(Get-LocalApplicationMavenArguments)
    Assert-LocalApplication ($arguments -ccontains '-Dspring-boot.run.main-class=com.kitehybrid.platform.bootstrap.TradingCoreApplication') 'Application main class is ambiguous.'
    Assert-LocalApplication ($arguments -ccontains '-Dspring-boot.run.jvmArguments=-Duser.timezone=UTC') 'Application UTC setting missing.'
    Assert-LocalApplication ($arguments[-1] -ceq 'spring-boot:run') 'Launcher does not start the application.'
    Assert-LocalApplication (-not ($arguments -match '(?i)password|secret|token')) 'Credential argument present.'
    $passed++

    [Environment]::SetEnvironmentVariable('SPRING_APPLICATION_JSON', '{"spring":{"profiles":{"active":"live"}}}', 'Process')
    [Environment]::SetEnvironmentVariable('SPRING_CONFIG_LOCATION', 'synthetic-override', 'Process')
    [Environment]::SetEnvironmentVariable('SPRING_PROFILES_ACTIVE', 'paper,live', 'Process')
    [Environment]::SetEnvironmentVariable('KITE_REST_ENABLED', 'true', 'Process')
    [Environment]::SetEnvironmentVariable('KITE_API_SECRET', 'synthetic-inherited-value', 'Process')
    [Environment]::SetEnvironmentVariable('OPERATOR_ENTRA_DEVELOPMENT_ENABLED', 'true', 'Process')
    [Environment]::SetEnvironmentVariable('DB_PASSWORD', 'synthetic-previous-value', 'Process')
    [Environment]::SetEnvironmentVariable('JAVA_HOME', 'synthetic-previous-jdk', 'Process')
    [Environment]::SetEnvironmentVariable('JDK_JAVA_OPTIONS', '-Dspring.profiles.active=live', 'Process')
    [Environment]::SetEnvironmentVariable('MAVEN_ARGS', '-Dspring-boot.run.arguments=--kite.rest-enabled=true', 'Process')
    [Environment]::SetEnvironmentVariable('PGPASSWORD', 'synthetic-bootstrap-value', 'Process')
    [Environment]::SetEnvironmentVariable('LOCAL_APPLICATION_TEST_KEEP', 'untouched', 'Process')
    $seeded = @{}
    foreach ($name in $touched) { $seeded[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }

    Invoke-LocalApplicationEnvironment $settings $fixture 'synthetic-selected-jdk' {
        foreach ($name in @('SPRING_APPLICATION_JSON', 'KITE_API_SECRET',
            'JDK_JAVA_OPTIONS', 'MAVEN_ARGS', 'PGPASSWORD')) {
            Assert-LocalApplication ($null -eq [Environment]::GetEnvironmentVariable($name, 'Process')) 'Inherited override leaked into application.'
        }
        Assert-LocalApplication ($env:SPRING_PROFILES_ACTIVE -ceq 'development') 'Injected profile won.'
        Assert-LocalApplication ($env:SPRING_CONFIG_LOCATION -ceq 'classpath:/') 'Injected configuration location won.'
        Assert-LocalApplication ($env:KITE_REST_ENABLED -ceq 'false') 'Provider enabled.'
        Assert-LocalApplication ($env:DB_PASSWORD -ceq 'synthetic-runtime-password-fixture') 'Runtime credential missing.'
        Assert-LocalApplication ($env:JAVA_HOME -ceq 'synthetic-selected-jdk') 'Selected Java home missing.'
        Assert-LocalApplication ($env:LOCAL_APPLICATION_TEST_KEEP -ceq 'untouched') 'Unrelated environment changed.'
    }
    foreach ($name in $touched) {
        Assert-LocalApplication ([Environment]::GetEnvironmentVariable($name, 'Process') -ceq $seeded[$name]) 'Environment not restored after exit.'
    }
    $passed++

    $caught = $false
    try {
        Invoke-LocalApplicationEnvironment $settings $fixture 'synthetic-selected-jdk' {
            throw 'SYNTHETIC_APPLICATION_FAILURE'
        }
    } catch {
        if ($_.Exception.Message -cne 'SYNTHETIC_APPLICATION_FAILURE') { throw }
        $caught = $true
    }
    Assert-LocalApplication $caught 'Application failure was hidden.'
    foreach ($name in $touched) {
        Assert-LocalApplication ([Environment]::GetEnvironmentVariable($name, 'Process') -ceq $seeded[$name]) 'Environment not restored after failure.'
    }
    $passed++

    $empty = [Security.SecureString]::new()
    try {
        $rejected = $false
        try { Invoke-LocalApplicationEnvironment $settings $empty 'synthetic-selected-jdk' { throw 'ACTION_MUST_NOT_RUN' } }
        catch {
            if ($_.Exception.Message -cne 'An application runtime password is required.') { throw }
            $rejected = $true
        }
        Assert-LocalApplication $rejected 'Empty credential was accepted.'
    } finally { $empty.Dispose() }
    $passed++

    if ([Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT) {
        $repository = Split-Path -Parent $PSScriptRoot
        $fixtureRoot = Join-Path $repository 'apps/trading-core/target'
        $null = New-Item -ItemType Directory -Path $fixtureRoot -Force
        $fixtureDirectory = Join-Path $fixtureRoot ('local-application-test-' + [Guid]::NewGuid().ToString('N'))
        $credentialPath = Join-Path $fixtureDirectory 'synthetic.credential.xml'
        $recovered = $null
        try {
            New-LocalApplicationPrivateDirectory $fixtureDirectory
            Save-LocalApplicationCredential $credentialPath $fixture
            $ciphertext = Get-Content -LiteralPath $credentialPath -Raw
            Assert-LocalApplication (-not $ciphertext.Contains('synthetic-runtime-password-fixture')) 'Credential fixture contains cleartext.'
            $recovered = Read-LocalApplicationCredential $credentialPath
            Assert-LocalApplication ((ConvertTo-LocalApplicationSecretLine $recovered) -ceq
                (ConvertTo-LocalApplicationSecretLine $fixture)) 'Windows credential did not round-trip.'
        } finally {
            if ($null -ne $recovered) { $recovered.Dispose() }
            if (Test-Path -LiteralPath $credentialPath -PathType Leaf) {
                Remove-Item -LiteralPath $credentialPath
            }
            if (Test-Path -LiteralPath $fixtureDirectory -PathType Container) {
                [IO.Directory]::Delete($fixtureDirectory, $false)
            }
        }
        $passed++
    }
    [Environment]::SetEnvironmentVariable('DB_PASSWORD', [NullString]::Value, 'Process')
    [Environment]::SetEnvironmentVariable('MAVEN_SKIP_RC', [NullString]::Value, 'Process')
    Invoke-LocalApplicationEnvironment $settings $fixture 'synthetic-selected-jdk' {}
    Assert-LocalApplication ($null -eq [Environment]::GetEnvironmentVariable('DB_PASSWORD', 'Process')) 'An absent runtime password setting was not restored.'
    Invoke-LocalApplicationBuildEnvironment 'synthetic-selected-jdk' {
        Assert-LocalApplication ($null -eq [Environment]::GetEnvironmentVariable('SPRING_APPLICATION_JSON', 'Process')) 'An inherited override reached the build.'
    }
    Assert-LocalApplication ($null -eq [Environment]::GetEnvironmentVariable('MAVEN_SKIP_RC', 'Process')) 'An absent build setting was not restored.'
    $passed++
    Write-Output "LOCAL_APPLICATION_INERT_TESTS_PASS cases=$passed"
} finally {
    foreach ($name in $touched) {
        if ($null -eq $before[$name]) {
            [Environment]::SetEnvironmentVariable($name, [NullString]::Value, 'Process')
        } else {
            [Environment]::SetEnvironmentVariable($name, $before[$name], 'Process')
        }
    }
    $fixture.Dispose()
}
