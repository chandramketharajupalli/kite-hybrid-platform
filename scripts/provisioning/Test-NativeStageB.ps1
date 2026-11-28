# Targeted offline tests. No driver, database, credential prompt or executable transport.
[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$ReviewedContractSha256)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
Import-Module (Join-Path $PSScriptRoot 'NativeStageB.psm1') -Force
$module=Get-Module NativeStageB
$result=Get-NativeStageBPreparation -RepositoryRoot $root -ReviewedContractSha256 $ReviewedContractSha256
$legacy=Get-Module NativeProvisioningV2 -All
$contract=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'native-stage-b-v1.json') -Raw | ConvertFrom-Json
$original=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'native-current-v2.json') -Raw | ConvertFrom-Json
$attempt=Join-Path $contract.stageAEvidence.root $contract.stageAEvidence.attempt
$lines=@(Get-Content -LiteralPath (Join-Path $attempt 'stage-a-result.txt'))
$migrations=@(Import-Csv -LiteralPath (Join-Path $PSScriptRoot 'migration-inputs.csv'))
$count=0
$sentinel='SYNTHETIC-SECRET-DO-NOT-PRINT'
function Check([string]$Name,[scriptblock]$Action,[bool]$Accept=$false) {
    $ok=$false; $message=''
    try { $null=& $Action; $ok=$true } catch { $message=$_.Exception.Message }
    if($ok -ne $Accept) { throw ('Stage B assertion failed: '+$Name) }
    if(-not $Accept -and $message -cnotin @('Native Stage B preparation rejected.','Native current-state contract rejected.')) { throw ('Unredacted failure: '+$Name) }
    if($message.Contains($sentinel) -or $message.Contains($root)) { throw 'Secret/path disclosure.' }
    $script:count++; Write-Output ('PASS '+$Name)
}
function Clone-Contract { return ($script:contract | ConvertTo-Json -Depth 20 | ConvertFrom-Json) }
function Shape($Value) { & $module {param($c,$l) Assert-StageBShape $c $l} $Value $legacy }
function Evidence([string[]]$Value) { & $module {param($a,$m) Read-StageBStageAResult $a $m} $Value $migrations }
Check 'actual retained Stage A and new preparation inventory validate' {Get-NativeStageBPreparation -RepositoryRoot $root -ReviewedContractSha256 $ReviewedContractSha256} $true
if($result.classification -cne 'PHASE_14_50_STAGE_B_BLOCKED' -or $result.executionSupported -or $result.credentialsCollected -or $result.mutations -ne 0) { throw 'Execution gate incorrectly enabled.' }
Check 'all five reachable PUBLIC exposure databases recorded' { & $legacy {param($a) Assert-CurrentList $a @('evidence_fixture_flyway13','evidence_fixture_flyway14','evidence_fixture_pg18a','postgres','template1')} @($result.publicExposure) } $true
Check 'missing reviewed digest' {Get-NativeStageBPreparation -RepositoryRoot $root}
Check 'wrong reviewed digest' {Get-NativeStageBPreparation -RepositoryRoot $root -ReviewedContractSha256 ('0'*64)}
foreach($field in @('schemaVersion','revision','baseline','originalContractSha256','isolationStatus','credentialProvisioning')) {
    Check ('reject changed contract '+$field) {$c=Clone-Contract;$c.$field=$sentinel;Shape $c}
    Check ('reject scalar-array coercion '+$field) {$c=Clone-Contract;$c.$field=@($c.$field);Shape $c}
}
Check 'user boolean cannot enable execution' {$c=Clone-Contract;$c.executionSupported=$true;Shape $c}
Check 'string false cannot bypass execution gate' {$c=Clone-Contract;$c.executionSupported='false';Shape $c}
Check 'unrecognized approval flag rejected' {$c=Clone-Contract;$c|Add-Member NoteProperty ownerApproved $true;Shape $c}
Check 'unexpected artifact rejected' {$c=Clone-Contract;$c.artifacts+=@($c.artifacts[0]);Shape $c}
Check 'missing artifact rejected' {$c=Clone-Contract;$c.artifacts=@($c.artifacts|Select-Object -Skip 1);Shape $c}
Check 'bad artifact hash rejected' {$c=Clone-Contract;$c.artifacts[0].sha256=$sentinel;Shape $c}
Check 'zero artifact size rejected' {$c=Clone-Contract;$c.artifacts[0].bytes=0;Shape $c}
Check 'external success root substitution rejected' {$c=Clone-Contract;$c.stageAEvidence.root=$sentinel;Shape $c}
Check 'failed attempt substitution rejected' {$c=Clone-Contract;$c.stageAEvidence.attempt='stage-a-v2-0c1eeeffe45c469c99dc92ce774fd880';Shape $c}
Check 'evidence file removed rejected' {$c=Clone-Contract;$c.stageAEvidence.files=@($c.stageAEvidence.files|Select-Object -Skip 1);Shape $c}
Check 'evidence path alias rejected' {$c=Clone-Contract;$c.stageAEvidence.files[0].path=$c.stageAEvidence.files[1].path;Shape $c}
Check 'approved retained structured result' {Evidence $lines} $true
foreach($pair in @(
    @('address=127.0.0.1','address=127.0.0.2'),@('port=55432','port=5432'),
    @('version=18.6','version=18.5'),@('timezone=UTC','timezone=Asia/Calcutta'),
    @('cluster=7702826009631100992','cluster=1'),@('user=evidence_fixture_admin','user=postgres'),
    @('transactionReadOnly=true','transactionReadOnly=false'),@('approvedDatabaseCollisions=0','approvedDatabaseCollisions=1'),
    @('approvedRoleCollisions=0','approvedRoleCollisions=1'),@('unexpectedSessions=0','unexpectedSessions=1'),
    @('proposedRoleMemberships=0','proposedRoleMemberships=1'),@('preparedTransactions=0','preparedTransactions=1'),
    @('SCRAM_verifier=true','SCRAM_verifier=false'),@('method=scram-sha-256','method=trust'),
    @('oid=16388','oid=1'),@('owner=evidence_fixture_admin','owner=phase1447o_app_runtime'),
    @('checksum=491932035','checksum=0'),@('exit=0','exit=15'),@('phase1447o_app_dev','unauthorized_database')
)) {
    Check ('retained result drift '+$pair[0]) {Evidence @($lines|ForEach-Object {$_.Replace($pair[0],$pair[1])})}
}
Check 'missing history row' {Evidence @($lines|Where-Object {$_ -cnotlike 'HISTORY_PASS database=evidence_fixture_flyway14*version=14 *'})}
Check 'duplicate success marker' {Evidence (@($lines)+@($lines[0]))}
Check 'unrecognized output or secret cannot be accepted' {Evidence (@($lines)+@($sentinel))}
Check 'missing catalog visibility is not empty inventory' {Evidence @($lines|Where-Object {$_ -cnotlike 'DATABASE *'})}
Check 'duplicate JSON keys rejected before binding' {& $legacy {Assert-CurrentJson '{"executionSupported":false,"executionSupported":true}'}}
$state=& $legacy {param($r) Get-CurrentGitState $r} $root
Check 'exact historical plus authorized new worktree paths accepted' {& $module {param($o,$s,$l) Assert-StageBWorktree $o $s $l} $original $state $legacy} $true
foreach($field in @('head','branch','staged','modified','untracked')) {
    Check ('unexpected Git '+$field) {
        $bad=$state|ConvertTo-Json -Depth 10|ConvertFrom-Json
        if($field -in @('head','branch')){$bad.$field=$sentinel}else{$bad.$field=@($bad.$field)+@($sentinel)}
        & $module {param($o,$s,$l) Assert-StageBWorktree $o $s $l} $original $bad $legacy
    }
}
foreach($flag in @('h','s','S')) {Check 'hidden index state rejected' {& $legacy {param($f) Assert-CurrentIndexFlags @($f+' file')} $flag}}
$fixture=Join-Path (Join-Path $root 'apps/trading-core/target/phase-14.50-validation') ('files-'+[Guid]::NewGuid().ToString('N'))
$null=New-Item -ItemType Directory -Path $fixture
$fixtureFile=Join-Path $fixture 'artifact.txt'
[IO.File]::WriteAllText($fixtureFile,'synthetic offline content')
$pin=[pscustomobject]@{path='artifact.txt';bytes=(Get-Item $fixtureFile).Length;sha256=(Get-FileHash $fixtureFile -Algorithm SHA256).Hash}
Check 'synthetic artifact integrity positive control' {& $module {param($a,$r,$l) Assert-StageBArtifacts @($a) $r $l} $pin $fixture $legacy} $true
[IO.File]::AppendAllText($fixtureFile,$sentinel)
Check 'modified artifact fails with fixed diagnostic' {& $module {param($a,$r,$l) Assert-StageBArtifacts @($a) $r $l} $pin $fixture $legacy}
Check 'missing artifact fails redacted at public boundary' {Get-NativeStageBPreparation -RepositoryRoot $fixture -ReviewedContractSha256 $ReviewedContractSha256}
$adapter=Join-Path $PSScriptRoot 'Invoke-NativeStageB.ps1'
$output=@(& (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $adapter -Execute)
if($LASTEXITCODE -ne 20 -or $output.Count -ne 1 -or $output[0] -cne 'STAGE_B_BLOCKED_PUBLIC_ISOLATION; connected=false; credentialsCollected=false; mutations=0; noRetry=true; operationalReadiness=NO_GO') { throw 'Direct execute did not fail before any work.' }
$count++;Write-Output 'PASS direct owner executor blocks before credentials, Java or connection'
Write-Output ('NATIVE_STAGE_B_OFFLINE_CHECKS_PASSED='+$count+'; databaseConnections=0; mutations=0; executionSupported=false')
