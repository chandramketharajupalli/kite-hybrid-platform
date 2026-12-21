#Requires -Version 7.2
[CmdletBinding()]
param(
    [ValidateSet('Inspect', 'Prepare', 'Verify')]
    [string] $Mode = 'Inspect',
    [string] $PacketDirectory,
    [string] $ExpectedManifestSha256
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$targetRoot = Join-Path $repo 'target'
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$port = 55446
$database = 'eod_ownership_v27_baseline'
$administrator = 'eod_ownership_v27_bootstrap'
$owner = 'eod_ownership_v27_owner'
$producer = 'eod_ownership_v27_producer'
$reader = 'eod_ownership_v27_reader'
$attributes = 'NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS'
$versions = @(1..10) + @(27)
$migrationSources = @(
    'migration/V1__platform_baseline.sql'
    'migration/V2__kite_access_tokens.sql'
    'migration/V3__kite_login_attempts.sql'
    'migration/V4__orders.sql'
    'migration/V5__risk_decisions.sql'
    'migration/V6__reconciliation_audit.sql'
    'migration/V7__order_broker_correlation.sql'
    'migration/V8__strategy_evaluations.sql'
    'migration/V9__execution_authorization_audit.sql'
    'migration/V10__unique_broker_order_identity.sql'
    'eod-ownership/V27__approved_eod_ownership.sql'
)

function Assert-LocalPath([string] $Path, [bool] $Directory = $false) {
    if (![IO.Path]::IsPathFullyQualified($Path) -or [IO.Path]::GetPathRoot($Path) -cnotmatch '^[A-Za-z]:\\$') {
        throw 'EOD_OWNERSHIP_V27_BASELINE_NONLOCAL_PATH'
    }
    $item = Get-Item -LiteralPath $Path -Force
    if (($item -is [IO.DirectoryInfo]) -ne $Directory) { throw 'EOD_OWNERSHIP_V27_BASELINE_PATH_KIND' }
    while ($null -ne $item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'EOD_OWNERSHIP_V27_BASELINE_REPARSE_POINT' }
        $item = if ($item -is [IO.DirectoryInfo]) { $item.Parent } else { $item.Directory }
    }
}

function Read-LocalBytes([string] $Path) {
    Assert-LocalPath $Path
    return ,([IO.File]::ReadAllBytes($Path))
}

function Get-Digest([byte[]] $Bytes) {
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Bytes))
}

function Get-FlywayChecksum([byte[]] $Bytes) {
    # Flyway hashes UTF-8 line contents after removing a leading BOM and line endings.
    $text = $utf8.GetString($Bytes)
    if ($text.Length -gt 0 -and $text[0] -ceq [char]0xFEFF) { $text = $text.Substring(1) }
    $crc = [uint32]::MaxValue
    foreach ($byte in $utf8.GetBytes($text.Replace("`r", '').Replace("`n", ''))) {
        $index = [int](($crc -bxor [uint32]$byte) -band 255)
        $crc = [uint32](($crc -shr 8) -bxor $crcTable[$index])
    }
    [BitConverter]::ToInt32([BitConverter]::GetBytes([uint32]($crc -bxor [uint32]::MaxValue)), 0)
}

function Assert-Inventory([string] $Directory, [string[]] $Expected) {
    Assert-LocalPath $Directory $true
    $actual = @(Get-ChildItem -LiteralPath $Directory -Force -Name)
    if ($actual.Count -ne $Expected.Count -or @(Compare-Object -CaseSensitive $Expected $actual).Count) {
        throw 'EOD_OWNERSHIP_V27_BASELINE_EXACT_INVENTORY_MISMATCH'
    }
}

function Assert-FreshTarget([string] $PrivateParent, [string] $PrivateLeaf) {
    Assert-LocalPath $PrivateParent $true
    if (@(Get-ChildItem -LiteralPath $PrivateParent -Force -Name | Where-Object { $_ -ieq $PrivateLeaf }).Count) {
        throw 'EOD_OWNERSHIP_V27_BASELINE_TARGET_ALREADY_EXISTS'
    }
    $netsh = Join-Path ([Environment]::SystemDirectory) 'netsh.exe'
    Assert-LocalPath $netsh
    try {
        $endpoint = @(Get-NetTCPConnection -ErrorAction Stop | Where-Object LocalPort -EQ $port)
    } catch {
        throw 'EOD_OWNERSHIP_V27_BASELINE_PORT_IN_USE_OR_UNVERIFIED'
    }
    if ($endpoint.Count) {
        throw 'EOD_OWNERSHIP_V27_BASELINE_PORT_IN_USE_OR_UNVERIFIED'
    }
    foreach ($family in @('ipv4', 'ipv6')) {
        $ranges = @(& $netsh interface $family show excludedportrange protocol=tcp 2>$null)
        if ($LASTEXITCODE -ne 0 -or -not ($ranges -match '^\s*-{3,}\s+-{3,}\s*$')) {
            throw 'EOD_OWNERSHIP_V27_BASELINE_EXCLUSIONS_UNVERIFIED'
        }
        foreach ($range in $ranges) {
            if ($range -match '^\s*(\d+)\s+(\d+)\s*\*?\s*$' -and
                [int]$Matches[1] -le $port -and [int]$Matches[2] -ge $port) {
                throw 'EOD_OWNERSHIP_V27_BASELINE_PORT_RESERVED'
            }
        }
    }
}

function New-RoleStep([string] $Database, [string] $ActiveRole, [string] $Transaction, [string[]] $Statements) {
    [ordered]@{ database = $Database; sessionUser = $administrator; activeRole = $ActiveRole
        transaction = $Transaction; statements = $Statements }
}

Assert-LocalPath $targetRoot $true
if ($Mode -eq 'Inspect') {
    if ($PSBoundParameters.ContainsKey('PacketDirectory') -or $PSBoundParameters.ContainsKey('ExpectedManifestSha256')) {
        throw 'EOD_OWNERSHIP_V27_BASELINE_INSPECT_ARGUMENTS'
    }
} else {
    if ([string]::IsNullOrWhiteSpace($PacketDirectory)) { throw 'EOD_OWNERSHIP_V27_BASELINE_PACKET_REQUIRED' }
    $packet = [IO.Path]::GetFullPath($PacketDirectory, $repo)
    if ([IO.Path]::GetDirectoryName($packet) -ine $targetRoot -or
        [IO.Path]::GetFileName($packet) -cnotmatch '^eod-ownership-v27-baseline-packet-55446-[a-z0-9]+(?:-[a-z0-9]+)*$') {
        throw 'EOD_OWNERSHIP_V27_BASELINE_PACKET_PATH_REJECTED'
    }
    if ($Mode -eq 'Prepare') {
        if ($PSBoundParameters.ContainsKey('ExpectedManifestSha256') -or (Test-Path -LiteralPath $packet)) {
            throw 'EOD_OWNERSHIP_V27_BASELINE_PREPARE_ARGUMENTS_OR_EXISTS'
        }
    } elseif ($ExpectedManifestSha256 -cnotmatch '^[A-F0-9]{64}$') {
        throw 'EOD_OWNERSHIP_V27_BASELINE_MANIFEST_PIN_REQUIRED'
    }
}

$privateParent = [Environment]::GetFolderPath('LocalApplicationData')
$privateLeaf = 'KiteEodOwnershipV27Baseline-01'
Assert-FreshTarget $privateParent $privateLeaf
$dataDirectory = Join-Path (Join-Path $privateParent $privateLeaf) 'data'
$postgresBin = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'PostgreSQL/18/bin'
Assert-LocalPath $postgresBin $true
$nativePins = [ordered]@{}
foreach ($name in @('initdb.exe', 'postgres.exe', 'pg_ctl.exe', 'pg_controldata.exe', 'psql.exe')) {
    $nativePins[$name] = Get-Digest (Read-LocalBytes (Join-Path $postgresBin $name))
}

$crcTable = [uint32[]]::new(256)
$polynomial = [uint32]3988292384
for ($i = 0; $i -lt $crcTable.Length; $i++) {
    $entry = [uint32]$i
    for ($bit = 0; $bit -lt 8; $bit++) {
        $entry = if ($entry -band 1) { ($entry -shr 1) -bxor $polynomial } else { $entry -shr 1 }
    }
    $crcTable[$i] = $entry
}

$contents = [ordered]@{}
$sources = [ordered]@{}
$migrationNames = @($migrationSources | ForEach-Object { Split-Path -Leaf $_ })
$inventory = @('version,path,sha256,flywayChecksum')
$checksums = for ($i = 0; $i -lt $migrationSources.Count; $i++) {
    $source = 'apps/trading-core/src/main/resources/db/' + $migrationSources[$i]
    $member = 'migrations/' + $migrationNames[$i]
    $bytes = Read-LocalBytes (Join-Path $repo $source)
    $contents[$member] = $bytes
    $sources[$source] = Get-Digest $bytes
    $checksum = Get-FlywayChecksum $bytes
    $inventory += "$($versions[$i]),$member,$($sources[$source]),$checksum"
    $checksum
}
$contents['migration-inputs.csv'] = $utf8.GetBytes(($inventory -join "`n") + "`n")
$catalogSource = 'scripts/provisioning/eod-ownership-v27-baseline/verify-baseline.sql'
$contents['verify-baseline.sql'] = Read-LocalBytes (Join-Path $repo $catalogSource)
$sources[$catalogSource] = Get-Digest $contents['verify-baseline.sql']
$catalog = $utf8.GetString($contents['verify-baseline.sql']) -creplace '(?m)^--[^\r\n]*\r?\n', ''
$history = @([regex]::Matches($catalog, "\((\d+), '(\d+)', '(V[^']+)', (-?\d+)\)"))
$catalogGrammar = $catalog -creplace "'(?:''|[^'])*'", "''"
if (!$catalog.TrimStart().StartsWith('WITH expected_history(') -or !$catalog.TrimEnd().EndsWith('AS baseline_verified;') -or
    ([regex]::Matches($catalogGrammar, ';')).Count -ne 1 -or $history.Count -ne $versions.Count -or
    $catalogGrammar -match '\b(ALTER|CREATE|DROP|GRANT|REVOKE|SET|INSERT|UPDATE|DELETE|MERGE|COPY|CALL|TRUNCATE|DO)\b') {
    throw 'EOD_OWNERSHIP_V27_BASELINE_CATALOG_SCOPE'
}
for ($i = 0; $i -lt $history.Count; $i++) {
    $fields = $history[$i].Groups
    if ([int]$fields[1].Value -ne $i + 1 -or [int]$fields[2].Value -ne $versions[$i] -or
        $fields[3].Value -cne $migrationNames[$i] -or [int]$fields[4].Value -ne $checksums[$i]) {
        throw 'EOD_OWNERSHIP_V27_BASELINE_CATALOG_HISTORY'
    }
}

$rolePlan = [ordered]@{
    status = 'offline-plan'; initAuthorized = $false; startupAuthorized = $false; roleActivationAuthorized = $false
    host = '127.0.0.1'; port = $port; bootstrapDatabase = 'postgres'; database = $database
    bootstrapAdministrator = $administrator; owner = $owner; producer = $producer; reader = $reader
    sessionPolicy = [ordered]@{
        defaultTransactionReadOnly = $true; readbackRequiresFreshReadOnlySession = $true
        writableSessionPrerequisite = 'Verify the authorized cluster identity, loopback endpoint, database and bootstrap role on each fresh connection before allowing writes.'
        guardedWritableSessionSetup = @('SET SESSION default_transaction_read_only=off', "SET SESSION statement_timeout='30s'", "SET SESSION lock_timeout='5s'")
    }
    steps = @(
        (New-RoleStep 'postgres' $administrator 'single' @(
            "CREATE ROLE $owner $attributes"
            "CREATE ROLE $producer $attributes"
            "CREATE ROLE $reader $attributes"
        ))
        (New-RoleStep 'postgres' $administrator 'autocommit' @(
            "CREATE DATABASE $database WITH OWNER $owner TEMPLATE template0 ENCODING 'UTF8' ALLOW_CONNECTIONS false"
        ))
        (New-RoleStep 'postgres' $administrator 'single' @(
            "REVOKE ALL PRIVILEGES ON DATABASE $database FROM PUBLIC"
            "SET LOCAL ROLE $owner"
            "GRANT CONNECT ON DATABASE $database TO $producer"
            "GRANT CONNECT ON DATABASE $database TO $reader"
            'RESET ROLE'
            "ALTER DATABASE $database SET default_transaction_read_only TO on"
            "ALTER DATABASE $database WITH ALLOW_CONNECTIONS true"
        ))
        (New-RoleStep $database $administrator 'single' @(
            "ALTER SCHEMA public OWNER TO $owner"
            'REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC'
        ))
        (New-RoleStep $database $administrator 'session' @("SET ROLE $owner"))
        (New-RoleStep $database $owner 'single' @(
            'REVOKE ALL PRIVILEGES ON SCHEMA trading FROM PUBLIC'
            'REVOKE ALL PRIVILEGES ON FUNCTION trading.eod_approved_ownership_append_only() FROM PUBLIC'
        ))
    )
}
$contents['role-plan.json'] = $utf8.GetBytes(($rolePlan | ConvertTo-Json -Depth 8 -Compress) + "`n")

$contents['flyway.conf'] = $utf8.GetBytes((@(
    'flyway.locations=filesystem:migrations'
    'flyway.target=27'
    'flyway.defaultSchema=public'
    'flyway.schemas=public'
    'flyway.table=flyway_schema_history'
    'flyway.createSchemas=false'
    'flyway.baselineOnMigrate=false'
    'flyway.outOfOrder=false'
    'flyway.validateOnMigrate=true'
    'flyway.validateMigrationNaming=true'
    'flyway.group=true'
    'flyway.cleanDisabled=true'
    'flyway.skipDefaultCallbacks=true'
    'flyway.failOnMissingLocations=true'
    'flyway.executeInTransaction=true'
    'flyway.mixed=false'
    'flyway.lockRetryCount=0'
) -join "`n") + "`n")
$contents['pg_hba.conf'] = $utf8.GetBytes((@(
    "host postgres $administrator 127.0.0.1/32 scram-sha-256"
    "host $database $administrator 127.0.0.1/32 scram-sha-256"
    'host all all 0.0.0.0/0 reject'
    'host all all ::/0 reject'
) -join "`n") + "`n")
$contents['pg_ident.conf'] = [byte[]]::new(0)

$target = [ordered]@{
    format = 'EodOwnershipV27BaselineTarget/v1'; host = '127.0.0.1'; port = $port
    dataDirectory = $dataDirectory.Replace('\', '/'); postgresBinDirectory = $postgresBin.Replace('\', '/')
    serverMajor = 18; dataChecksumsRequired = $true; defaultTransactionReadOnly = $true
    hbaFileRelativeToPacket = 'pg_hba.conf'; identFileRelativeToPacket = 'pg_ident.conf'
    database = $database; administrator = $administrator; owner = $owner; producer = $producer; reader = $reader
    runtimeInitiallyNoLogin = $true; runtimeInitialDatabasePrivilege = 'CONNECT'
    runtimeInitialSchemaOrObjectPrivileges = @(); dormantRoleAttributes = $attributes.Split(' ')
    migrationVersions = $versions; flywayLocationRelativeToPacket = 'migrations'
    flywayTarget = '27'; historyTable = 'public.flyway_schema_history'
    flywayOutOfOrder = $false; flywayBaselineOnMigrate = $false; flywayGroup = $true; flywayCleanDisabled = $true
    clusterInitialized = $false; systemIdentifier = $null; effectiveDatabaseRolesVerified = $false
    initAuthorized = $false; startupAuthorized = $false; roleActivationAuthorized = $false
    grantCommissioningAuthorized = $false
}
$contents['target.json'] = $utf8.GetBytes(($target | ConvertTo-Json -Depth 8 -Compress) + "`n")
$hashes = [ordered]@{}
foreach ($member in $contents.Keys) { $hashes[$member] = Get-Digest $contents[$member] }
$manifest = [ordered]@{
    format = 'EodOwnershipV27BaselineManifest/v1'; files = $hashes; sourceInputs = $sources
    nativeExecutables = $nativePins; preparationScriptSHA256 = Get-Digest (Read-LocalBytes $PSCommandPath)
}
$contents['manifest.json'] = $utf8.GetBytes(($manifest | ConvertTo-Json -Depth 8 -Compress) + "`n")
$manifestDigest = Get-Digest $contents['manifest.json']

if ($Mode -eq 'Prepare') {
    $staging = Join-Path $targetRoot ('eod-ownership-v27-baseline-stage-' + [Guid]::NewGuid().ToString('N'))
    if (Test-Path -LiteralPath $staging) { throw 'EOD_OWNERSHIP_V27_BASELINE_STAGING_EXISTS' }
    $migrationStage = Join-Path $staging 'migrations'
    try {
        [void][IO.Directory]::CreateDirectory($migrationStage)
        Assert-LocalPath $migrationStage $true
        foreach ($member in $contents.Keys) {
            [IO.File]::WriteAllBytes((Join-Path $staging $member), $contents[$member])
        }
        [IO.Directory]::Move($staging, $packet)
    } finally {
        if (Test-Path -LiteralPath $staging -PathType Container) {
            Assert-LocalPath $staging $true
            foreach ($member in $contents.Keys) {
                $file = Join-Path $staging $member
                if (Test-Path -LiteralPath $file -PathType Leaf) {
                    Assert-LocalPath $file
                    [IO.File]::Delete($file)
                }
            }
            if (Test-Path -LiteralPath $migrationStage -PathType Container) {
                Assert-LocalPath $migrationStage $true
                [IO.Directory]::Delete($migrationStage)
            }
            [IO.Directory]::Delete($staging)
        }
    }
}
if ($Mode -ne 'Inspect') {
    $migrationPacket = Join-Path $packet 'migrations'
    Assert-Inventory $packet (@($contents.Keys | Where-Object { $_ -cnotlike 'migrations/*' }) + @('migrations'))
    Assert-Inventory $migrationPacket $migrationNames
    if ($Mode -eq 'Verify' -and $ExpectedManifestSha256 -cne $manifestDigest) {
        throw 'EOD_OWNERSHIP_V27_BASELINE_MANIFEST_PIN_MISMATCH'
    }
    foreach ($member in $contents.Keys) {
        if ((Get-Digest (Read-LocalBytes (Join-Path $packet $member))) -cne (Get-Digest $contents[$member])) {
            throw 'EOD_OWNERSHIP_V27_BASELINE_PACKET_HASH_MISMATCH'
        }
    }
}

[pscustomobject]@{
    outcome = 'OFFLINE_V27_BASELINE_INPUTS_VERIFIED'; mode = $Mode; manifestSha256 = $manifestDigest
    host = $target.host; port = $port; database = $database; owner = $owner; producer = $producer; reader = $reader
    migrations = $versions; rolePlanVerified = $true
    clusterInitialized = $false; effectiveDatabaseRolesVerified = $false
    initAuthorized = $false; startupAuthorized = $false; roleActivationAuthorized = $false
} | ConvertTo-Json -Compress
