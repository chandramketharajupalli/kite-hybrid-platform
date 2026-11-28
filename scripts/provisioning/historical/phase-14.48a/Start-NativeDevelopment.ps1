# Phase 14.48A: validation only. There is deliberately no process-start path.
[CmdletBinding()]
param([string]$ConfigurationPath, [switch]$DryRun)

function Stop-NativeValidation { throw 'Native development validation rejected. Review the approved configuration locally; no application was started.' }

function Assert-NativeFields($Object, [string[]]$Names) {
    if ($null -eq $Object) { Stop-NativeValidation }
    $actual = @($Object.PSObject.Properties.Name)
    if (@(Compare-Object ($actual | Sort-Object) ($Names | Sort-Object)).Count) { Stop-NativeValidation }
}

function Get-NativeFile([string]$Path, [switch]$External) {
    if ([string]::IsNullOrWhiteSpace($Path) -or $Path -notmatch '^[A-Za-z]:[\\/]' -or $Path.StartsWith('\\')) { Stop-NativeValidation }
    $full = [IO.Path]::GetFullPath($Path)
    if ($full -match '[;\r\n]' -or $full.Substring(2).Contains(':')) { Stop-NativeValidation }
    if ($External -and $full.StartsWith($script:NativeRoot + '\', [StringComparison]::OrdinalIgnoreCase)) { Stop-NativeValidation }
    $item = Get-Item -LiteralPath $full -Force -ErrorAction Stop
    if ($item.PSIsContainer -or $item.Length -eq 0) { Stop-NativeValidation }
    for ($part = $item; $null -ne $part; $part = $part.Parent) {
        if ($part.Attributes -band [IO.FileAttributes]::ReparsePoint) { Stop-NativeValidation }
        if ($part -is [IO.FileInfo]) { $part = $part.Directory; if ($part.Attributes -band [IO.FileAttributes]::ReparsePoint) { Stop-NativeValidation } }
    }
    return $item
}

function Assert-NativeCustody([string]$Path) {
    $file = Get-NativeFile $Path -External
    $allowed = @([Security.Principal.WindowsIdentity]::GetCurrent().User.Value, 'S-1-5-18', 'S-1-5-32-544')
    foreach ($entry in @($file.FullName, $file.DirectoryName)) {
        $acl = Get-Acl -LiteralPath $entry -ErrorAction Stop
        if (-not $acl.AreAccessRulesProtected -or $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $allowed) { Stop-NativeValidation }
        foreach ($rule in $acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier])) {
            if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $allowed) { Stop-NativeValidation }
        }
    }
}

function Assert-NativeHash([string]$Path, [string]$Expected) {
    if ($Expected -cnotmatch '^[a-fA-F0-9]{64}$' -or (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash -ine $Expected) { Stop-NativeValidation }
}

function Get-NativeArguments([string]$Classpath) {
    # Literal array elements preserve the dotted JVM option under Windows PowerShell.
    return @('-Duser.timezone=UTC', '-cp', $Classpath, 'com.kitehybrid.platform.bootstrap.TradingCoreApplication')
}

function Test-NativeConfiguration([string]$Path) {
    $ErrorActionPreference = 'Stop'
    $script:NativeRoot = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
    try {
        # Do not read inherited values: even diagnostics must not dump credentials.
        $overrideNames = @([Environment]::GetEnvironmentVariables('Process').Keys | Where-Object {
            $_ -match '^(SPRING_|SERVER_|MANAGEMENT_|LOGGING_|OPERATOR_|KITE_|TRADING_|RISK_|DB_|REDIS_|UNIVERSE_|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|CLASSPATH$)'
        })
        if ($overrideNames.Count) { Stop-NativeValidation }
        Assert-NativeCustody $Path
        if ((Get-Item -LiteralPath $Path).Length -gt 65536) { Stop-NativeValidation }
        $c = Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json
        Assert-NativeFields $c @('schemaVersion','javaHome','inventoryFile','inventorySha256','applicationManifestFile','applicationManifestSha256','credentials','approvalFile','approvalSha256','operationsApprovalFile','operationsApprovalSha256','properties')
        if ($c.schemaVersion -cne 'NativeDevelopment.v1') { Stop-NativeValidation }
        Assert-NativeFields $c.credentials @('primaryPasswordFile','registryPasswordFile','clientSecretFile')
        foreach ($reference in $c.credentials.PSObject.Properties.Value) { Assert-NativeCustody $reference }
        if (@($c.credentials.PSObject.Properties.Value | Sort-Object -Unique).Count -ne 3) { Stop-NativeValidation }

        $fixed = [ordered]@{
            'spring.profiles.active' = 'development,entra-development'
            'operator.entra-development.enabled' = 'true'
            'server.address' = '127.0.0.1'; 'server.port' = '8443'; 'server.ssl.enabled' = 'true'
            'server.forward-headers-strategy' = 'none'; 'server.servlet.session.tracking-modes' = 'cookie'
            'server.servlet.session.cookie.name' = 'JSESSIONID'; 'server.servlet.session.cookie.path' = '/'
            'server.servlet.session.cookie.secure' = 'true'; 'server.servlet.session.cookie.http-only' = 'true'
            'server.servlet.session.cookie.same-site' = 'lax'; 'spring.flyway.enabled' = 'false'
            'spring.flyway.clean-disabled' = 'true'; 'trading.mode' = 'PAPER'; 'trading.emergency-stop' = 'true'
            'trading.enable-live-trading' = 'false'; 'risk.enabled' = 'false'; 'kite.rest-enabled' = 'false'
            'kite.market-data.enabled' = 'false'; 'kite.trading-read.enabled' = 'false'
            'kite.order-execution.enabled' = 'false'; 'kite.operator-control.enabled' = 'false'; 'kite.live-test.enabled' = 'false'
            'kite.market-data.diagnostic-enabled' = 'false'; 'kite.trading-read.diagnostic-enabled' = 'false'
            'universe.diagnostic.enabled' = 'false'; 'trading.foundation-api.enabled' = 'false'
            'server.tomcat.accesslog.enabled' = 'false'; 'spring.mvc.log-request-details' = 'false'
            'logging.level.org.springframework.web.client' = 'WARN'; 'logging.level.org.springframework.http' = 'WARN'
            'logging.level.org.springframework.security.oauth2' = 'WARN'; 'logging.level.com.nimbusds' = 'WARN'
            'management.endpoint.env.show-values' = 'never'; 'management.endpoint.configprops.show-values' = 'never'
            'management.endpoint.health.show-details' = 'never'
            'operator.entra-development.callback' = 'https://localhost:8443/api/development/operator-auth/callback'
        }
        $variable = @('spring.datasource.url','spring.datasource.username','operator.entra-development.database-url',
            'operator.entra-development.database-user','server.ssl.certificate','server.ssl.certificate-private-key',
            'operator.entra-development.issuer','operator.entra-development.client-id','operator.entra-development.subject',
            'operator.entra-development.authentication-context','operator.entra-development.policy-version',
            'operator.entra-development.selected-account','operator.entra-development.accounts','operator.entra-development.permissions',
            'operator.entra-development.absolute-lifetime','operator.entra-development.inactivity','operator.entra-development.authentication-age')
        Assert-NativeFields $c.properties (@($fixed.Keys) + $variable)
        $p = @{}
        foreach ($property in $c.properties.PSObject.Properties) {
            if ($property.Value -isnot [string] -or [string]::IsNullOrWhiteSpace($property.Value) -or
                $property.Value -match '[<>\x00-\x1f]' -or $property.Value.Contains('${')) { Stop-NativeValidation }
            $p[$property.Name] = $property.Value
        }
        foreach ($key in $fixed.Keys) { if ($p[$key] -cne $fixed[$key]) { Stop-NativeValidation } }
        foreach ($key in @('spring.datasource.url','operator.entra-development.database-url')) {
            if ($p[$key] -cnotmatch '^jdbc:postgresql://127\.0\.0\.1:55432/phase1447o_[a-z0-9_]{1,40}$') { Stop-NativeValidation }
        }
        foreach ($key in @('spring.datasource.username','operator.entra-development.database-user')) {
            if ($p[$key] -cnotmatch '^[a-z_][a-z0-9_]{0,62}$' -or $p[$key] -in @('postgres','trading','evidence_fixture_admin')) { Stop-NativeValidation }
        }
        if ($p['spring.datasource.username'] -eq $p['operator.entra-development.database-user']) { Stop-NativeValidation }
        if ($p['operator.entra-development.issuer'] -cnotmatch '^https://login\.microsoftonline\.com/[a-fA-F0-9-]{36}/v2\.0$' -or
            $p['operator.entra-development.client-id'] -cnotmatch '^[a-fA-F0-9-]{36}$') { Stop-NativeValidation }
        foreach ($key in @('subject','authentication-context','policy-version','selected-account')) {
            if ($p['operator.entra-development.' + $key].Length -gt 256) { Stop-NativeValidation }
        }
        $accounts = @($p['operator.entra-development.accounts'].Split(','))
        if ($accounts.Count -gt 64 -or $p['operator.entra-development.selected-account'] -cnotin $accounts) { Stop-NativeValidation }
        foreach ($account in $accounts) { if ([string]::IsNullOrWhiteSpace($account) -or $account.Length -gt 256) { Stop-NativeValidation } }
        foreach ($permission in $p['operator.entra-development.permissions'].Split(',')) {
            if ($permission -cnotin @('INSTRUMENTS_READ','STRATEGIES_READ','QUALIFICATIONS_READ','SIGNALS_READ','POSITIONS_READ','ORDERS_READ','RISK_READ')) { Stop-NativeValidation }
        }
        $seconds = @{}
        foreach ($key in @('absolute-lifetime','inactivity','authentication-age')) {
            $value = $p['operator.entra-development.' + $key]
            if ($value -cnotmatch '^([1-9][0-9]{0,4})s$') { Stop-NativeValidation }
            $seconds[$key] = [int]$Matches[1]
        }
        if ($seconds['absolute-lifetime'] -gt 86400 -or $seconds.inactivity -gt $seconds['absolute-lifetime'] -or $seconds['authentication-age'] -gt 3600) { Stop-NativeValidation }
        foreach ($key in @('server.ssl.certificate','server.ssl.certificate-private-key')) { Assert-NativeCustody $p[$key] }

        foreach ($kind in @('approval','operationsApproval')) {
            $file = $c.($kind + 'File'); Assert-NativeCustody $file
            if ((Get-Item -LiteralPath $file).Length -gt 16384) { Stop-NativeValidation }
            Assert-NativeHash $file $c.($kind + 'Sha256')
        }
        $approval = Get-Content -LiteralPath $c.approvalFile -Raw | ConvertFrom-Json
        Assert-NativeFields $approval @('issuer','clientId','subject','authenticationContext','policyVersion','enforcedAuthenticationStrengthReviewed')
        $bindings = @{issuer='issuer';clientId='client-id';subject='subject';authenticationContext='authentication-context';policyVersion='policy-version'}
        foreach ($key in $bindings.Keys) { if ($approval.$key -cne $p['operator.entra-development.' + $bindings[$key]]) { Stop-NativeValidation } }
        if ($approval.enforcedAuthenticationStrengthReviewed -isnot [bool] -or -not $approval.enforcedAuthenticationStrengthReviewed) { Stop-NativeValidation }
        $ops = Get-Content -LiteralPath $c.operationsApprovalFile -Raw | ConvertFrom-Json
        Assert-NativeFields $ops @('primaryDatabaseUrl','primaryDatabaseUser','registryDatabaseUrl','registryDatabaseUser','certificateSha256','privateKeyFile','tlsApproved','callbackRegistered','retentionApproved','recoveryApproved','retentionReference','recoveryReference')
        $bindings = @{primaryDatabaseUrl='spring.datasource.url';primaryDatabaseUser='spring.datasource.username';registryDatabaseUrl='operator.entra-development.database-url';registryDatabaseUser='operator.entra-development.database-user';privateKeyFile='server.ssl.certificate-private-key'}
        foreach ($key in $bindings.Keys) { if ($ops.$key -cne $p[$bindings[$key]]) { Stop-NativeValidation } }
        foreach ($key in @('tlsApproved','callbackRegistered','retentionApproved','recoveryApproved')) { if ($ops.$key -isnot [bool] -or -not $ops.$key) { Stop-NativeValidation } }
        foreach ($key in @('retentionReference','recoveryReference')) { if ([string]::IsNullOrWhiteSpace($ops.$key) -or $ops.$key -match '[<>]') { Stop-NativeValidation } }
        Assert-NativeHash $p['server.ssl.certificate'] $ops.certificateSha256

        $java = Get-NativeFile (Join-Path $c.javaHome 'bin/java.exe')
        $release = Get-NativeFile (Join-Path $c.javaHome 'release')
        if ($java.VersionInfo.ProductVersion -notmatch '^21\.' -or (Get-Content -LiteralPath $release.FullName -Raw) -notmatch '(?m)^JAVA_VERSION="21(?:\.|\")') { Stop-NativeValidation }
        Add-Type -AssemblyName System.IO.Compression
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        Assert-NativeCustody $c.inventoryFile; Assert-NativeHash $c.inventoryFile $c.inventorySha256
        $inventory = @(Import-Csv -LiteralPath $c.inventoryFile)
        if (-not $inventory.Count) { Stop-NativeValidation }
        foreach ($row in $inventory) {
            Assert-NativeFields $row @('Coordinate','Scope','Bytes','SHA256','Path')
            if ($row.Scope -cnotin @('compile','runtime','test')) { Stop-NativeValidation }
        }
        $selected = @($inventory | Where-Object { $_.Scope -in @('compile','runtime') })
        $jars = @(); $coordinates = @{}; $paths = @{}
        foreach ($artifact in $selected) {
            Assert-NativeFields $artifact @('Coordinate','Scope','Bytes','SHA256','Path')
            if ($artifact.Coordinate -cnotmatch '^([\w.-]+):([\w.-]+):jar:([\w.-]+)$') { Stop-NativeValidation }
            $identity = $Matches[1] + ':' + $Matches[2]
            if ($coordinates.ContainsKey($identity)) { Stop-NativeValidation }
            $coordinates[$identity] = $artifact.Coordinate
            $jar = Get-NativeFile $artifact.Path
            if ($jar.Extension -ine '.jar' -or $paths.ContainsKey($jar.FullName) -or $jar.Length -ne [long]$artifact.Bytes) { Stop-NativeValidation }
            $paths[$jar.FullName] = $true
            Assert-NativeHash $jar.FullName $artifact.SHA256
            $zip = [IO.Compression.ZipFile]::OpenRead($jar.FullName)
            try { if (-not $zip.GetEntry('META-INF/MANIFEST.MF')) { Stop-NativeValidation } } finally { $zip.Dispose() }
            $jars += $jar.FullName
        }
        foreach ($required in @('org.springframework.boot:spring-boot:jar:3.5.16','org.postgresql:postgresql:jar:42.7.11','org.flywaydb:flyway-core:jar:11.7.2','org.flywaydb:flyway-database-postgresql:jar:11.7.2')) {
            if ($required -cnotin @($coordinates.Values)) { Stop-NativeValidation }
        }
        Assert-NativeCustody $c.applicationManifestFile; Assert-NativeHash $c.applicationManifestFile $c.applicationManifestSha256
        $classes = [IO.Path]::GetFullPath((Join-Path $script:NativeRoot 'apps/trading-core/target/classes'))
        $manifest = @(Import-Csv -LiteralPath $c.applicationManifestFile)
        $actual = @(Get-ChildItem -LiteralPath $classes -Recurse -Force -File | ForEach-Object { $_.FullName })
        if (-not $manifest.Count -or @($manifest.Path | Sort-Object -Unique).Count -ne $manifest.Count -or
            @(Compare-Object ($actual | Sort-Object) ($manifest.Path | Sort-Object)).Count) { Stop-NativeValidation }
        foreach ($row in $manifest) {
            Assert-NativeFields $row @('Path','SHA256','Bytes')
            $file = Get-NativeFile $row.Path
            if (-not $file.FullName.StartsWith($classes + '\', [StringComparison]::OrdinalIgnoreCase) -or $file.Length -ne [long]$row.Bytes) { Stop-NativeValidation }
            Assert-NativeHash $file.FullName $row.SHA256
        }
        foreach ($required in @('com/kitehybrid/platform/bootstrap/TradingCoreApplication.class','application.yml','application-development.yml','application-entra-development.yml')) {
            $null = Get-NativeFile (Join-Path $classes $required)
        }
        # Include every reviewed compile/runtime binary; never use the integration-test classpath.
        $arguments = @(Get-NativeArguments (($classes + ';') + ($jars -join ';')))
        if ($arguments.Count -ne 4 -or $arguments[0] -cne '-Duser.timezone=UTC') { Stop-NativeValidation }
        # These bindings are prepared in memory only. Credentials are not opened or exported.
        $p['operator.entra-development.database-password-file'] = $c.credentials.registryPasswordFile
        $p['operator.entra-development.client-credential-file'] = $c.credentials.clientSecretFile
        $p['operator.entra-development.approval-file'] = $c.approvalFile
        $p['operator.entra-development.approval-sha256'] = $c.approvalSha256.ToLowerInvariant()
        # A later authorized runner must supply the primary password through a private child environment.
        return 'NATIVE_DEVELOPMENT_DRY_RUN_VALIDATED; applicationStarted=false; credentialsRead=false; networkOperations=0; databaseOperations=0; operationalReadiness=NO_GO'
    } catch {
        # Never forward parser, ACL, path, certificate, or configuration exception details.
        Stop-NativeValidation
    }
}

if ($MyInvocation.InvocationName -ne '.') {
    try {
        Test-NativeConfiguration $ConfigurationPath
    } catch {
        Write-Output 'NATIVE_DEVELOPMENT_DRY_RUN_REJECTED; applicationStarted=false; operationalReadiness=NO_GO'
        exit 1
    }
}
