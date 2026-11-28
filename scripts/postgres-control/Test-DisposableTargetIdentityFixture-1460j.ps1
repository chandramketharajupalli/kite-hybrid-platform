# Inert identity fixture: no PostgreSQL process or filesystem is inspected.
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'Test-DisposableTargetIdentity-1460j.ps1')
$path='C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60h-01\data'
$valid=[ordered]@{Pid=111;PidFilePid=111;Data=$path;Executable='C:\Program Files\PostgreSQL\18\bin\postgres.exe';
    OwnerSid='S-1-5-21-3594510421-3482233528-791799643-1001';Port=55437;Address='127.0.0.1';
    ListenerPid=111;ListenerCount=1;Exited=$false;StartTicks=100000000;HandleStartTicks=100000000;
    StartAtTicks=100000000;PidFileUnixSeconds=100;ProcessUnixSeconds=100;
    CommandLine=('"C:\Program Files\PostgreSQL\18\bin\postgres.exe" -D "'+$path+'"');ProtectedPids=@(222)}
AssertDisposableIdentity ([pscustomobject]$valid)
foreach ($change in @(
    @{Name='PidFilePid';Value=222},@{Name='Data';Value='C:\other'},@{Name='OwnerSid';Value='S-1-5-18'},
    @{Name='Port';Value=55434},@{Name='Address';Value='0.0.0.0'},@{Name='ListenerCount';Value=2},
    @{Name='ListenerPid';Value=222},@{Name='Exited';Value=$true},@{Name='HandleStartTicks';Value=200000000},
    @{Name='PidFileUnixSeconds';Value=200},@{Name='CommandLine';Value='postgres.exe'},@{Name='ProtectedPids';Value=@(111)}
)) {
    $copy=[ordered]@{};foreach($key in $valid.Keys){$copy[$key]=$valid[$key]};$copy[$change.Name]=$change.Value
    $rejected=$false;try{AssertDisposableIdentity ([pscustomobject]$copy)}catch{$rejected=$true}
    if(-not $rejected){throw ('IDENTITY_FIXTURE_ACCEPTED_'+$change.Name)}
}
'PASS: disposable identity accepts exact fixture and rejects 12 mismatches'
