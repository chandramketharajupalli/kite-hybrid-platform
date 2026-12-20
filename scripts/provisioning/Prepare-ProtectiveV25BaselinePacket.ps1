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
$port = 55445
$database = 'protective_v25_baseline'
$administrator = 'protective_v25_bootstrap'
$owner = 'protective_v25_owner'
$runtime = 'protective_v25_runtime'
$versions = @(1..10) + @(25)
$attributes = 'NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS'
$sourceRoot = 'apps/trading-core/src/main/resources/db'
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
    'protective-exit/V25__protective_exit_claims.sql'
)

function Assert-LocalPath([string] $Path, [bool] $Directory = $false) {
    if (![IO.Path]::IsPathFullyQualified($Path) -or [IO.Path]::GetPathRoot($Path) -cnotmatch '^[A-Za-z]:\\$') {
        throw 'PROTECTIVE_V25_BASELINE_NONLOCAL_PATH'
    }
    $item = Get-Item -LiteralPath $Path -Force
    if (($item -is [IO.DirectoryInfo]) -ne $Directory) { throw 'PROTECTIVE_V25_BASELINE_PATH_KIND' }
    while ($null -ne $item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'PROTECTIVE_V25_BASELINE_REPARSE_POINT'
        }
        $item = if ($item -is [IO.DirectoryInfo]) { $item.Parent } else { $item.Directory }
    }
}

function Read-Bytes([string] $Path) {
    Assert-LocalPath $Path
    return ,([IO.File]::ReadAllBytes($Path))
}

function Get-Digest([byte[]] $Bytes) {
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Bytes))
}

function Get-FlywayChecksum([byte[]] $Bytes) {
    # Flyway feeds the UTF-8 bytes of each line to Java CRC32, excluding BOM and line delimiters.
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
    $actual = @(Get-ChildItem -LiteralPath $Directory -Force -Name)
    if ($actual.Count -ne $Expected.Count -or
        @(Compare-Object -CaseSensitive $Expected $actual).Count) {
        throw 'PROTECTIVE_V25_BASELINE_EXACT_INVENTORY_MISMATCH'
    }
}

function Assert-FreshEndpoint {
    $netstat = Join-Path ([Environment]::SystemDirectory) 'netstat.exe'
    $netsh = Join-Path ([Environment]::SystemDirectory) 'netsh.exe'
    Assert-LocalPath $netstat
    Assert-LocalPath $netsh
    $rows = @(& $netstat -ano 2>$null)
    if ($LASTEXITCODE -ne 0 -or !$rows.Count -or
        @($rows | Where-Object { $_ -match "^\s*TCP\s+\S+:${port}\s+" }).Count) {
        throw 'PROTECTIVE_V25_BASELINE_PORT_IN_USE_OR_UNVERIFIED'
    }
    foreach ($family in @('ipv4', 'ipv6')) {
        $ranges = @(& $netsh interface $family show excludedportrange protocol=tcp 2>$null)
        if ($LASTEXITCODE -ne 0 -or
            !@($ranges | Where-Object { $_ -match '^\s*-{3,}\s+-{3,}\s*$' }).Count) {
            throw 'PROTECTIVE_V25_BASELINE_EXCLUSIONS_UNVERIFIED'
        }
        foreach ($range in $ranges) {
            if ($range -match '^\s*(\d+)\s+(\d+)\s*\*?\s*$' -and
                [int]$Matches[1] -le $port -and [int]$Matches[2] -ge $port) {
                throw 'PROTECTIVE_V25_BASELINE_PORT_RESERVED'
            }
        }
    }
}

Assert-LocalPath $targetRoot $true
$packet = $null
if ($Mode -eq 'Inspect') {
    if ($PSBoundParameters.ContainsKey('PacketDirectory') -or $PSBoundParameters.ContainsKey('ExpectedManifestSha256')) {
        throw 'PROTECTIVE_V25_BASELINE_INSPECT_ARGUMENTS'
    }
} else {
    if ([string]::IsNullOrWhiteSpace($PacketDirectory)) { throw 'PROTECTIVE_V25_BASELINE_PACKET_REQUIRED' }
    $packet = [IO.Path]::GetFullPath($PacketDirectory, $repo)
    if ([IO.Path]::GetDirectoryName($packet) -ine $targetRoot -or
        [IO.Path]::GetFileName($packet) -cnotmatch '^protective-v25-baseline-packet-55445-[a-z0-9]+(?:-[a-z0-9]+)*$') {
        throw 'PROTECTIVE_V25_BASELINE_PACKET_PATH_REJECTED'
    }
    if ($Mode -eq 'Prepare') {
        if ($PSBoundParameters.ContainsKey('ExpectedManifestSha256') -or (Test-Path -LiteralPath $packet)) {
            throw 'PROTECTIVE_V25_BASELINE_PREPARE_ARGUMENTS_OR_EXISTS'
        }
    } elseif ($ExpectedManifestSha256 -cnotmatch '^[A-F0-9]{64}$') {
        throw 'PROTECTIVE_V25_BASELINE_MANIFEST_PIN_REQUIRED'
    }
}

$privateParent = [Environment]::GetFolderPath('LocalApplicationData')
$privateLeaf = 'KiteProtectiveV25Baseline-01'
Assert-LocalPath $privateParent $true
if (@(Get-ChildItem -LiteralPath $privateParent -Force -Name | Where-Object { $_ -ieq $privateLeaf }).Count) {
    throw 'PROTECTIVE_V25_BASELINE_TARGET_ALREADY_EXISTS'
}
$dataDirectory = Join-Path (Join-Path $privateParent $privateLeaf) 'data'
Assert-FreshEndpoint

$postgresBin = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'PostgreSQL/18/bin'
Assert-LocalPath $postgresBin $true
$nativePins = [ordered]@{}
foreach ($name in @('initdb.exe', 'postgres.exe', 'pg_ctl.exe', 'pg_controldata.exe', 'psql.exe')) {
    $nativePins[$name] = Get-Digest (Read-Bytes (Join-Path $postgresBin $name))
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
    $relative = "$sourceRoot/$($migrationSources[$i])"
    $member = "migrations/$($migrationNames[$i])"
    $bytes = Read-Bytes (Join-Path $repo $relative)
    $contents[$member] = $bytes
    $sources[$relative] = Get-Digest $bytes
    Get-FlywayChecksum $bytes
}
for ($i = 0; $i -lt $migrationSources.Count; $i++) {
    $relative = "$sourceRoot/$($migrationSources[$i])"
    $inventory += "$($versions[$i]),migrations/$($migrationNames[$i]),$($sources[$relative]),$($checksums[$i])"
}
$contents['migration-inputs.csv'] = $utf8.GetBytes(($inventory -join "`n") + "`n")
foreach ($name in @('role-plan.json', 'verify-baseline.sql')) {
    $relative = "scripts/provisioning/protective-v25-baseline/$name"
    $contents[$name] = Read-Bytes (Join-Path $repo $relative)
    $sources[$relative] = Get-Digest $contents[$name]
}

$rolePlan = ConvertFrom-Json -InputObject ($utf8.GetString($contents['role-plan.json'])) -AsHashtable
$steps = @($rolePlan.steps)
$roleStatements = @(
    "CREATE ROLE $owner $attributes"
    "CREATE ROLE $runtime $attributes"
    "CREATE DATABASE $database WITH OWNER $owner TEMPLATE template0 ENCODING 'UTF8' ALLOW_CONNECTIONS false"
    "REVOKE ALL PRIVILEGES ON DATABASE $database FROM PUBLIC"
    "SET LOCAL ROLE $owner"
    "GRANT CONNECT ON DATABASE $database TO $runtime"
    'RESET ROLE'
    "ALTER DATABASE $database SET default_transaction_read_only TO on"
    "ALTER DATABASE $database WITH ALLOW_CONNECTIONS true"
    "ALTER SCHEMA public OWNER TO $owner"
    'REVOKE ALL PRIVILEGES ON SCHEMA public FROM PUBLIC'
    "SET ROLE $owner"
    'REVOKE ALL PRIVILEGES ON SCHEMA trading FROM PUBLIC'
    'REVOKE ALL PRIVILEGES ON FUNCTION trading.protective_exit_claim_advance_only() FROM PUBLIC'
    'REVOKE ALL PRIVILEGES ON FUNCTION trading.protective_exit_fill_append_only() FROM PUBLIC'
)
if ($rolePlan.status -cne 'offline-plan' -or $rolePlan.initAuthorized -cne $false -or
    $rolePlan.startupAuthorized -cne $false -or $rolePlan.roleActivationAuthorized -cne $false -or
    $rolePlan.host -cne '127.0.0.1' -or $rolePlan.port -ne $port -or $rolePlan.bootstrapDatabase -cne 'postgres' -or
    $rolePlan.database -cne $database -or $rolePlan.bootstrapAdministrator -cne $administrator -or
    $rolePlan.owner -cne $owner -or $rolePlan.runtime -cne $runtime -or
    $rolePlan.sessionPolicy.defaultTransactionReadOnly -cne $true -or
    $rolePlan.sessionPolicy.readbackRequiresFreshReadOnlySession -cne $true -or
    ($rolePlan.sessionPolicy.guardedWritableSessionSetup -join '|') -cne
        "SET SESSION default_transaction_read_only=off|SET SESSION statement_timeout='30s'|SET SESSION lock_timeout='5s'" -or
    $steps.Count -ne 6 -or @($steps | Where-Object { $_.sessionUser -cne $administrator }).Count -or
    ($steps.database -join ',') -cne "postgres,postgres,postgres,$database,$database,$database" -or
    ($steps.transaction -join ',') -cne 'single,autocommit,single,single,session,single' -or
    @($steps[0..3] | Where-Object { $_.activeRole -cne $administrator }).Count -or
    $steps[4].activeRoleBeforeStatements -cne $administrator -or $steps[4].activeRoleAfterStatements -cne $owner -or
    $steps[5].activeRole -cne $owner -or
    (($steps | ForEach-Object { @($_.statements).Count }) -join ',') -cne '2,1,6,2,1,3' -or
    (($steps | ForEach-Object { $_.statements }) -join "`n") -cne ($roleStatements -join "`n")) {
    throw 'PROTECTIVE_V25_BASELINE_ROLE_PLAN_SCOPE'
}

$catalog = $utf8.GetString($contents['verify-baseline.sql']) -creplace '(?m)^--[^\r\n]*\r?\n', ''
$history = @([regex]::Matches($catalog, "\((\d+), '(\d+)', '(V[^']+)', (-?\d+)\)"))
$catalogGrammar = $catalog -creplace "'(?:''|[^'])*'", "''"
if (!$catalog.TrimStart().StartsWith('WITH expected_history(') -or !$catalog.TrimEnd().EndsWith('AS baseline_verified;') -or
    ([regex]::Matches($catalogGrammar, ';')).Count -ne 1 -or $history.Count -ne $versions.Count -or
    $catalogGrammar -match '\b(ALTER|CREATE|DROP|GRANT|REVOKE|SET|INSERT|UPDATE|DELETE|MERGE|COPY|CALL|TRUNCATE|DO)\b') {
    throw 'PROTECTIVE_V25_BASELINE_CATALOG_SCOPE'
}
for ($i = 0; $i -lt $history.Count; $i++) {
    $fields = $history[$i].Groups
    if ([int]$fields[1].Value -ne $i + 1 -or [int]$fields[2].Value -ne $versions[$i] -or
        $fields[3].Value -cne $migrationNames[$i] -or [int]$fields[4].Value -ne $checksums[$i]) {
        throw 'PROTECTIVE_V25_BASELINE_CATALOG_HISTORY'
    }
}

$contents['flyway.conf'] = $utf8.GetBytes((@(
    'flyway.locations=filesystem:migrations'
    'flyway.target=25'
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
$contents['pg_hba.baseline.conf'] = $utf8.GetBytes((@(
    "host postgres $administrator 127.0.0.1/32 scram-sha-256"
    "host $database $administrator 127.0.0.1/32 scram-sha-256"
    'host all all 0.0.0.0/0 reject'
    'host all all ::/0 reject'
) -join "`n") + "`n")

$target = [ordered]@{
    format = 'ProtectiveV25BaselineTarget/v1'; host = '127.0.0.1'; port = $port
    dataDirectory = $dataDirectory.Replace('\', '/'); postgresBinDirectory = $postgresBin.Replace('\', '/')
    serverMajor = 18; dataChecksumsRequired = $true; defaultTransactionReadOnly = $true
    hbaFileRelativeToPacket = 'pg_hba.baseline.conf'
    database = $database; administrator = $administrator; owner = $owner; runtime = $runtime
    runtimeInitiallyNoLogin = $true; runtimeInitialDatabasePrivilege = 'CONNECT'
    runtimeInitialSchemaOrObjectPrivileges = @(); dormantRoleAttributes = $attributes.Split(' ')
    migrationVersions = $versions; flywayLocationRelativeToPacket = 'migrations'
    flywayTarget = '25'; historyTable = 'public.flyway_schema_history'
    flywayOutOfOrder = $false; flywayBaselineOnMigrate = $false; flywayGroup = $true; flywayCleanDisabled = $true
    clusterInitialized = $false; systemIdentifier = $null; effectiveDatabaseRolesVerified = $false
    initAuthorized = $false; startupAuthorized = $false; roleActivationAuthorized = $false
    routineCommissioningAuthorized = $false
}
$contents['target.json'] = $utf8.GetBytes(($target | ConvertTo-Json -Depth 8 -Compress) + "`n")
$hashes = [ordered]@{}
foreach ($member in $contents.Keys) { $hashes[$member] = Get-Digest $contents[$member] }
$manifest = [ordered]@{
    format = 'ProtectiveV25BaselineManifest/v1'
    files = $hashes; sourceInputs = $sources; nativeExecutables = $nativePins
    preparationScriptSHA256 = Get-Digest (Read-Bytes $PSCommandPath)
}
$contents['manifest.json'] = $utf8.GetBytes(($manifest | ConvertTo-Json -Depth 8 -Compress) + "`n")
$manifestDigest = Get-Digest $contents['manifest.json']

if ($Mode -eq 'Prepare') {
    $staging = Join-Path $targetRoot ('protective-v25-baseline-stage-' + [Guid]::NewGuid().ToString('N'))
    if (Test-Path -LiteralPath $staging) { throw 'PROTECTIVE_V25_BASELINE_STAGING_EXISTS' }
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
            if (Test-Path -LiteralPath $migrationStage -PathType Container) { Assert-LocalPath $migrationStage $true }
            foreach ($member in $contents.Keys) {
                $file = Join-Path $staging $member
                if (Test-Path -LiteralPath $file -PathType Leaf) {
                    Assert-LocalPath $file
                    [IO.File]::Delete($file)
                }
            }
            if (Test-Path -LiteralPath $migrationStage) { [IO.Directory]::Delete($migrationStage) }
            [IO.Directory]::Delete($staging)
        }
    }
}
if ($Mode -ne 'Inspect') {
    $migrationPacket = Join-Path $packet 'migrations'
    Assert-LocalPath $packet $true
    Assert-LocalPath $migrationPacket $true
    Assert-Inventory $packet (@($contents.Keys | Where-Object { $_ -cnotlike 'migrations/*' }) + @('migrations'))
    Assert-Inventory $migrationPacket $migrationNames
    if ($Mode -eq 'Verify' -and $ExpectedManifestSha256 -cne $manifestDigest) {
        throw 'PROTECTIVE_V25_BASELINE_MANIFEST_PIN_MISMATCH'
    }
    foreach ($member in $contents.Keys) {
        if ((Get-Digest (Read-Bytes (Join-Path $packet $member))) -cne (Get-Digest $contents[$member])) {
            throw 'PROTECTIVE_V25_BASELINE_PACKET_HASH_MISMATCH'
        }
    }
}

[pscustomobject]@{
    outcome = 'OFFLINE_V25_BASELINE_INPUTS_VERIFIED'; mode = $Mode; manifestSha256 = $manifestDigest
    host = $target.host; port = $port; database = $database; owner = $owner; runtime = $runtime
    migrations = $versions; rolePlanVerified = $true
    clusterInitialized = $false; effectiveDatabaseRolesVerified = $false
    initAuthorized = $false; startupAuthorized = $false; roleActivationAuthorized = $false
} | ConvertTo-Json -Compress
