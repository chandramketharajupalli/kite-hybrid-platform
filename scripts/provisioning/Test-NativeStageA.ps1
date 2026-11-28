# Offline only. Synthetic metadata, Java pure-function tests and redirected-console rejection.
[CmdletBinding()]
param([switch]$Child)
$ErrorActionPreference='Stop'
if (-not $Child) {
    & (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $PSCommandPath -Child
    exit $LASTEXITCODE
}
foreach ($name in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH')) { [Environment]::SetEnvironmentVariable($name,$null,'Process') }
. (Join-Path $PSScriptRoot 'Invoke-NativeStageA.ps1')
$parent=[IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$fixture=Join-Path $parent ('stage-a-tests-'+[Guid]::NewGuid().ToString('N'))
$sentinel='SYNTHETIC-SECRET-'+[Guid]::NewGuid().ToString('N')
$count=0
function Assert-Test([bool]$Value) { if (-not $Value) { throw 'Synthetic Stage A assertion failed.' } }
function Copy-Settings { $script:settings | ConvertTo-Json | ConvertFrom-Json }
function Check([string]$Name,[scriptblock]$Action,[bool]$Accept=$false) {
    $ok=$false; $message=''; $result=$null
    try { $result=& $Action; $ok=$true } catch { $message=$_.Exception.Message }
    if ($ok -ne $Accept) { throw ('Synthetic check failed: '+$Name) }
    $rendered=($result|Out-String)+$message
    Assert-Test (-not $rendered.Contains($sentinel))
    if (-not $Accept) { Assert-Test ($message -in @('Native Stage A preflight rejected.','Native provisioning preparation rejected.')) }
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
        EvidenceRoot=$fixture
    }
    Check 'approved metadata, preserved inputs, migration hashes and JDBC binary' { Test-StageAConfiguration $script:settings } $true
    foreach ($pair in @(@('ServerHost','remote.invalid'),@('Port',5432),@('ClusterIdentifier','wrong'),@('DataDirectory','D:/wrong'),@('Administrator',''),@('Administrator','postgres'),@('Stage','B'),@('Stage','C'),@('Stage','D'),@('Stage','E'))) {
        Check 'unapproved identity or stage rejected' { $s=Copy-Settings; $s.($pair[0])=$pair[1]; Test-StageAConfiguration $s }
    }
    foreach ($db in @('kite_hybrid_dev','evidence_fixture_pg18a','evidence_fixture_flyway13','evidence_fixture_flyway14','phase1447o_app_dev','phase1447o_registry_dev')) {
        Check 'protected or unapproved administrative target rejected' {$s=Copy-Settings;$s.AdministrativeDatabase=$db;Test-StageAConfiguration $s}
    }
    foreach ($reference in @('C:\missing.secret','not-an-absolute-reference',$sentinel)) {
        Check 'credential reference rejected; masked console only' {$s=Copy-Settings;$s.CredentialReference=$reference;Test-StageAConfiguration $s}
    }
    foreach ($sqlText in @('DROP DATABASE phase1447o_app_dev','CREATE ROLE unsafe','GRANT ALL ON DATABASE postgres TO public','SELECT 1',$sentinel)) {
        Check 'free-form SQL rejected and redacted' {$s=Copy-Settings;$s.Sql=$sqlText;Test-StageAConfiguration $s}
    }
    Check 'missing driver rejected' {$s=Copy-Settings;$s.JdbcJar=Join-Path $fixture 'missing.jar';Test-StageAConfiguration $s}
    $badJar=Join-Path $fixture 'invalid.jar'; [IO.File]::WriteAllText($badJar,'SYNTHETIC')
    Check 'wrong driver fingerprint rejected' {$s=Copy-Settings;$s.JdbcJar=$badJar;Test-StageAConfiguration $s}
    Check 'UNC evidence destination rejected' {$s=Copy-Settings;$s.EvidenceRoot='\\invalid\share';Test-StageAConfiguration $s}
    $unsafe=Join-Path $fixture 'unsafe';$null=New-Item -ItemType Directory $unsafe
    Check 'inherited evidence ACL rejected' {$s=Copy-Settings;$s.EvidenceRoot=$unsafe;Test-StageAConfiguration $s}
    Check 'redirected input rejected' {Test-StageAConsole $true $false}
    Check 'redirected output rejected' {Test-StageAConsole $false $true}
    Check 'persistent console predicate accepted' {Test-StageAConsole $false $false} $true
    $plan=Get-NativeProvisioningPlan
    Check 'changed migration fingerprint rejected' {$p=$plan|ConvertTo-Json -Depth 20|ConvertFrom-Json;$p.migrations[0].sha256='0'*64;Test-NativeProvisioningPlan $p}
    $env:JAVA_TOOL_OPTIONS=$sentinel
    try { Check 'inherited JVM option rejected without disclosure' {Test-StageAConfiguration $script:settings} } finally {Remove-Item Env:JAVA_TOOL_OPTIONS}
    $argsList=@(Get-StageAJavaArguments 'C:\space path\classes' 'C:\space path\driver.jar' $fixture)
    Assert-Test ($argsList[0] -ceq '-Duser.timezone=UTC' -and $argsList[1] -ceq '-cp' -and $argsList[4] -ceq '--live')
    $count++;Write-Output 'PASS UTC option ordering and literal argument boundary'
    foreach($code in @(0,10,11,12,13,14,15,16,20,21,37)) { Assert-Test ((Get-StageAExitCode $code) -eq $code) }
    $count++;Write-Output 'PASS exact child exit-code propagation'
    $out=& (Join-Path $PSHOME 'powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'Invoke-NativeStageA.ps1') -Execute 2>&1 | Out-String
    Assert-Test ($LASTEXITCODE -eq 20 -and $out.Trim() -ceq 'NATIVE_STAGE_A_REJECTED; noRetry=true; operationalReadiness=NO_GO')
    Assert-Test (-not (Test-Path (Join-Path $fixture 'stage-a-attempt.marker')))
    $count++;Write-Output 'PASS redirected command exits before marker, compiler, prompt or JDBC'
    # Compile/test the transport-independent Java helpers. Never invoke --live or load JDBC.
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
    $count++;Write-Output 'PASS Java offline helpers and query inventory; JDBC absent from test classpath'
    Write-Output "PowerShell Stage A tests: $count passed; Java suite above; no database connections or mutations."
} finally {
    $resolved=[IO.Path]::GetFullPath($fixture)
    if (-not $resolved.StartsWith($parent.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($resolved) -notmatch '^stage-a-tests-[a-f0-9]{32}$') {throw 'Synthetic cleanup boundary rejected.'}
    if(Test-Path -LiteralPath $resolved){Remove-Item -LiteralPath $resolved -Recurse -Force}
}
