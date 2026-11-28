# Synthetic preparation tests only. No Java, PostgreSQL client, network or DDL execution.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$repositoryRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$modulePath = Join-Path $PSScriptRoot 'NativeProvisioning.psm1'
Import-Module $modulePath -Force
$temporaryParent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$fixtureRoot = Join-Path $temporaryParent ('native-provisioning-tests-' + [Guid]::NewGuid().ToString('N'))
$custody = Join-Path $fixtureRoot 'custody'
$sentinel = 'SYNTHETIC-SECRET-NOT-FOR-OUTPUT-' + [Guid]::NewGuid().ToString('N')
$checks = 0

function Copy-TestObject($Value) { $Value | ConvertTo-Json -Depth 30 | ConvertFrom-Json }
function Assert-Test([bool]$Condition) { if (-not $Condition) { throw 'Synthetic provisioning assertion failed.' } }
function Check-Result([string]$Name, [scriptblock]$Action, [bool]$Accept = $false) {
    $accepted = $false; $result = $null; $message = ''
    try { $result = & $Action; $accepted = $true } catch { $message = $_.Exception.Message }
    if ($accepted -ne $Accept) { throw "Synthetic provisioning check failed: $Name" }
    $rendered = ($result | ConvertTo-Json -Depth 30) + $message
    Assert-Test (-not $rendered.Contains($sentinel) -and -not $rendered.Contains($custody))
    if (-not $Accept) { Assert-Test ($message -eq 'Native provisioning preparation rejected.') }
    $script:checks++; Write-Output "PASS $Name"
}
function Protect-Fixture([string]$Path, [bool]$Directory = $false) {
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl = if ($Directory) { New-Object Security.AccessControl.DirectorySecurity } else { New-Object Security.AccessControl.FileSecurity }
    $acl.SetOwner($sid); $acl.SetAccessRuleProtection($true, $false)
    $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($sid, 'FullControl', 'Allow')))
    if ($Directory) { [IO.Directory]::SetAccessControl($Path, $acl) }
    else { [IO.File]::SetAccessControl($Path, $acl) }
}
function New-TestSnapshot {
    return [pscustomobject]@{
        identity = [pscustomobject]@{ host='127.0.0.1'; port=55432; version='18.6'; systemIdentifier='7702826009631100992'; dataDirectory='D:/Yogendra/pg18-test-cluster/data'; timezone='UTC'; authentication='scram-sha-256' }
        databases=@(); roles=@(); sessions=@(); ownership=$null; history=@(); grants=@(); userObjects=0
    }
}
function New-OwnedSnapshot($Plan) {
    $s = New-TestSnapshot
    $oid = 60000
    $s.databases = @($Plan.databases | ForEach-Object { $oid++; [pscustomobject]@{name=$_;oid=$oid;owner='phase1447o_migrator'} })
    $s.roles = @($Plan.roles | ForEach-Object {
        $oid++; [pscustomobject]@{name=$_;oid=$oid;superuser=$false;createdb=$false;createrole=$false;replication=$false;bypassrls=$false;memberships=@();login=$true;scram=$true}
    })
    $s.ownership = [pscustomobject]@{
        clusterIdentifier='7702826009631100992'; databases=(Copy-TestObject $s.databases)
        roles=@($s.roles | ForEach-Object { [pscustomobject]@{name=$_.name;oid=$_.oid} })
        authorizationId='synthetic-only-authorization'; creationEvidenceSha256=('a' * 64)
    }
    return $s
}
function Add-TestHistory($Snapshot, $Plan) {
    $Snapshot.history = @(
        foreach ($database in $Plan.databases) {
            foreach ($migration in $Plan.migrations) {
                [pscustomobject]@{database=$database;schema='public';version=$migration.version;checksum=$migration.flywayChecksum;success=$true}
            }
        }
    )
}

try {
    $null = New-Item -ItemType Directory -Path $custody -Force
    Protect-Fixture $custody $true
    $plan = Get-NativeProvisioningPlan -RepositoryRoot $repositoryRoot
    Check-Result 'pinned source fingerprints and preparation plan' { Test-NativeProvisioningPlan -Plan $plan -RepositoryRoot $repositoryRoot } $true
    Assert-Test ($plan.migrations.Count -eq 14 -and $plan.databases.Count -eq 2 -and $plan.roles.Count -eq 3)
    foreach ($stage in @('A','B')) {
        Check-Result "stage $stage approved empty-resource snapshot" { Test-NativeProvisioningSnapshot -Stage $stage -Snapshot (New-TestSnapshot) -Plan $plan } $true
    }
    foreach ($pair in @(@('host','remote.invalid'),@('port',5432),@('version','18.5'),@('systemIdentifier','7702826009631100993'),@('dataDirectory','D:/unapproved/data'),@('timezone','Asia/Kolkata'),@('authentication','trust'))) {
        Check-Result 'wrong cluster identity fails closed' {
            $s=New-TestSnapshot; $s.identity.($pair[0])=$pair[1]
            Test-NativeProvisioningSnapshot -Stage A -Snapshot $s -Plan $plan
        }
    }
    foreach ($name in @('phase1447o_app_dev','phase1447o_registry_dev','kite_hybrid_dev','evidence_fixture_pg18a','evidence_fixture_flyway13','evidence_fixture_flyway14','unapproved_database')) {
        Check-Result 'pre-existing or unapproved database blocks creation' {
            $s=New-TestSnapshot; $s.databases=@([pscustomobject]@{name=$name;oid=60001;owner='phase1447o_migrator'})
            Test-NativeProvisioningSnapshot -Stage B -Snapshot $s -Plan $plan
        }
    }
    foreach ($name in @('phase1447o_migrator','phase1447o_app_runtime','phase1447o_registry_runtime','unapproved_role')) {
        Check-Result 'pre-existing or unapproved role blocks creation' {
            $s=New-TestSnapshot; $s.roles=@([pscustomobject]@{name=$name;oid=60003})
            Test-NativeProvisioningSnapshot -Stage B -Snapshot $s -Plan $plan
        }
    }
    Check-Result 'unexpected session blocks preflight' {
        $s=New-TestSnapshot; $s.sessions=@([pscustomobject]@{pid=123;database='phase1447o_app_dev'})
        Test-NativeProvisioningSnapshot -Stage A -Snapshot $s -Plan $plan
    }
    Check-Result 'approved owned empty databases before migrations' { Test-NativeProvisioningSnapshot -Stage C -Snapshot (New-OwnedSnapshot $plan) -Plan $plan } $true
    foreach ($flag in @('superuser','createdb','createrole','replication','bypassrls')) {
        Check-Result 'elevated runtime or migration role rejected' {
            $s=New-OwnedSnapshot $plan; $s.roles[1].$flag=$true
            Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
        }
    }
    Check-Result 'unexpected membership rejected' {
        $s=New-OwnedSnapshot $plan; $s.roles[2].memberships=@('postgres'); Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
    }
    Check-Result 'non-SCRAM role rejected' {
        $s=New-OwnedSnapshot $plan; $s.roles[2].scram=$false; Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
    }
    Check-Result 'database ownership mismatch' {
        $s=New-OwnedSnapshot $plan; $s.databases[0].owner='postgres'; Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
    }
    Check-Result 'recorded OID mismatch' {
        $s=New-OwnedSnapshot $plan; $s.ownership.databases[0].oid=1; Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
    }
    Check-Result 'duplicate owned database rejected' {
        $s=New-OwnedSnapshot $plan; $s.databases+= $s.databases[0]; Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
    }
    Check-Result 'unexpected objects before migrations rejected' {
        $s=New-OwnedSnapshot $plan; $s.userObjects=1; Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
    }
    Check-Result 'existing history prevents migration retry' {
        $s=New-OwnedSnapshot $plan; Add-TestHistory $s $plan; Test-NativeProvisioningSnapshot -Stage C -Snapshot $s -Plan $plan
    }
    Check-Result 'both public histories accepted before grants' {
        $s=New-OwnedSnapshot $plan; Add-TestHistory $s $plan; Test-NativeProvisioningSnapshot -Stage D -Snapshot $s -Plan $plan
    } $true
    foreach ($mutation in @(
        {param($s) $s.history[0].checksum=0},
        {param($s) $s.history[0].success=$false},
        {param($s) $s.history[0].schema='trading'},
        {param($s) $s.history=$s.history[1..($s.history.Count-1)]},
        {param($s) $s.history+=$s.history[0]}
    )) {
        Check-Result 'migration history mismatch rejected' {
            $s=New-OwnedSnapshot $plan; Add-TestHistory $s $plan; & $mutation $s
            Test-NativeProvisioningSnapshot -Stage D -Snapshot $s -Plan $plan
        }
    }
    Check-Result 'exact least-privilege grants accepted' {
        $s=New-OwnedSnapshot $plan; Add-TestHistory $s $plan; $s.grants=Copy-TestObject $plan.grants
        Test-NativeProvisioningSnapshot -Stage E -Snapshot $s -Plan $plan
    } $true
    Check-Result 'extra schema CREATE privilege rejected' {
        $s=New-OwnedSnapshot $plan; Add-TestHistory $s $plan; $s.grants=@(Copy-TestObject $plan.grants)
        $s.grants += [pscustomobject]@{database='phase1447o_app_dev';role='phase1447o_app_runtime';object='trading';privilege='CREATE'}
        Test-NativeProvisioningSnapshot -Stage E -Snapshot $s -Plan $plan
    }
    Check-Result 'missing grant rejected' {
        $s=New-OwnedSnapshot $plan; Add-TestHistory $s $plan; $s.grants=@(); Test-NativeProvisioningSnapshot -Stage E -Snapshot $s -Plan $plan
    }
    Check-Result 'wrong migration location rejected' {
        $bad=Copy-TestObject $plan; $bad.locations[0]='classpath:unapproved'; Test-NativeProvisioningPlan -Plan $bad -RepositoryRoot $repositoryRoot
    }
    Check-Result 'wrong migration source checksum rejected' {
        $bad=Copy-TestObject $plan; $bad.migrations[0].sha256='0'*64; Test-NativeProvisioningPlan -Plan $bad -RepositoryRoot $repositoryRoot
    }
    Check-Result 'packet cannot bypass plan integrity checks' {
        $bad=Copy-TestObject $plan; $bad.locations[0]='classpath:unapproved'
        New-NativeProvisioningPacket -Stage B -Plan $bad -RepositoryRoot $repositoryRoot
    }
    $references = [pscustomobject]@{}
    foreach ($name in @('administrator','migrator','application','registry')) {
        $path=Join-Path $custody ($name+'.secret'); [IO.File]::WriteAllText($path,$sentinel); Protect-Fixture $path
        $references | Add-Member NoteProperty $name $path
    }
    Check-Result 'restricted distinct credential references accepted without reading contents' { Test-NativeProvisioningCredentials -References $references } $true
    Check-Result 'missing credential rejected without path disclosure' {
        $r=Copy-TestObject $references; $r.application += '.missing'; Test-NativeProvisioningCredentials -References $r
    }
    Check-Result 'reused credential reference rejected' {
        $r=Copy-TestObject $references; $r.registry=$r.application; Test-NativeProvisioningCredentials -References $r
    }
    Check-Result 'canonical credential alias rejected' {
        $r=Copy-TestObject $references
        $r.registry=Join-Path (Split-Path $r.application) ('unused\..\' + (Split-Path $r.application -Leaf))
        Test-NativeProvisioningCredentials -References $r
    }
    Check-Result 'raw credential field rejected and redacted' {
        $r=Copy-TestObject $references; $r | Add-Member NoteProperty password $sentinel
        Test-NativeProvisioningCredentials -References $r
    }
    $empty=Join-Path $custody 'empty.secret'; [IO.File]::WriteAllText($empty,''); Protect-Fixture $empty
    Check-Result 'empty credential file rejected' { $r=Copy-TestObject $references; $r.registry=$empty; Test-NativeProvisioningCredentials -References $r }
    $unsafe=Join-Path $custody 'unsafe.secret'; [IO.File]::WriteAllText($unsafe,$sentinel); Protect-Fixture $unsafe
    $acl=Get-Acl -LiteralPath $unsafe
    $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule(([Security.Principal.SecurityIdentifier]'S-1-1-0'),'Read','Allow')))
    [IO.File]::SetAccessControl($unsafe,$acl)
    Check-Result 'unsafe credential ACL rejected' { $r=Copy-TestObject $references; $r.registry=$unsafe; Test-NativeProvisioningCredentials -References $r }
    foreach ($stage in @('A','B','C','D','E')) {
        Check-Result "stage $stage mutation attempt rejected" { New-NativeProvisioningPacket -Stage $stage -Plan $plan -RepositoryRoot $repositoryRoot -Execute }
        Check-Result "stage $stage preparation only" { New-NativeProvisioningPacket -Stage $stage -Plan $plan -RepositoryRoot $repositoryRoot } $true
    }
    $tokens=$null; $parseErrors=$null
    $ast=[Management.Automation.Language.Parser]::ParseFile($modulePath,[ref]$tokens,[ref]$parseErrors)
    Assert-Test ($parseErrors.Count -eq 0)
    foreach ($command in @($ast.FindAll({param($n) $n -is [Management.Automation.Language.CommandAst]},$true))) {
        Assert-Test ($command.InvocationOperator -eq 'Unknown')
        Assert-Test ($command.GetCommandName() -notmatch '^(Start-Process|Invoke-Expression|Invoke-WebRequest|Invoke-RestMethod|java|mvn|psql|Set-Content|Out-File|Set-Acl|Set-Item|Remove-Item|New-Item)$')
    }
    $moduleText=[IO.File]::ReadAllText($modulePath)
    Assert-Test ($moduleText -notmatch '(?i)\[System\.Net\.|\[Net\.|\[.*Diagnostics\.Process\]|\.execute(Update|Query)?\(|DriverManager|NpgsqlConnection')
    $checks++; Write-Output 'PASS preparation module has no process, network, JDBC or mutation execution path'
    Write-Output "Native provisioning synthetic tests: $checks passed; no real PostgreSQL connections, DDL, migrations or application execution."
} finally {
    $resolved=[IO.Path]::GetFullPath($fixtureRoot)
    if (-not $resolved.StartsWith($temporaryParent.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase) -or
        [IO.Path]::GetFileName($resolved) -notmatch '^native-provisioning-tests-[a-f0-9]{32}$') { throw 'Synthetic cleanup boundary rejected.' }
    if (Test-Path -LiteralPath $resolved) { Remove-Item -LiteralPath $resolved -Recurse -Force }
}
