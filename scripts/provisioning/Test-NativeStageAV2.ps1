# Offline only: real contract verification, isolated settings tests, Java helpers without JDBC.
[CmdletBinding()]
param([string]$ApprovedContractSha256,[switch]$Child)
$ErrorActionPreference='Stop'
if (-not $Child) {
    & (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $PSCommandPath -ApprovedContractSha256 $ApprovedContractSha256 -Child
    exit $LASTEXITCODE
}
foreach ($name in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) { [Environment]::SetEnvironmentVariable($name,$null,'Process') }
$approvedTestDigest=$ApprovedContractSha256
. (Join-Path $PSScriptRoot 'Invoke-NativeStageAV2.ps1') -ApprovedContractSha256 $approvedTestDigest
$parent=[IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$fixture=Join-Path $parent ('stage-a-v2-tests-'+[Guid]::NewGuid().ToString('N'))
$sentinel='SYNTHETIC-SECRET-'+[Guid]::NewGuid().ToString('N')
$count=0
function Assert-Test([bool]$Value) { if (-not $Value) { throw 'Synthetic Stage A v2 assertion failed.' } }
function Copy-Settings { $script:settings | ConvertTo-Json | ConvertFrom-Json }
function Check([string]$Name,[scriptblock]$Action,[bool]$Accept=$false) {
    $ok=$false; $message=''; $result=$null
    try { $result=& $Action; $ok=$true } catch { $message=$_.Exception.Message }
    if ($ok -ne $Accept) { throw ('Synthetic Stage A v2 check failed: '+$Name) }
    $rendered=($result|Out-String)+$message
    Assert-Test (-not $rendered.Contains($sentinel) -and -not $rendered.Contains($fixture))
    if (-not $Accept) { Assert-Test ($message -eq 'Native Stage A v2 preflight rejected.') }
    $script:count++; Write-Output ('PASS '+$Name)
}
try {
    $null=New-Item -ItemType Directory -Path $fixture
    $acl=New-Object Security.AccessControl.DirectorySecurity
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl.SetOwner($sid); $acl.SetAccessRuleProtection($true,$false)
    $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($sid,'FullControl','ContainerInherit, ObjectInherit','None','Allow')))
    [IO.Directory]::SetAccessControl($fixture,$acl)
    $script:settings=[pscustomobject]@{
        ServerHost='127.0.0.1';Port=55432;ClusterIdentifier='7702826009631100992';DataDirectory='D:/Yogendra/pg18-test-cluster/data'
        Administrator='evidence_fixture_admin';AdministrativeDatabase='postgres';Stage='A';CredentialReference='';Sql=''
        JavaHome='C:\Program Files\Java\jdk-21.0.12.1'
        JdbcJar=(Join-Path $env:USERPROFILE '.m2/repository/org/postgresql/postgresql/42.7.11/postgresql-42.7.11.jar')
        EvidenceRoot=$fixture;ApprovedContractSha256=$ApprovedContractSha256;ExecutionApprovalId=''
    }
    # This positive check calls the actual contract module and exact current-worktree validation.
    Check 'approved v2 contract, worktree, paths, JDK and JDBC fingerprint' {Test-StageAV2Configuration $script:settings} $true
    Check 'wrong independent contract digest rejected' {$s=Copy-Settings;$s.ApprovedContractSha256='0'*64;Test-StageAV2Configuration $s}
    Check 'missing independent contract digest rejected' {$s=Copy-Settings;$s.ApprovedContractSha256='';Test-StageAV2Configuration $s}
    Check 'raw secret in digest input rejected and redacted' {$s=Copy-Settings;$s.ApprovedContractSha256=$sentinel;Test-StageAV2Configuration $s}

    # Bootstrap rejection must precede Import-Module, even if the replaced module has executable top-level code.
    $bootstrapRoot=Join-Path $fixture 'bootstrap-repository'
    $bootstrapScripts=Join-Path $bootstrapRoot 'scripts/provisioning'
    $null=New-Item -ItemType Directory -Path $bootstrapScripts -Force
    $bootstrapAdapter=Join-Path $bootstrapScripts 'Invoke-NativeStageAV2.ps1'
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Invoke-NativeStageAV2.ps1') -Destination $bootstrapAdapter
    $bootstrapModule=Join-Path $bootstrapScripts 'NativeProvisioningV2.psm1'
    [IO.File]::WriteAllText($bootstrapModule,"throw 'Synthetic module must never import.'")
    $bootstrapContract=[pscustomobject]@{
        schemaVersion='NativeProvisioning.v2';revision='phase-14.49c-r1'
        artifacts=@([pscustomobject]@{path='scripts/provisioning/NativeProvisioningV2.psm1';bytes=(Get-Item -LiteralPath $bootstrapModule).Length;sha256=(Get-FileHash -LiteralPath $bootstrapModule -Algorithm SHA256).Hash})
    }
    $bootstrapContractPath=Join-Path $bootstrapScripts 'native-current-v2.json'
    [IO.File]::WriteAllText($bootstrapContractPath,($bootstrapContract|ConvertTo-Json -Depth 5))
    $bootstrapDigest=(Get-FileHash -LiteralPath $bootstrapContractPath -Algorithm SHA256).Hash
    $importMarker=Join-Path $fixture 'unexpected-module-import.marker'
    $markerLiteral=$importMarker.Replace("'","''")
    [IO.File]::WriteAllText($bootstrapModule,("[IO.File]::WriteAllText('"+$markerLiteral+"','UNEXPECTED_IMPORT')"))
    $bootstrapArgs=@('-NoProfile','-NonInteractive','-ExecutionPolicy','Bypass','-File',$bootstrapAdapter,
        '-ServerHost','127.0.0.1','-Port','55432','-ClusterIdentifier','7702826009631100992','-DataDirectory','D:/Yogendra/pg18-test-cluster/data',
        '-Administrator','evidence_fixture_admin','-JavaHome',$settings.JavaHome,'-JdbcJar',$settings.JdbcJar,'-EvidenceRoot',$fixture,
        '-ApprovedContractSha256',$bootstrapDigest)
    $out=& (Join-Path $PSHOME 'powershell.exe') @bootstrapArgs 2>&1 | Out-String
    Assert-Test ($LASTEXITCODE -eq 20 -and $out.Trim() -ceq 'NATIVE_STAGE_A_V2_REJECTED; noRetry=true; operationalReadiness=NO_GO')
    Assert-Test (-not (Test-Path -LiteralPath $importMarker))
    $count++;Write-Output 'PASS changed module rejected before importing any pinned module code'

    # Isolate settings behavior from repeated inventory reads. Restore the real resolver below.
    $realResolver=(Get-Item Function:Resolve-StageAV2Contract).ScriptBlock
    $script:resolverCalls=0
    function Resolve-StageAV2Contract([string]$ApprovedDigest) {
        $script:resolverCalls++
        return [pscustomobject]@{schemaVersion='NativeProvisioning.v2';revision='phase-14.49c-r1'}
    }
    Check 'isolated approved metadata validates' {Test-StageAV2Configuration $script:settings} $true
    foreach ($pair in @(@('ServerHost','remote.invalid'),@('ServerHost','localhost'),@('Port',5432),@('ClusterIdentifier','wrong'),@('DataDirectory','D:/wrong'),@('Administrator',''),@('Administrator','postgres'),@('Administrator','phase1447o_migrator'),@('Stage','B'),@('Stage','C'),@('Stage','D'),@('Stage','E'))) {
        $before=$script:resolverCalls
        Check 'wrong target, administrator or stage rejects before contract or credentials' {$s=Copy-Settings;$s.($pair[0])=$pair[1];Test-StageAV2Configuration $s}
        Assert-Test ($script:resolverCalls -eq $before)
    }
    foreach ($db in @('kite_hybrid_dev','evidence_fixture_pg18a','evidence_fixture_flyway13','evidence_fixture_flyway14','phase1447o_app_dev','phase1447o_registry_dev')) {
        Check 'unapproved administrative target rejected' {$s=Copy-Settings;$s.AdministrativeDatabase=$db;Test-StageAV2Configuration $s}
    }
    foreach ($reference in @('C:\missing.secret','not-an-absolute-reference',$sentinel)) {
        Check 'credential references rejected; masked console only' {$s=Copy-Settings;$s.CredentialReference=$reference;Test-StageAV2Configuration $s}
    }
    foreach ($sqlText in @('DROP DATABASE phase1447o_app_dev','CREATE ROLE unsafe','ALTER ROLE unsafe SUPERUSER','GRANT ALL ON DATABASE postgres TO public','DELETE FROM trading.operator_sessions','SELECT 1',$sentinel)) {
        $before=$script:resolverCalls
        Check 'free-form SQL including mutation rejected before contract or credentials' {$s=Copy-Settings;$s.Sql=$sqlText;Test-StageAV2Configuration $s}
        Assert-Test ($script:resolverCalls -eq $before)
    }
    Check 'missing driver rejected' {$s=Copy-Settings;$s.JdbcJar=Join-Path $fixture 'missing.jar';Test-StageAV2Configuration $s}
    $badJar=Join-Path $fixture 'invalid.jar'; [IO.File]::WriteAllText($badJar,'SYNTHETIC')
    Check 'wrong driver fingerprint rejected' {$s=Copy-Settings;$s.JdbcJar=$badJar;Test-StageAV2Configuration $s}
    Check 'missing installed JDK rejected' {$s=Copy-Settings;$s.JavaHome=Join-Path $fixture 'absent-jdk';Test-StageAV2Configuration $s}
    Check 'UNC evidence destination rejected' {$s=Copy-Settings;$s.EvidenceRoot='\\invalid\share';Test-StageAV2Configuration $s}
    $unsafe=Join-Path $fixture 'unsafe';$null=New-Item -ItemType Directory $unsafe
    Check 'inherited evidence ACL rejected' {$s=Copy-Settings;$s.EvidenceRoot=$unsafe;Test-StageAV2Configuration $s}
    foreach ($name in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) {
        [Environment]::SetEnvironmentVariable($name,$sentinel,'Process')
        try {Check 'inherited JVM override rejected and redacted' {Test-StageAV2Configuration $script:settings}}
        finally {[Environment]::SetEnvironmentVariable($name,$null,'Process')}
    }
    function Resolve-StageAV2Contract([string]$ApprovedDigest) {return [pscustomobject]@{schemaVersion='NativeProvisioning.v1';revision='phase-14.49c-r1'}}
    Check 'stale contract version rejected independently by adapter' {Test-StageAV2Configuration $script:settings}
    function Resolve-StageAV2Contract([string]$ApprovedDigest) {return [pscustomobject]@{schemaVersion='NativeProvisioning.v2';revision='stale'}}
    Check 'stale implementation revision rejected independently by adapter' {Test-StageAV2Configuration $script:settings}
    function Resolve-StageAV2Contract([string]$ApprovedDigest) {throw $script:sentinel}
    $script:sentinel=$sentinel
    Check 'contract errors are redacted by adapter' {Test-StageAV2Configuration $script:settings}
    Set-Item Function:Resolve-StageAV2Contract $realResolver

    Check 'redirected input rejected' {Test-StageAV2Console $true $false}
    Check 'redirected output rejected' {Test-StageAV2Console $false $true}
    Check 'persistent console predicate accepted' {Test-StageAV2Console $false $false} $true
    foreach ($id in @('', ' ', "unsafe`nreference")) {
        Check 'missing or malformed execution approval reference rejected' {Test-StageAV2ExecutionApproval $id}
    }
    Check 'bounded audit reference accepted without granting authentication' {Test-StageAV2ExecutionApproval 'owner-approval-2026-11-01'} $true
    $argsList=@(Get-StageAV2JavaArguments 'C:\space path\classes' 'C:\space path\driver.jar' $fixture)
    Assert-Test ($argsList.Count -eq 11 -and $argsList[0] -ceq '-Duser.timezone=UTC' -and $argsList[1] -ceq '-cp' -and $argsList[4] -ceq '--live' -and $argsList[5] -ceq '127.0.0.1' -and $argsList[6] -ceq '55432')
    $count++;Write-Output 'PASS fixed harness argument list contains no free SQL or application entry point'
    foreach($code in @(0,10,11,12,13,14,15,16,20,21,37)) {Assert-Test ((Get-StageAV2ExitCode $code) -eq $code)}
    $count++;Write-Output 'PASS exact child exit-code propagation'
    $out=& (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'Invoke-NativeStageAV2.ps1') -Execute -ExecutionApprovalId 'synthetic-only' -ApprovedContractSha256 $ApprovedContractSha256 2>&1 | Out-String
    Assert-Test ($LASTEXITCODE -eq 20 -and $out.Trim() -ceq 'NATIVE_STAGE_A_V2_REJECTED; noRetry=true; operationalReadiness=NO_GO')
    Assert-Test (-not (Test-Path (Join-Path $fixture 'stage-a-attempt.marker')))
    $count++;Write-Output 'PASS redirected execution rejected before marker, compilation, prompt or JDBC'
    # Main entry point without Execute must only validate, even when all approved metadata is present.
    $entryArgs=@('-NoProfile','-NonInteractive','-ExecutionPolicy','Bypass','-File',(Join-Path $PSScriptRoot 'Invoke-NativeStageAV2.ps1'),
        '-ServerHost','127.0.0.1','-Port','55432','-ClusterIdentifier','7702826009631100992','-DataDirectory','D:/Yogendra/pg18-test-cluster/data',
        '-Administrator','evidence_fixture_admin','-JavaHome',$settings.JavaHome,'-JdbcJar',$settings.JdbcJar,'-EvidenceRoot',$fixture,
        '-ApprovedContractSha256',$ApprovedContractSha256)
    $out=& (Join-Path $PSHOME 'powershell.exe') @entryArgs 2>&1 | Out-String
    Assert-Test ($LASTEXITCODE -eq 0 -and $out.Trim() -ceq 'NATIVE_STAGE_A_V2_DRY_RUN_VALIDATED; connected=false; execution=false; operationalReadiness=NO_GO')
    Assert-Test (@(Get-ChildItem -LiteralPath $fixture -Directory | Where-Object Name -like 'stage-a-v2-*').Count -eq 0)
    Assert-Test (-not (Test-Path (Join-Path $fixture 'stage-a-attempt.marker')))
    $count++;Write-Output 'PASS default command entry validates without a Java or database execution path'

    # The pinned transport-independent Java tests run with no JDBC binary on their classpath.
    $java=Join-Path $settings.JavaHome 'bin/java.exe';$javac=Join-Path $settings.JavaHome 'bin/javac.exe'
    $classes=Join-Path $fixture 'classes';$null=New-Item -ItemType Directory $classes
    $compile=@('-proc:none','--release','21','-d',$classes,(Join-Path $PSScriptRoot 'stage-a/NativeStageA.java'),(Join-Path $PSScriptRoot 'stage-a/NativeStageATest.java'))
    & $javac @compile
    Assert-Test ($LASTEXITCODE -eq 0)
    & $java '-Duser.timezone=UTC' '-cp' $classes 'NativeStageATest'
    Assert-Test ($LASTEXITCODE -eq 0)
    $queryArgs=@('-Duser.timezone=UTC','-cp',$classes,'NativeStageA','--queries')
    $queryOutput=& $java @queryArgs
    Assert-Test ($LASTEXITCODE -eq 0 -and $queryOutput.Count -gt 0)
    $count++;Write-Output 'PASS unchanged Java helpers and fixed query inventory; JDBC absent from classpath'
    Write-Output "PowerShell Stage A v2 tests: $count passed; Java suite above; no database connections or application startup."
} finally {
    $resolved=[IO.Path]::GetFullPath($fixture)
    if (-not $resolved.StartsWith($parent.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($resolved) -notmatch '^stage-a-v2-tests-[a-f0-9]{32}$') {throw 'Synthetic cleanup boundary rejected.'}
    if(Test-Path -LiteralPath $resolved){Remove-Item -LiteralPath $resolved -Recurse -Force}
}
