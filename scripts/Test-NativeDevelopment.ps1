# Offline synthetic fixtures only. No Java, Maven, database or provider is invoked.
[CmdletBinding()]
param([switch]$Child)
$ErrorActionPreference = 'Stop'
if (-not $Child) {
    & (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $PSCommandPath -Child
    if ($LASTEXITCODE -ne 0) { throw 'Native launcher synthetic tests failed.' }
    return
}
# Child scope only; never emit inherited values or alter the owner's shell.
foreach ($name in @([Environment]::GetEnvironmentVariables('Process').Keys)) {
    if ($name -match '^(SPRING_|SERVER_|MANAGEMENT_|LOGGING_|OPERATOR_|KITE_|TRADING_|RISK_|DB_|REDIS_|UNIVERSE_|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|CLASSPATH$)') {
        [Environment]::SetEnvironmentVariable($name, $null, 'Process')
    }
}
$temporaryParent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$fixture = Join-Path $temporaryParent ('native-launcher-tests-' + [Guid]::NewGuid().ToString('N'))
$repo = Join-Path $fixture 'repository'
$custody = Join-Path $fixture 'custody'
$classes = Join-Path $repo 'apps\trading-core\target\classes'
$scriptCopy = Join-Path $repo 'scripts\Start-NativeDevelopment.ps1'
$configFile = Join-Path $custody 'native.json'
$sentinel = 'SYNTHETIC-SECRET-DO-NOT-PRINT-' + [Guid]::NewGuid().ToString('N')
$checks = 0
function Assert-Test([bool]$Condition) { if (-not $Condition) { throw 'Synthetic assertion failed.' } }
function Protect-Fixture([string]$Path, [bool]$Directory = $false) {
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl = if ($Directory) { New-Object Security.AccessControl.DirectorySecurity } else { New-Object Security.AccessControl.FileSecurity }
    $acl.SetOwner($sid); $acl.SetAccessRuleProtection($true, $false)
    $rule = New-Object Security.AccessControl.FileSystemAccessRule($sid, 'FullControl', 'Allow')
    $acl.AddAccessRule($rule)
    if ($Directory) { [IO.Directory]::SetAccessControl($Path, $acl) }
    else { [IO.File]::SetAccessControl($Path, $acl) }
}
function Write-Fixture([string]$Path, [string]$Content) {
    [IO.File]::WriteAllText($Path, $Content, (New-Object Text.UTF8Encoding($false)))
    Protect-Fixture $Path
}
function Hash-Fixture([string]$Path) { (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash }
function Set-SyntheticDatasourceApproval($Configuration) {
    # Match the altered datasource settings deliberately: allowlist tests must not pass
    # merely because the owner's supplied approval still names the original values.
    $approval = Get-Content -LiteralPath $Configuration.operationsApprovalFile -Raw | ConvertFrom-Json
    $approval.primaryDatabaseUrl = $Configuration.properties.'spring.datasource.url'
    $approval.primaryDatabaseUser = $Configuration.properties.'spring.datasource.username'
    $approval.registryDatabaseUrl = $Configuration.properties.'operator.entra-development.database-url'
    $approval.registryDatabaseUser = $Configuration.properties.'operator.entra-development.database-user'
    $Configuration.operationsApprovalFile = Join-Path $custody 'mutated-operations.json'
    Write-Fixture $Configuration.operationsApprovalFile ($approval | ConvertTo-Json)
    $Configuration.operationsApprovalSha256 = Hash-Fixture $Configuration.operationsApprovalFile
}
function Check-Config([string]$Name, [scriptblock]$Mutation, [bool]$Accept = $false) {
    $c = $script:validJson | ConvertFrom-Json
    & $Mutation $c
    Write-Fixture $configFile ($c | ConvertTo-Json -Depth 8)
    $accepted = $false; $output = ''
    try { $output = Test-NativeConfiguration $configFile; $accepted = $true }
    catch { $output = $_.Exception.Message }
    Assert-Test ($accepted -eq $Accept)
    Assert-Test (-not $output.Contains($sentinel) -and -not $output.Contains($custody))
    if ($Accept) { Assert-Test ($output -eq 'NATIVE_DEVELOPMENT_DRY_RUN_VALIDATED; applicationStarted=false; credentialsRead=false; networkOperations=0; databaseOperations=0; operationalReadiness=NO_GO') }
    else { Assert-Test ($output -eq 'Native development validation rejected. Review the approved configuration locally; no application was started.') }
    $script:checks++; Write-Output "PASS $Name"
}
try {
    $null = New-Item -ItemType Directory -Path (Split-Path $scriptCopy), $custody, $classes -Force
    Protect-Fixture $custody $true
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Start-NativeDevelopment.ps1') -Destination $scriptCopy
    . $scriptCopy
    $c = Get-Content (Join-Path $PSScriptRoot 'native-development.example.json') -Raw | ConvertFrom-Json
    $c.javaHome = 'C:\Program Files\Java\jdk-21.0.12.1'
    if (-not (Test-Path (Join-Path $c.javaHome 'bin\java.exe'))) { throw 'Installed Java 21 fixture prerequisite unavailable.' }
    $c.credentials.primaryPasswordFile = Join-Path $custody 'primary.secret'
    $c.credentials.registryPasswordFile = Join-Path $custody 'registry.secret'
    $c.credentials.clientSecretFile = Join-Path $custody 'client.secret'
    foreach ($path in $c.credentials.PSObject.Properties.Value) { Write-Fixture $path $sentinel }
    $p = $c.properties
    Assert-Test ($p.'spring.datasource.url' -ceq 'jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev')
    Assert-Test ($p.'operator.entra-development.database-url' -ceq 'jdbc:postgresql://127.0.0.1:55432/phase1447o_registry_dev')
    Assert-Test ($p.'spring.datasource.username' -ceq 'phase1447o_app_runtime')
    Assert-Test ($p.'operator.entra-development.database-user' -ceq 'phase1447o_registry_runtime')
    Assert-Test ($p.'spring.sql.init.mode' -ceq 'never')
    $p.'server.ssl.certificate' = Join-Path $custody 'certificate.pem'
    $p.'server.ssl.certificate-private-key' = Join-Path $custody 'key.pem'
    Write-Fixture $p.'server.ssl.certificate' 'SYNTHETIC certificate reference; no TLS handshake'
    Write-Fixture $p.'server.ssl.certificate-private-key' $sentinel
    $p.'operator.entra-development.issuer' = 'https://login.microsoftonline.com/00000000-0000-0000-0000-000000000001/v2.0'
    $p.'operator.entra-development.client-id' = '00000000-0000-0000-0000-000000000002'
    $p.'operator.entra-development.subject' = 'synthetic-subject'
    $p.'operator.entra-development.authentication-context' = 'c1'
    $p.'operator.entra-development.policy-version' = 'synthetic-v1'
    $p.'operator.entra-development.selected-account' = 'synthetic-account'
    $p.'operator.entra-development.accounts' = 'synthetic-account'
    $p.'operator.entra-development.permissions' = 'RISK_READ'
    $p.'operator.entra-development.absolute-lifetime' = '1800s'
    $p.'operator.entra-development.inactivity' = '600s'
    $p.'operator.entra-development.authentication-age' = '300s'
    $c.approvalFile = Join-Path $custody 'entra-approval.json'
    Write-Fixture $c.approvalFile (@{issuer=$p.'operator.entra-development.issuer';clientId=$p.'operator.entra-development.client-id';subject='synthetic-subject';authenticationContext='c1';policyVersion='synthetic-v1';enforcedAuthenticationStrengthReviewed=$true} | ConvertTo-Json)
    $c.approvalSha256 = Hash-Fixture $c.approvalFile
    $c.operationsApprovalFile = Join-Path $custody 'operations.json'
    Write-Fixture $c.operationsApprovalFile (@{primaryDatabaseUrl=$p.'spring.datasource.url';primaryDatabaseUser=$p.'spring.datasource.username';registryDatabaseUrl=$p.'operator.entra-development.database-url';registryDatabaseUser=$p.'operator.entra-development.database-user';certificateSha256=(Hash-Fixture $p.'server.ssl.certificate');privateKeyFile=$p.'server.ssl.certificate-private-key';tlsApproved=$true;callbackRegistered=$true;retentionApproved=$true;recoveryApproved=$true;retentionReference='synthetic-policy';recoveryReference='synthetic-recovery'} | ConvertTo-Json)
    $c.operationsApprovalSha256 = Hash-Fixture $c.operationsApprovalFile
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $rows = @(); $i = 0
    foreach ($coordinate in @('org.springframework.boot:spring-boot:jar:3.5.16','org.postgresql:postgresql:jar:42.7.11','org.flywaydb:flyway-core:jar:11.7.2','org.flywaydb:flyway-database-postgresql:jar:11.7.2')) {
        $jar = Join-Path $custody ("synthetic-$i.jar"); $i++
        $zip = [IO.Compression.ZipFile]::Open($jar, [IO.Compression.ZipArchiveMode]::Create)
        try { $writer = New-Object IO.StreamWriter($zip.CreateEntry('META-INF/MANIFEST.MF').Open()); $writer.WriteLine('Manifest-Version: 1.0'); $writer.Dispose() } finally { $zip.Dispose() }
        $rows += [pscustomobject]@{Coordinate=$coordinate;Scope='runtime';Bytes=(Get-Item $jar).Length;SHA256=(Hash-Fixture $jar);Path=$jar}
    }
    # An omitted test binary must not enter the application runtime classpath.
    $rows += [pscustomobject]@{Coordinate='synthetic:excluded:jar:1';Scope='test';Bytes=1;SHA256=('0'*64);Path=(Join-Path $custody 'absent-test.jar')}
    $c.inventoryFile = Join-Path $custody 'inventory.csv'
    $rows | Export-Csv -LiteralPath $c.inventoryFile -NoTypeInformation; Protect-Fixture $c.inventoryFile
    $c.inventorySha256 = Hash-Fixture $c.inventoryFile
    foreach ($relative in @('com\kitehybrid\platform\bootstrap\TradingCoreApplication.class','application.yml','application-development.yml','application-entra-development.yml')) {
        $path = Join-Path $classes $relative; $null = New-Item -ItemType Directory (Split-Path $path) -Force
        [IO.File]::WriteAllText($path, 'SYNTHETIC not executable')
    }
    $c.applicationManifestFile = Join-Path $custody 'application.csv'
    Get-ChildItem $classes -Recurse -File | ForEach-Object { [pscustomobject]@{Path=$_.FullName;SHA256=(Hash-Fixture $_.FullName);Bytes=$_.Length} } | Export-Csv -LiteralPath $c.applicationManifestFile -NoTypeInformation
    Protect-Fixture $c.applicationManifestFile; $c.applicationManifestSha256 = Hash-Fixture $c.applicationManifestFile
    $script:validJson = $c | ConvertTo-Json -Depth 8
    Check-Config 'valid references; dry-run; omitted test binary ignored' {} $true
    Check-Config 'missing credential' { param($x) $x.credentials.primaryPasswordFile += '.missing' }
    Check-Config 'missing TLS certificate' { param($x) $x.properties.'server.ssl.certificate' += '.missing' }
    Check-Config 'missing TLS key' { param($x) $x.properties.'server.ssl.certificate-private-key' += '.missing' }
    foreach ($url in @('jdbc:postgresql://127.0.0.1:5432/phase1447o_synthetic','jdbc:postgresql://remote:55432/phase1447o_synthetic','jdbc:postgresql://127.0.0.1:55432/kite_hybrid_dev','jdbc:postgresql://127.0.0.1:55432/trading','jdbc:postgresql://127.0.0.1:55432/evidence_fixture_pg18a','jdbc:postgresql://127.0.0.1:55432/evidence_fixture_flyway13','jdbc:postgresql://127.0.0.1:55432/phase1447o_synthetic?options=unsafe')) {
        foreach ($key in @('spring.datasource.url','operator.entra-development.database-url')) { Check-Config 'unsafe datasource rejected' { param($x) $x.properties.$key = $url; Set-SyntheticDatasourceApproval $x } }
    }
    foreach ($database in @('phase1447o_synthetic','phase1447o_other_dev','evidence_fixture_flyway14')) {
        foreach ($key in @('spring.datasource.url','operator.entra-development.database-url')) {
            Check-Config 'legacy or protected database rejected despite matching approval' {
                param($x) $x.properties.$key = 'jdbc:postgresql://127.0.0.1:55432/' + $database; Set-SyntheticDatasourceApproval $x
            }
        }
    }
    Check-Config 'primary cannot use the approved registry database' {
        param($x) $x.properties.'spring.datasource.url' = $x.properties.'operator.entra-development.database-url'; Set-SyntheticDatasourceApproval $x
    }
    Check-Config 'registry cannot fall back to the approved primary database' {
        param($x) $x.properties.'operator.entra-development.database-url' = $x.properties.'spring.datasource.url'; Set-SyntheticDatasourceApproval $x
    }
    foreach ($username in @('synthetic_app','synthetic_registry','postgres','trading','evidence_fixture_admin','phase1447o_migrator','phase1447o_other_runtime','PHASE1447O_APP_RUNTIME')) {
        foreach ($key in @('spring.datasource.username','operator.entra-development.database-user')) {
            Check-Config 'wrong runtime identity rejected despite matching approval' { param($x) $x.properties.$key = $username; Set-SyntheticDatasourceApproval $x }
        }
    }
    Check-Config 'primary cannot use registry runtime identity' {
        param($x) $x.properties.'spring.datasource.username' = $x.properties.'operator.entra-development.database-user'; Set-SyntheticDatasourceApproval $x
    }
    Check-Config 'registry cannot use primary runtime identity' {
        param($x) $x.properties.'operator.entra-development.database-user' = $x.properties.'spring.datasource.username'; Set-SyntheticDatasourceApproval $x
    }
    foreach ($profiles in @('development','production','development,entra-development,production','entra-development')) { Check-Config 'unsafe profiles' { param($x) $x.properties.'spring.profiles.active' = $profiles } }
    foreach ($profiles in @('development,entra-development,test','development,entra-development,paper','development,entra-development,unreviewed')) { Check-Config 'additional unsafe profile rejected' {param($x) $x.properties.'spring.profiles.active' = $profiles} }
    foreach ($key in @('risk.enabled','trading.enable-live-trading','kite.rest-enabled','kite.market-data.enabled','kite.trading-read.enabled','kite.order-execution.enabled','kite.operator-control.enabled','kite.live-test.enabled','kite.market-data.diagnostic-enabled','kite.trading-read.diagnostic-enabled','universe.diagnostic.enabled','spring.flyway.enabled')) {
        Check-Config 'unsafe feature switch' { param($x) $x.properties.$key = 'true' }
    }
    foreach ($mode in @('always','embedded')) { Check-Config 'automatic SQL initialization rejected' {param($x) $x.properties.'spring.sql.init.mode' = $mode} }
    Check-Config 'missing SQL initialization restriction rejected' {param($x) $x.properties.PSObject.Properties.Remove('spring.sql.init.mode')}
    Check-Config 'alternate Hikari datasource override rejected' {param($x) $x.properties | Add-Member NoteProperty 'spring.datasource.hikari.jdbc-url' 'jdbc:postgresql://127.0.0.1:55432/phase1447o_app_dev'}
    Check-Config 'configuration import override rejected' {param($x) $x.properties | Add-Member NoteProperty 'spring.config.import' 'file:unreviewed.properties'}
    Check-Config 'emergency stop disabled' {param($x) $x.properties.'trading.emergency-stop' = 'false'}
    Check-Config 'live mode' {param($x) $x.properties.'trading.mode' = 'LIVE'}
    Check-Config 'public bind' {param($x) $x.properties.'server.address' = '0.0.0.0'}
    Check-Config 'unapproved callback' {param($x) $x.properties.'operator.entra-development.callback' = 'https://example.invalid/callback'}
    Check-Config 'wrong inventory digest' {param($x) $x.inventorySha256 = '0'*64}
    Check-Config 'missing inventory' {param($x) $x.inventoryFile += '.missing'}
    Check-Config 'missing selected binary' {
        param($x)
        $items = @(Import-Csv $x.inventoryFile); $items[0].Path += '.missing'
        $x.inventoryFile = Join-Path $custody 'missing-binary.csv'
        $items | Export-Csv $x.inventoryFile -NoTypeInformation; Protect-Fixture $x.inventoryFile
        $x.inventorySha256 = Hash-Fixture $x.inventoryFile
    }
    Check-Config 'invalid selected archive with matching hash' {
        param($x)
        $items = @(Import-Csv $x.inventoryFile); $badJar = Join-Path $custody 'invalid.jar'
        Write-Fixture $badJar 'Not a ZIP archive'
        $items[0].Path = $badJar; $items[0].Bytes = (Get-Item $badJar).Length; $items[0].SHA256 = Hash-Fixture $badJar
        $x.inventoryFile = Join-Path $custody 'invalid-archive.csv'
        $items | Export-Csv $x.inventoryFile -NoTypeInformation; Protect-Fixture $x.inventoryFile
        $x.inventorySha256 = Hash-Fixture $x.inventoryFile
    }
    Check-Config 'duplicate selected artifact' {
        param($x)
        $items = @(Import-Csv $x.inventoryFile); $items += $items[0]
        $x.inventoryFile = Join-Path $custody 'duplicate.csv'
        $items | Export-Csv $x.inventoryFile -NoTypeInformation; Protect-Fixture $x.inventoryFile
        $x.inventorySha256 = Hash-Fixture $x.inventoryFile
    }
    Check-Config 'unrecognized dependency scope' {
        param($x)
        $items = @(Import-Csv $x.inventoryFile); $items[0].Scope = 'provided'
        $x.inventoryFile = Join-Path $custody 'scope.csv'
        $items | Export-Csv $x.inventoryFile -NoTypeInformation; Protect-Fixture $x.inventoryFile
        $x.inventorySha256 = Hash-Fixture $x.inventoryFile
    }
    Check-Config 'wrong application digest' {param($x) $x.applicationManifestSha256 = '0'*64}
    Check-Config 'missing installed Java' {param($x) $x.javaHome = Join-Path $custody 'absent-jdk'}
    Check-Config 'TLS disabled' {param($x) $x.properties.'server.ssl.enabled' = 'false'}
    Check-Config 'non-UTC override rejected' {param($x) $x | Add-Member NoteProperty 'jvmArguments' '-Duser.timezone=Asia/Kolkata'}
    Check-Config 'wrong approval binding' {param($x) $x.properties.'operator.entra-development.subject' = 'another-subject'}
    Check-Config 'raw credential property rejected and redacted' {param($x) $x.properties | Add-Member NoteProperty 'spring.datasource.password' $sentinel}
    $env:JAVA_TOOL_OPTIONS = $sentinel
    try { Check-Config 'inherited Java override' {} } finally { Remove-Item Env:JAVA_TOOL_OPTIONS }
    foreach ($override in @('SPRING_DATASOURCE_URL','SPRING_PROFILES_ACTIVE','SPRING_CONFIG_IMPORT','SPRING_APPLICATION_JSON','SPRING_SQL_INIT_MODE','DB_URL','OPERATOR_ENTRADEVELOPMENT_DATABASEURL','KITE_REST_ENABLED','TRADING_ENABLELIVETRADING','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) {
        [Environment]::SetEnvironmentVariable($override, $sentinel, 'Process')
        try { Check-Config 'inherited environment or JVM override rejected without disclosure' {} }
        finally { [Environment]::SetEnvironmentVariable($override, $null, 'Process') }
    }
    $empty = Join-Path $custody 'empty.secret'; [IO.File]::WriteAllText($empty, ''); Protect-Fixture $empty
    Check-Config 'empty credential file' {param($x) $x.credentials.primaryPasswordFile = $empty}
    $unrestricted = Join-Path $custody 'unrestricted.secret'; Write-Fixture $unrestricted $sentinel
    $acl = Get-Acl $unrestricted; $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule(([Security.Principal.SecurityIdentifier]'S-1-1-0'),'Read','Allow'))); [IO.File]::SetAccessControl($unrestricted, $acl)
    Check-Config 'broad credential ACL' {param($x) $x.credentials.primaryPasswordFile = $unrestricted}
    $jar0 = $rows[0].Path; $bytes = [IO.File]::ReadAllBytes($jar0)
    [IO.File]::WriteAllText($jar0, 'corrupt')
    Check-Config 'changed classpath binary' {}
    [IO.File]::WriteAllBytes($jar0, $bytes)
    $extra = Join-Path $classes 'extra.class'; [IO.File]::WriteAllText($extra, 'unexpected')
    Check-Config 'unlisted application output' {}
    Remove-Item -LiteralPath $extra
    $argsCheck = @(Get-NativeArguments 'C:\synthetic path\classes;C:\synthetic path\library.jar')
    Assert-Test ($argsCheck.Count -eq 4 -and $argsCheck[0] -ceq '-Duser.timezone=UTC' -and $argsCheck[1] -ceq '-cp' -and $argsCheck[2].Contains('synthetic path'))
    $checks++; Write-Output 'PASS UTC argument is one literal array element before classpath/main'
    # Production command path has no Java/Maven/process/network/database invocation.
    $tokens=$null; $parseErrors=$null
    $ast=[Management.Automation.Language.Parser]::ParseFile($scriptCopy,[ref]$tokens,[ref]$parseErrors)
    Assert-Test ($parseErrors.Count -eq 0)
    $commands=@($ast.FindAll({param($n) $n -is [Management.Automation.Language.CommandAst]},$true))
    foreach ($command in $commands) {
        Assert-Test ($command.InvocationOperator -eq 'Unknown')
        Assert-Test ($command.GetCommandName() -notmatch '^(Start-Process|Invoke-Expression|Invoke-WebRequest|Invoke-RestMethod|java|mvn|psql|Set-Content|Out-File|Set-Acl|Set-Item)$')
    }
    $checks++; Write-Output 'PASS no execution, network or mutation command path'
    # Exercise the default entry point too; no -DryRun flag is necessary.
    Write-Fixture $configFile $script:validJson
    $out = & (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $scriptCopy -ConfigurationPath $configFile 2>&1 | Out-String
    Assert-Test ($LASTEXITCODE -eq 0 -and $out.Contains('NATIVE_DEVELOPMENT_DRY_RUN_VALIDATED') -and -not $out.Contains($sentinel))
    $checks++; Write-Output 'PASS default command entry is dry-run only'
    Write-Fixture $configFile ('{"broken": "' + $sentinel)
    $out = & (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $scriptCopy -ConfigurationPath $configFile 2>&1 | Out-String
    Assert-Test ($LASTEXITCODE -eq 1 -and $out.Trim() -eq 'NATIVE_DEVELOPMENT_DRY_RUN_REJECTED; applicationStarted=false; operationalReadiness=NO_GO')
    $checks++; Write-Output 'PASS malformed configuration returns only sanitized status and exit 1'
    Write-Output "Native launcher synthetic tests: $checks passed; no Java, network, database or application execution."
} finally {
    # Delete only this test's freshly created, resolved temporary tree.
    $resolved = [IO.Path]::GetFullPath($fixture)
    if (-not $resolved.StartsWith($temporaryParent.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase) -or
        [IO.Path]::GetFileName($resolved) -notmatch '^native-launcher-tests-[a-f0-9]{32}$') { throw 'Synthetic cleanup boundary rejected.' }
    if (Test-Path -LiteralPath $resolved) { Remove-Item -LiteralPath $resolved -Recurse -Force }
}
