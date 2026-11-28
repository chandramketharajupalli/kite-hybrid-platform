# Offline verification only. All negative file mutations occur in a fresh temporary fixture.
[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$ApprovedContractSha256)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
Import-Module (Join-Path $PSScriptRoot 'NativeProvisioningV2.psm1') -Force
$module=Get-Module NativeProvisioningV2
$parent=[IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$fixture=Join-Path $parent ('native-contract-tests-'+[Guid]::NewGuid().ToString('N'))
$sentinel='SYNTHETIC-SECRET-NOT-FOR-OUTPUT'
$count=0
function Check([string]$Name,[scriptblock]$Action,[bool]$Accept=$false) {
    $ok=$false; $message=''
    try { $null=& $Action; $ok=$true } catch { $message=$_.Exception.Message }
    if ($ok -ne $Accept) { throw ('Current contract assertion failed: '+$Name) }
    if (-not $Accept -and $message -cne 'Native current-state contract rejected.') { throw 'Current contract error was not redacted.' }
    if ($message.Contains($sentinel) -or $message.Contains($fixture)) { throw 'Current contract error disclosed fixture data.' }
    $script:count++; Write-Output ('PASS '+$Name)
}
function Copy-Contract { return ($script:contract | ConvertTo-Json -Depth 12 | ConvertFrom-Json) }
function Assert-Shape($Value) { & $module {param($c) Assert-CurrentShape $c} $Value }
function Assert-Files($Value,[string]$Path) {
    try { & $module {param($c,$r) Assert-CurrentFiles $c $r} $Value $Path } catch { throw 'Native current-state contract rejected.' }
}
try {
    $script:contract=Get-NativeCurrentContract -RepositoryRoot $root -ApprovedContractSha256 $ApprovedContractSha256
    Check 'approved exact current repository contract' { Get-NativeCurrentContract -RepositoryRoot $root -ApprovedContractSha256 $ApprovedContractSha256 } $true
    Check 'launcher example and Java guards agree with exact contract mapping' {
        $example=Get-Content -LiteralPath (Join-Path $root 'scripts/native-development.example.json') -Raw | ConvertFrom-Json
        $mapping=@{primaryUrl='spring.datasource.url';primaryUser='spring.datasource.username';registryUrl='operator.entra-development.database-url';registryUser='operator.entra-development.database-user'}
        $guard=Get-Content -LiteralPath (Join-Path $root 'apps/trading-core/src/main/java/com/kitehybrid/platform/config/DevelopmentDataSourceGuard.java') -Raw
        foreach ($key in $mapping.Keys) {
            if ($example.properties.($mapping[$key]) -cne $contract.resources.$key -or -not $guard.Contains('"'+$contract.resources.$key+'"')) {throw 'Mapping disagreement.'}
        }
        if ($example.properties.'spring.sql.init.mode' -cne 'never' -or $example.properties.'spring.flyway.enabled' -cne 'false') {throw 'Initialization disagreement.'}
    } $true
    Check 'explicit owner digest required' { Get-NativeCurrentContract -RepositoryRoot $root }
    Check 'wrong approved digest rejected' { Get-NativeCurrentContract -RepositoryRoot $root -ApprovedContractSha256 ('0'*64) }
    Check 'wrong version rejected' { $c=Copy-Contract;$c.schemaVersion='NativeProvisioning.v1';Assert-Shape $c }
    Check 'stale implementation revision rejected' { $c=Copy-Contract;$c.revision='phase-14.48c';Assert-Shape $c }
    foreach($key in @('schemaVersion','revision','implementationPhase','baseline','branch','replacementApproval')) {
        Check 'fixed scalars reject single-element arrays' { $c=Copy-Contract;$c.$key=@($c.$key);Assert-Shape $c }
    }
    Check 'wrong implementation phase rejected' { $c=Copy-Contract;$c.implementationPhase='observed-output';Assert-Shape $c }
    Check 'runtime output observation cannot grant approval' { $c=Copy-Contract;$c.runtimeArtifactsApproved=$true;Assert-Shape $c }
    Check 'replacement approval cannot become automatic' { $c=Copy-Contract;$c.replacementApproval='AUTO_REFRESH';Assert-Shape $c }
    foreach ($key in @('primaryUrl','registryUrl','primaryUser','registryUser','migrationUser')) {
        Check ('unsafe resource '+$key) { $c=Copy-Contract;$c.resources.$key=$sentinel;Assert-Shape $c }
    }
    foreach ($key in @('profiles','mode','emergencyStop','liveTrading','brokerRest','orderExecution','riskExecution','flyway','sqlInitialization','tls','credentialReferences')) {
        Check ('unsafe setting '+$key) { $c=Copy-Contract;$c.safety.$key=$sentinel;Assert-Shape $c }
    }
    foreach ($key in @('host','port','version','clusterIdentifier','dataDirectory','administrator','administrativeDatabase')) {
        Check ('unsafe Stage A target '+$key) { $c=Copy-Contract;$c.stageA.$key=$sentinel;Assert-Shape $c }
    }
    foreach ($sql in @('CREATE DATABASE unsafe','DROP DATABASE unsafe','GRANT ALL','DELETE FROM unsafe','SELECT 1',$sentinel)) {
        Check 'free-form or mutation SQL rejected' { $c=Copy-Contract;$c.stageA.operations=@($sql);Assert-Shape $c }
    }
    Check 'new connection database rejected' { $c=Copy-Contract;$c.stageA.readOnlyDatabases+=@('phase1447o_app_dev');Assert-Shape $c }
    Check 'runtime database names cannot broaden' { $c=Copy-Contract;$c.stageA.absentDatabases=@('phase1447o_synthetic','phase1447o_registry_dev');Assert-Shape $c }
    Check 'runtime identity names cannot broaden' { $c=Copy-Contract;$c.stageA.absentRoles=@('postgres');Assert-Shape $c }
    Check 'unknown contract property rejected' { $c=Copy-Contract;$c | Add-Member NoteProperty override $sentinel;Assert-Shape $c }
    Check 'critical validator pin cannot be removed' { $c=Copy-Contract;$c.artifacts=@($c.artifacts | Where-Object {$_.path -cne 'scripts/provisioning/NativeProvisioningV2.psm1'});Assert-Shape $c }
    Check 'duplicate artifact rejected' { $c=Copy-Contract;$c.artifacts+=@($c.artifacts[0]);Assert-Shape $c }
    Check 'case alias artifact rejected' { $c=Copy-Contract;$a=$c.artifacts[0]|ConvertTo-Json|ConvertFrom-Json;$a.path=$a.path.ToUpperInvariant();$c.artifacts+=@($a);Assert-Shape $c }
    Check 'malformed artifact digest rejected' { $c=Copy-Contract;$c.artifacts[0].sha256=$sentinel;Assert-Shape $c }
    Check 'invalid artifact size rejected' { $c=Copy-Contract;$c.artifacts[0].bytes=-1;Assert-Shape $c }
    Check 'application target output cannot be pinned as approved runtime' { $c=Copy-Contract;$c.artifacts[0].path='apps/trading-core/target/classes/unsafe.class';Assert-Shape $c }
    foreach ($path in @('../outside','C:/outside','/outside','scripts//unsafe','scripts/./unsafe','scripts/../unsafe','scripts\unsafe')) {
        Check 'noncanonical repository path rejected' { & $module {param($r,$p) Resolve-CurrentArtifact $r $p} $root $path }
    }
    $state=& $module {param($r) Get-CurrentGitState $r} $root
    foreach ($flag in @('h','s','S')) {
        Check 'hidden Git index flag rejected without mutating index' {& $module {param($f) Assert-CurrentIndexFlags @($f+' hidden-file')} $flag}
    }
    foreach ($kind in @('head','branch','staged','modified','untracked')) {
        Check ('unexpected worktree '+$kind) {
            $bad=$state|ConvertTo-Json -Depth 6|ConvertFrom-Json
            if ($kind -in @('head','branch')) {$bad.$kind='unexpected'} else {$bad.$kind=@($bad.$kind)+@('unexpected-file')}
            & $module {param($c,$s) Assert-CurrentGitState $c $s} $script:contract $bad
        }
    }
    Check 'missing expected modified file rejected' { $s=$state|ConvertTo-Json -Depth 6|ConvertFrom-Json;$s.modified=@();& $module {param($c,$s) Assert-CurrentGitState $c $s} $script:contract $s }
    $null=New-Item -ItemType Directory -Path $fixture
    foreach ($artifact in $contract.artifacts) {
        $destination=Join-Path $fixture $artifact.path
        $null=New-Item -ItemType Directory -Path (Split-Path $destination) -Force
        Copy-Item -LiteralPath (Join-Path $root $artifact.path) -Destination $destination
    }
    Check 'complete fixture file inventory accepted' {Assert-Files $script:contract $fixture} $true
    $selected=$contract.artifacts | Where-Object {$_.path -ceq 'scripts/Start-NativeDevelopment.ps1'}
    $selectedPath=Join-Path $fixture $selected.path
    [IO.File]::AppendAllText($selectedPath,$sentinel)
    Check 'modified pinned file rejected and redacted' {Assert-Files $script:contract $fixture}
    Copy-Item -LiteralPath (Join-Path $root $selected.path) -Destination $selectedPath -Force
    # Rename only the known owned fixture file; never mutate repository inputs.
    Move-Item -LiteralPath $selectedPath -Destination ($selectedPath+'.missing')
    Check 'missing pinned file rejected' {Assert-Files $script:contract $fixture}
    Move-Item -LiteralPath ($selectedPath+'.missing') -Destination $selectedPath
    Check 'stale fingerprint rejected' { $c=Copy-Contract;($c.artifacts|Where-Object {$_.path -ceq $selected.path}).sha256='0'*64;Assert-Files $c $fixture }
    $historical='scripts/provisioning/stage-a-preserved-inputs.csv'
    [IO.File]::AppendAllText((Join-Path $fixture $historical),'modified')
    Check 'historical manifest tampering rejected' {Assert-Files $script:contract $fixture}
    Copy-Item -LiteralPath (Join-Path $root $historical) -Destination (Join-Path $fixture $historical) -Force
    $contractPath=Join-Path $fixture 'scripts/provisioning/native-current-v2.json'
    [IO.File]::WriteAllText($contractPath,'{"broken":"'+$sentinel)
    Check 'corrupt contract rejected even with synthetic matching digest' {Get-NativeCurrentContract -RepositoryRoot $fixture -ApprovedContractSha256 ((Get-FileHash $contractPath -Algorithm SHA256).Hash)}
    $bad=Copy-Contract;$bad.schemaVersion='NativeProvisioning.v1';[IO.File]::WriteAllText($contractPath,($bad|ConvertTo-Json -Depth 12))
    Check 'stale version rejected even with synthetic matching digest' {Get-NativeCurrentContract -RepositoryRoot $fixture -ApprovedContractSha256 ((Get-FileHash $contractPath -Algorithm SHA256).Hash)}
    [IO.File]::WriteAllText($contractPath,'{"schemaVersion":"NativeProvisioning.v1","schemaVersion":"NativeProvisioning.v2"}')
    Check 'duplicate JSON members rejected even with synthetic matching digest' {Get-NativeCurrentContract -RepositoryRoot $fixture -ApprovedContractSha256 ((Get-FileHash $contractPath -Algorithm SHA256).Hash)}
    Write-Output ("Native current contract tests: $count passed; no database, network or application execution.")
} finally {
    $resolved=[IO.Path]::GetFullPath($fixture)
    if (-not $resolved.StartsWith($parent.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($resolved) -notmatch '^native-contract-tests-[a-f0-9]{32}$') {throw 'Fixture cleanup boundary rejected.'}
    if (Test-Path -LiteralPath $resolved) {Remove-Item -LiteralPath $resolved -Recurse -Force}
}
