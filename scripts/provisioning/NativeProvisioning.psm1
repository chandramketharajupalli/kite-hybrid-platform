# Preparation-only. No transport, process launch, SQL execution or credential reads.
$script:Root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
function Deny-Provisioning { throw 'Native provisioning preparation rejected.' }
function Assert-ExactFields($Value, [string[]]$Fields) {
    if ($null -eq $Value -or @(Compare-Object @($Value.PSObject.Properties.Name | Sort-Object) @($Fields | Sort-Object)).Count) { Deny-Provisioning }
}
function Same-Json($Left, $Right) { return (($Left | ConvertTo-Json -Depth 20 -Compress) -ceq ($Right | ConvertTo-Json -Depth 20 -Compress)) }

function Get-NativeProvisioningPlan {
    param([string]$RepositoryRoot = $script:Root)
    try {
        $ErrorActionPreference = 'Stop'
        $baseline = @{
            'scripts/Start-NativeDevelopment.ps1'='A346AEBE304249AF18229A79E437BE789E711621BCFF51A586CE92A2570950B4'
            'scripts/Test-NativeDevelopment.ps1'='4617E7F201D85D8322B667A620B5B9F383A487B4DF46457E5D9F2828866F0B7A'
            'scripts/native-development.example.json'='4A7FF05211B1F5A66F76DB80C1DC7A83D513B31AC88D3C6C70F97F88473045EC'
            'docs/runbooks/entra-development-authentication.md'='D463F51C1262585D554BF591390D70AFED6E5F062C6380E8E0AD7BB781557135'
        }
        foreach ($path in $baseline.Keys) {
            if ((Get-FileHash -LiteralPath (Join-Path $RepositoryRoot $path) -Algorithm SHA256).Hash -cne $baseline[$path]) { Deny-Provisioning }
        }
        $migrations = @(Import-Csv -LiteralPath (Join-Path $PSScriptRoot 'migration-inputs.csv'))
        if ($migrations.Count -ne 14) { Deny-Provisioning }
        $resourceRoot = Join-Path $RepositoryRoot 'apps/trading-core/src/main/resources'
        $seen = @()
        foreach ($m in $migrations) {
            Assert-ExactFields $m @('version','path','sha256','flywayChecksum')
            $version = [int]$m.version
            if ($version -notin 1..14 -or $version -in $seen -or $m.path -cnotmatch '^db/(migration|historical|evidence|operator)/V[0-9]+__[a-z0-9_]+\.sql$') { Deny-Provisioning }
            $seen += $version
            if ((Get-FileHash -LiteralPath (Join-Path $resourceRoot $m.path) -Algorithm SHA256).Hash -cne $m.sha256) { Deny-Provisioning }
        }
        $actual = @(Get-ChildItem -LiteralPath (Join-Path $resourceRoot 'db') -Recurse -Filter 'V*__*.sql' | ForEach-Object { $_.FullName.Substring($resourceRoot.Length + 1).Replace('\','/') })
        if (@(Compare-Object ($actual | Sort-Object) ($migrations.path | Sort-Object)).Count) { Deny-Provisioning }
        $app = 'phase1447o_app_dev'; $registry = 'phase1447o_registry_dev'
        $appRole = 'phase1447o_app_runtime'; $registryRole = 'phase1447o_registry_runtime'
        $grants = @(
            [pscustomobject]@{database=$app;role=$appRole;object='DATABASE';privilege='CONNECT'},
            [pscustomobject]@{database=$registry;role=$registryRole;object='DATABASE';privilege='CONNECT'},
            [pscustomobject]@{database=$registry;role=$registryRole;object='SCHEMA trading';privilege='USAGE'}
        )
        foreach ($table in @('operator_session_owners','operator_sessions')) {
            foreach ($right in @('SELECT','INSERT')) { $grants += [pscustomobject]@{database=$registry;role=$registryRole;object=('trading.'+$table);privilege=$right} }
        }
        $grants += [pscustomobject]@{database=$registry;role=$registryRole;object='trading.operator_session_owners';privilege='UPDATE(issuer)'}
        $grants += [pscustomobject]@{database=$registry;role=$registryRole;object='trading.operator_sessions';privilege='UPDATE(revoked,revision,last_activity_at)'}
        $grants += [pscustomobject]@{database=$registry;role=$registryRole;object='trading.operator_session_audit';privilege='INSERT'}
        return [pscustomobject][ordered]@{
            schemaVersion='NativeProvisioning.v1'
            baseline='3090124c15b5bf6deb2cf745807e1b892c1ba889'
            target=[pscustomobject][ordered]@{host='127.0.0.1';port=55432;version='18.6';systemIdentifier='7702826009631100992';dataDirectory='D:/Yogendra/pg18-test-cluster/data';timezone='UTC';authentication='scram-sha-256'}
            databases=@($app,$registry); roles=@('phase1447o_migrator',$appRole,$registryRole)
            locations=@('classpath:db/migration','classpath:db/historical','classpath:db/evidence','classpath:db/operator')
            flyway='11.7.2'; jdbc='42.7.11'; history='public.flyway_schema_history'; cleanDisabled=$true
            repairAllowed=$false; retryAllowed=$false; migrations=$migrations; grants=$grants
        }
    } catch { Deny-Provisioning }
}

function Test-NativeProvisioningPlan {
    param($Plan, [string]$RepositoryRoot = $script:Root)
    try {
        $expected = Get-NativeProvisioningPlan -RepositoryRoot $RepositoryRoot
        if (-not (Same-Json $Plan $expected)) { Deny-Provisioning }
        return $true
    } catch { Deny-Provisioning }
}

function Test-NativeProvisioningCredentials {
    param($References)
    try {
        $ErrorActionPreference='Stop'
        Assert-ExactFields $References @('administrator','migrator','application','registry')
        $paths=@($References.PSObject.Properties.Value)
        if (@($paths | Sort-Object -Unique).Count -ne 4) { Deny-Provisioning }
        $normalized=@{}
        $allowed=@([Security.Principal.WindowsIdentity]::GetCurrent().User.Value,'S-1-5-18','S-1-5-32-544')
        foreach ($path in $paths) {
            if ($path -isnot [string] -or $path -notmatch '^[A-Za-z]:[\\/]' -or $path.Substring(2).Contains(':')) { Deny-Provisioning }
            $full=[IO.Path]::GetFullPath($path)
            if ($normalized.ContainsKey($full)) { Deny-Provisioning }
            $normalized[$full]=$true
            if ($full.StartsWith($script:Root+'\',[StringComparison]::OrdinalIgnoreCase)) { Deny-Provisioning }
            $file=Get-Item -LiteralPath $full -Force
            if ($file.PSIsContainer -or $file.Length -eq 0) { Deny-Provisioning }
            if ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) { Deny-Provisioning }
            for ($part=$file.Directory; $null -ne $part; $part=$part.Parent) {
                if ($part.Attributes -band [IO.FileAttributes]::ReparsePoint) { Deny-Provisioning }
            }
            foreach ($entry in @($file.FullName,$file.DirectoryName)) {
                $acl=Get-Acl -LiteralPath $entry
                if (-not $acl.AreAccessRulesProtected -or $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $allowed) { Deny-Provisioning }
                foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
                    if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $allowed) { Deny-Provisioning }
                }
            }
        }
        # Contents are intentionally unopened: distinct values/SCRAM must be verified by the later secure executor.
        return $true
    } catch { Deny-Provisioning }
}

function Test-NativeProvisioningSnapshot {
    param([ValidateSet('A','B','C','D','E')][string]$Stage, $Snapshot, $Plan)
    try {
        $ErrorActionPreference='Stop'
        $null=Test-NativeProvisioningPlan $Plan
        Assert-ExactFields $Snapshot @('identity','databases','roles','sessions','ownership','history','grants','userObjects')
        Assert-ExactFields $Snapshot.identity @('host','port','version','systemIdentifier','dataDirectory','timezone','authentication')
        foreach ($field in $Plan.target.PSObject.Properties.Name) {
            if ([string]$Snapshot.identity.$field -cne [string]$Plan.target.$field) { Deny-Provisioning }
        }
        foreach ($field in @('databases','roles','sessions','history','grants')) { if ($null -eq $Snapshot.$field) { Deny-Provisioning } }
        if (@($Snapshot.sessions).Count) { Deny-Provisioning }
        if ($Stage -in @('A','B')) {
            if (@($Snapshot.databases).Count -or @($Snapshot.roles).Count -or @($Snapshot.history).Count -or @($Snapshot.grants).Count -or $null -ne $Snapshot.ownership -or $Snapshot.userObjects -ne 0) { Deny-Provisioning }
            return $true
        }
        if (@($Snapshot.databases).Count -ne 2 -or @($Snapshot.roles).Count -ne 3) { Deny-Provisioning }
        if (@(Compare-Object ($Snapshot.databases.name|Sort-Object) ($Plan.databases|Sort-Object)).Count -or
            @(Compare-Object ($Snapshot.roles.name|Sort-Object) ($Plan.roles|Sort-Object)).Count) { Deny-Provisioning }
        foreach ($db in $Snapshot.databases) {
            Assert-ExactFields $db @('name','oid','owner')
            if ([long]$db.oid -le 0 -or $db.owner -cne 'phase1447o_migrator') { Deny-Provisioning }
        }
        if (@($Snapshot.databases.oid | Sort-Object -Unique).Count -ne 2 -or @($Snapshot.roles.oid | Sort-Object -Unique).Count -ne 3) { Deny-Provisioning }
        foreach ($role in $Snapshot.roles) {
            Assert-ExactFields $role @('name','oid','superuser','createdb','createrole','replication','bypassrls','memberships','login','scram')
            if ([long]$role.oid -le 0 -or $null -eq $role.memberships -or @($role.memberships).Count) { Deny-Provisioning }
            foreach ($flag in @('superuser','createdb','createrole','replication','bypassrls')) { if ($role.$flag -isnot [bool] -or $role.$flag) { Deny-Provisioning } }
            foreach ($flag in @('login','scram')) { if ($role.$flag -isnot [bool] -or -not $role.$flag) { Deny-Provisioning } }
        }
        $owned=$Snapshot.ownership
        Assert-ExactFields $owned @('clusterIdentifier','databases','roles','authorizationId','creationEvidenceSha256')
        if ($owned.clusterIdentifier -cne $Plan.target.systemIdentifier -or [string]::IsNullOrWhiteSpace($owned.authorizationId) -or $owned.creationEvidenceSha256 -cnotmatch '^[a-fA-F0-9]{64}$') { Deny-Provisioning }
        if (-not (Same-Json @($Snapshot.databases | Sort-Object name) @($owned.databases | Sort-Object name))) { Deny-Provisioning }
        $roleIds=@($Snapshot.roles|Sort-Object name|Select-Object name,oid)
        if (-not (Same-Json $roleIds @($owned.roles|Sort-Object name|Select-Object name,oid))) { Deny-Provisioning }
        if ($Stage -eq 'C') {
            if (@($Snapshot.history).Count -or $Snapshot.userObjects -ne 0 -or @($Snapshot.grants).Count) { Deny-Provisioning }
            return $true
        }
        if (@($Snapshot.history).Count -ne 28) { Deny-Provisioning }
        foreach ($database in $Plan.databases) {
            $rows=@($Snapshot.history|Where-Object {$_.database -ceq $database})
            if ($rows.Count -ne 14 -or @($rows.version|Sort-Object -Unique).Count -ne 14) { Deny-Provisioning }
            foreach ($m in $Plan.migrations) {
                $row=@($rows|Where-Object {[string]$_.version -ceq [string]$m.version})
                if ($row.Count -ne 1) { Deny-Provisioning }
                Assert-ExactFields $row[0] @('database','schema','version','checksum','success')
                if ($row[0].schema -cne 'public' -or $row[0].success -isnot [bool] -or -not $row[0].success -or [string]$row[0].checksum -cne [string]$m.flywayChecksum) { Deny-Provisioning }
            }
        }
        if ($Stage -eq 'D' -and @($Snapshot.grants).Count) { Deny-Provisioning }
        if ($Stage -eq 'E') {
            # This inventory must include effective column privileges and PUBLIC/inherited rights, not just explicit ACL entries.
            $actual=@($Snapshot.grants|Sort-Object database,role,object,privilege)
            $expected=@($Plan.grants|Sort-Object database,role,object,privilege)
            if (-not (Same-Json $actual $expected)) { Deny-Provisioning }
        }
        return $true
    } catch { Deny-Provisioning }
}

function New-NativeProvisioningPacket {
    param([ValidateSet('A','B','C','D','E')][string]$Stage='A', $Plan, $Snapshot, [switch]$Execute, [string]$RepositoryRoot=$script:Root)
    try {
        if ($Execute) { Deny-Provisioning }
        $null=Test-NativeProvisioningPlan -Plan $Plan -RepositoryRoot $RepositoryRoot
        if ($null -ne $Snapshot) { $null=Test-NativeProvisioningSnapshot -Stage $Stage -Snapshot $Snapshot -Plan $Plan }
        $actions=switch ($Stage) {
            A { @('Read-only identity and SCRAM rule matching; verify exact absent names, zero unexpected sessions and protected-resource baseline. No mutation authority.') }
            B { @('Require separate owner authorization; repeat live A immediately before EACH operation.',
                    'Create only three allowlisted roles initially NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS; no memberships.',
                    'Assign three distinct credentials via protected interactive password entry with password_encryption=scram-sha-256; never persist SQL containing credentials or verifiers. Enable LOGIN only after custody/SCRAM verification.',
                    'Create only the two allowlisted databases, owner phase1447o_migrator, from empty template0; record OIDs and creation provenance.',
                    'Revoke PUBLIC CONNECT/TEMP/CREATE on the new databases and PUBLIC rights on their public schemas; owner remains migrator. Do not touch existing databases.') }
            C { @('Require separate owner authorization and exact B receipts; repeat live identity, ownership/OID, zero-object/history and session guards per database.',
                    'As migrator, run V1-V14 once on application database, validate public history and checksums; only after acceptance run V1-V14 once on registry database.',
                    'Use exactly four locations, Flyway 11.7.2, JDBC 42.7.11, UTC, defaultSchema=public, schemas=public, cleanDisabled=true, baselineOnMigrate=false, outOfOrder=false, target=14; never clean/repair/retry.') }
            D { @('Require separate owner authorization and accepted C histories; repeat live identity/OID/ownership/session guards.',
                    'As migrator, revoke PUBLIC rights on trading schema/tables/sequences/functions and public history; revoke default PUBLIC function EXECUTE for future migrator objects.',
                    'Grant only the exact runtime matrix in this packet; no default blanket grants, no schema CREATE, ownership, role membership or DDL. Each grant applies only in its named newly owned database.') }
            E { @('Read-only catalog verification: compare effective ACLs including PUBLIC and column grants to the packet; verify no runtime ownership, CREATE/TEMP, sequences or function grants.',
                    'Recheck role flags/memberships, SCRAM boolean, ownership OIDs and V1-V14 histories; retain sanitized receipts and protected-resource comparison. No cleanup.') }
        }
        return [pscustomobject][ordered]@{
            classification='PREPARATION_ONLY';stage=$Stage;executionSupported=$false;liveVerified=$false
            snapshotValidated=($null -ne $Snapshot);ownerAuthorizationRequired=($Stage -in @('B','C','D'))
            plan=$Plan;actions=$actions
            boundary='Offline snapshots are not live identity or ownership proof. No connection, mutation, retries or cleanup are implemented.'
        }
    } catch { Deny-Provisioning }
}
Export-ModuleMember -Function Get-NativeProvisioningPlan,Test-NativeProvisioningPlan,Test-NativeProvisioningCredentials,Test-NativeProvisioningSnapshot,New-NativeProvisioningPacket
