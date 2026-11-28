# Immutable Stage A evidence + a new, explicitly blocked Stage B inventory.
# No transport, process launch, credential collection, mutation or fingerprint refresh.
$script:OriginalDigest='5B6DDBA8413E54E58A503853CDE694EA91806BF6D0D77CF850EECF648BD40517'
$script:LegacyModuleDigest='15073760CF79407F76FF4AE916787FBF355B36FAB1D622A3D040736DF3DB1525'
$script:StageBRelative='scripts/provisioning/native-stage-b-v1.json'
$script:NewFiles=@(
    'scripts/provisioning/Invoke-NativeStageB.ps1',
    'scripts/provisioning/NativeStageB.psm1',
    'scripts/provisioning/Test-NativeStageB.ps1',
    'scripts/provisioning/stage-b/NativeStageB.java',
    'scripts/provisioning/stage-b/NativeStageBTest.java',
    'scripts/provisioning/stages/B-create-proposed.sql',
    'docs/runbooks/native-stage-b-provisioning.md'
)
function Deny-StageB { throw 'Native Stage B preparation rejected.' }
function Assert-StageBShape($Contract,$Legacy) {
    & $Legacy {param($c) Assert-CurrentFields $c @('schemaVersion','revision','baseline','originalContractSha256','executionSupported','isolationStatus','credentialProvisioning','stageAEvidence','artifacts')} $Contract
    $fixed=@{schemaVersion='NativeProvisioning.StageB.v1';revision='phase-14.50-r3';baseline='3090124c15b5bf6deb2cf745807e1b892c1ba889';originalContractSha256=$script:OriginalDigest;isolationStatus='BLOCKED_PUBLIC_CONNECT_TEMP';credentialProvisioning='DEFERRED_UNTIL_ISOLATION_APPROVAL'}
    foreach($key in $fixed.Keys) { if($Contract.$key -isnot [string] -or $Contract.$key -cne $fixed[$key]) { Deny-StageB } }
    if($Contract.executionSupported -isnot [bool] -or $Contract.executionSupported) { Deny-StageB }
    & $Legacy {param($a,$b) Assert-CurrentList $a $b} @($Contract.artifacts.path) $script:NewFiles
    foreach($artifact in $Contract.artifacts) {
        & $Legacy {param($a) Assert-CurrentFields $a @('path','bytes','sha256')} $artifact
        if($artifact.path -isnot [string] -or $artifact.sha256 -isnot [string] -or $artifact.sha256 -cnotmatch '^[A-F0-9]{64}$' -or
            $artifact.bytes -isnot [ValueType] -or $artifact.bytes -is [bool] -or [decimal]$artifact.bytes -le 0 -or [decimal]$artifact.bytes -ne [long]$artifact.bytes) { Deny-StageB }
    }
    $e=$Contract.stageAEvidence
    & $Legacy {param($e) Assert-CurrentFields $e @('root','attempt','files')} $e
    if($e.root -isnot [string] -or $e.root -cne 'C:/Users/Chandram K/AppData/Local/Temp/kite-stage-a-v2-phase1449f-af657df7f9404ab8bb1c48497489f9e2' -or
        $e.attempt -isnot [string] -or $e.attempt -cne 'stage-a-v2-88be87cb12f8400aa8abd1602121c3c0' -or @($e.files).Count -ne 19) { Deny-StageB }
    $seen=@{}
    foreach($file in $e.files) {
        & $Legacy {param($f) Assert-CurrentFields $f @('path','bytes','sha256')} $file
        if($file.path -isnot [string] -or $seen.ContainsKey($file.path) -or
            ($file.path -cne 'stage-a-attempt.marker' -and -not $file.path.StartsWith($e.attempt+'/',[StringComparison]::Ordinal)) -or
            $file.sha256 -isnot [string] -or $file.sha256 -cnotmatch '^[A-F0-9]{64}$' -or
            $file.bytes -isnot [ValueType] -or $file.bytes -is [bool] -or [decimal]$file.bytes -le 0 -or [decimal]$file.bytes -ne [long]$file.bytes) { Deny-StageB }
        $seen[$file.path]=$true
    }
}
function Assert-StageBArtifacts($Artifacts,[string]$Root,$Legacy) {
    $Root=[IO.Path]::GetFullPath($Root)
    foreach($a in $Artifacts) {
        $f=& $Legacy {param($r,$p) Resolve-CurrentArtifact $r $p} $Root $a.path
        if($f.Length -ne [long]$a.bytes -or (Get-FileHash -LiteralPath $f.FullName -Algorithm SHA256).Hash -cne $a.sha256) { Deny-StageB }
    }
}
function Assert-StageBEvidenceAcl([string]$Root) {
    $allowed=@([Security.Principal.WindowsIdentity]::GetCurrent().User.Value,'S-1-5-18','S-1-5-32-544')
    $acl=Get-Acl -LiteralPath $Root
    if(-not $acl.AreAccessRulesProtected -or $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -notin $allowed) { Deny-StageB }
    foreach($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
        if($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $allowed) { Deny-StageB }
    }
}
function Read-StageBStageAResult([string[]]$Lines,$Migrations) {
    if($Lines.Count -ne 58 -or @($Migrations).Count -ne 14 -or @($Lines | Select-Object -Unique).Count -ne $Lines.Count) { Deny-StageB }
    $required=@(
        'STAGE_A_BEGIN readonly=true retry=false driver=42.7.11',
        'RESOURCE_OBSERVATION approvedDatabaseCollisions=0 approvedRoleCollisions=0 unexpectedSessions=0 preparedTransactions=0 proposedRoleMemberships=0',
        'ABSENCE_PASS databases=phase1447o_app_dev,phase1447o_registry_dev roles=phase1447o_migrator,phase1447o_app_runtime,phase1447o_registry_runtime',
        'EFFECTIVE_PROPOSED_ROLE_PRIVILEGES=NOT_APPLICABLE_ROLES_ABSENT; PUBLIC_CONNECT_EXPOSURE_RECORDED; no roles were impersonated or created',
        'ADMIN_INSPECTION_PASS SCRAM_verifier=true completeCatalogVisibility=true; verifierNotRecorded=true',
        'HBA_SOURCE_FRESHNESS_PASS modifiedNotAfterConfigurationLoad=true; parsedRulesAreNotAnAtomicServerAuthenticationSnapshot',
        'PHASE_14_48C_STAGE_A_VALIDATED; creation=false migrations=false grants=false cleanup=false operationalReadiness=NO_GO',
        'CREDENTIAL_REFERENCES_CLEARED; JDBC_STRING_ZEROIZATION_NOT_GUARANTEED; exit=0'
    )
    foreach($database in @('postgres','evidence_fixture_flyway13','evidence_fixture_flyway14')) {
        $required+=('IDENTITY_PASS database='+$database+' user=evidence_fixture_admin address=127.0.0.1 port=55432 version=18.6 timezone=UTC cluster=7702826009631100992 dataDirectory=D:/Yogendra/pg18-test-cluster/data transactionReadOnly=true')
        $required+=('HBA_PARSED_RULE_PASS database='+$database+' firstMatchingRule=2 method=scram-sha-256 ssl=false gssEncryption=false requireAuth=scram-sha-256')
        $required+=('CONNECTION_CLOSED database='+$database)
    }
    for($rule=1;$rule -le 6;$rule++) {
        $type=if($rule -in @(1,4)){'local'}else{'host'}
        $required+=('HBA_RULE number='+$rule+' type='+$type+' method=scram-sha-256 invalid=false; optionsNotRecorded=true')
    }
    foreach($endpoint in @(13,14)) {
        foreach($migration in @($Migrations | Where-Object {[int]$_.version -le $endpoint})) {
            $required+=('HISTORY_PASS database=evidence_fixture_flyway'+$endpoint+' schema=public rank='+$migration.version+' version='+$migration.version+' script='+[IO.Path]::GetFileName($migration.path)+' checksum='+$migration.flywayChecksum+' success=true')
        }
        $required+=('EVIDENCE_DATABASE_PASS database=evidence_fixture_flyway'+$endpoint+' migrations='+$endpoint+' writes=0')
    }
    foreach($line in $required) { if($line -cnotin $Lines) { Deny-StageB } }
    $catalog=@{}
    foreach($line in @($Lines | Where-Object {$_ -clike 'DATABASE *'})) {
        if($line -cnotmatch '^DATABASE name=([a-z0-9_]+) oid=([0-9]+) owner=evidence_fixture_admin allowConnections=(true|false) publicConnect=(true|false) publicTemp=(true|false)$') { Deny-StageB }
        $name=$Matches[1]
        if($catalog.ContainsKey($name)) { Deny-StageB }
        $catalog[$name]=[pscustomobject]@{name=$name;oid=[long]$Matches[2];allowConnections=($Matches[3] -ceq 'true');publicConnect=($Matches[4] -ceq 'true');publicTemp=($Matches[5] -ceq 'true')}
    }
    $oids=@{evidence_fixture_pg18a=16388;evidence_fixture_flyway13=16389;evidence_fixture_flyway14=16902;postgres=5;template0=4;template1=1}
    if($catalog.Count -ne $oids.Count -or $required.Count+$catalog.Count -ne $Lines.Count) { Deny-StageB }
    foreach($name in $oids.Keys) { if(-not $catalog.ContainsKey($name) -or $catalog[$name].oid -ne $oids[$name]) { Deny-StageB } }
    if($catalog.template0.allowConnections -or @($catalog.Values | Where-Object {$_.name -cne 'template0' -and -not $_.allowConnections}).Count) { Deny-StageB }
    # Evidence is an observation, never an exception to the production execution block.
    return @($catalog.Values | Where-Object {$_.allowConnections -and ($_.publicConnect -or $_.publicTemp)} | Sort-Object name)
}
function Assert-StageBWorktree($Original,$State,$Legacy) {
    $expected=$Original | ConvertTo-Json -Depth 20 | ConvertFrom-Json
    $expected.worktree.untracked=@($Original.worktree.untracked)+$script:NewFiles+@($script:StageBRelative)
    & $Legacy {param($c,$s) Assert-CurrentGitState $c $s} $expected $State
}
function Get-NativeStageBPreparation {
    param([string]$RepositoryRoot,[string]$ReviewedContractSha256)
    try {
        $ErrorActionPreference='Stop'
        if($ReviewedContractSha256 -cnotmatch '^[A-Fa-f0-9]{64}$') { Deny-StageB }
        $root=[IO.Path]::GetFullPath($RepositoryRoot)
        $legacyPath=Join-Path $root 'scripts/provisioning/NativeProvisioningV2.psm1'
        if((Get-FileHash -LiteralPath $legacyPath -Algorithm SHA256).Hash -cne $script:LegacyModuleDigest) { Deny-StageB }
        Import-Module $legacyPath -Force
        $legacy=Get-Module NativeProvisioningV2
        $oldFile=& $legacy {param($r) Resolve-CurrentArtifact $r 'scripts/provisioning/native-current-v2.json'} $root
        if((Get-FileHash -LiteralPath $oldFile.FullName -Algorithm SHA256).Hash -cne $script:OriginalDigest) { Deny-StageB }
        $original=Get-Content -LiteralPath $oldFile.FullName -Raw | ConvertFrom-Json
        & $legacy {param($c,$r) Assert-CurrentShape $c; Assert-CurrentFiles $c $r} $original $root
        $file=& $legacy {param($r,$p) Resolve-CurrentArtifact $r $p} $root $script:StageBRelative
        if($file.Length -gt 1048576 -or (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -ine $ReviewedContractSha256) { Deny-StageB }
        $json=Get-Content -LiteralPath $file.FullName -Raw
        & $legacy {param($j) Assert-CurrentJson $j} $json
        $contract=$json | ConvertFrom-Json
        Assert-StageBShape $contract $legacy
        Assert-StageBArtifacts $contract.artifacts $root $legacy
        $state=& $legacy {param($r) Get-CurrentGitState $r} $root
        Assert-StageBWorktree $original $state $legacy
        $e=$contract.stageAEvidence
        Assert-StageBEvidenceAcl $e.root
        Assert-StageBEvidenceAcl (Join-Path $e.root $e.attempt)
        Assert-StageBArtifacts $e.files $e.root $legacy
        $actual=@(Get-ChildItem -LiteralPath $e.root -Recurse -File -Force | ForEach-Object {$_.FullName.Substring($e.root.Length+1).Replace('\','/')})
        & $legacy {param($a,$b) Assert-CurrentList $a $b} $actual @($e.files.path)
        $attempt=Join-Path $e.root $e.attempt
        foreach($name in @('compile-status.txt','process-status.txt')) { if(([IO.File]::ReadAllText((Join-Path $attempt $name))).Trim() -cne 'exit=0') { Deny-StageB } }
        if(([IO.File]::ReadAllText((Join-Path $attempt 'approved-contract-sha256.txt'))).Trim() -cne $script:OriginalDigest -or
            (Get-FileHash -LiteralPath (Join-Path $attempt 'current-contract.json') -Algorithm SHA256).Hash -cne $script:OriginalDigest) { Deny-StageB }
        $migrations=@(Import-Csv -LiteralPath (Join-Path $root 'scripts/provisioning/migration-inputs.csv'))
        $exposure=Read-StageBStageAResult @(Get-Content -LiteralPath (Join-Path $attempt 'stage-a-result.txt')) $migrations
        return [pscustomobject]@{classification='PHASE_14_50_STAGE_B_BLOCKED';revision=$contract.revision;originalPins=87;newPins=$script:NewFiles.Count;stageA='VALIDATED_RETAINED_EVIDENCE';publicExposure=@($exposure.name);executionSupported=$false;credentialsCollected=$false;mutations=0;operationalReadiness='NO_GO'}
    } catch { Deny-StageB }
}
Export-ModuleMember -Function Get-NativeStageBPreparation
