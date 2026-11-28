# Owner-operated disposable target identity check. Dot-source to define functions;
# this file does not start, stop or connect to PostgreSQL.
function AssertDisposableIdentity($o) {
    $path='C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60h-01\data'
    $exe='C:\Program Files\PostgreSQL\18\bin\postgres.exe'
    $owner='S-1-5-21-3594510421-3482233528-791799643-1001'
    if ($o.Pid -le 0 -or $o.PidFilePid -ne $o.Pid -or $o.Data -ine $path -or
        $o.Executable -ine $exe -or $o.OwnerSid -cne $owner -or
        $o.Port -ne 55437 -or $o.Address -cne '127.0.0.1' -or
        $o.ListenerPid -ne $o.Pid -or $o.ListenerCount -ne 1 -or
        $o.Exited -or [Math]::Abs($o.StartTicks-$o.HandleStartTicks) -gt 20000000 -or
        $o.StartTicks -lt $o.StartAtTicks - 20000000 -or
        [Math]::Abs($o.PidFileUnixSeconds-$o.ProcessUnixSeconds) -gt 2 -or
        -not $o.CommandLine -or $o.CommandLine.Replace('/','\') -notmatch
        ('(?i)(?:^|\s)"?-D"?\s+"?' + [regex]::Escape($path) + '"?(?:\s|$)') -or
        $o.ProtectedPids -contains $o.Pid) { throw 'DISPOSABLE_IDENTITY_REJECTED' }
}
function GetDisposableIdentity([datetime]$startAt) {
    $path='C:\Users\Chandram K\AppData\Local\KitePaperIntegration-14.60h-01\data'
    $pidPath=Join-Path $path 'postmaster.pid'
    $lines=@(Get-Content -LiteralPath $pidPath -ErrorAction Stop)
    if ($lines.Count -lt 4 -or $lines[1].Replace('/','\') -ine $path -or $lines[3] -cne '55437') { throw 'DISPOSABLE_PID_FILE_REJECTED' }
    $pidValue=0; $unix=0L
    if (-not [int]::TryParse($lines[0],[ref]$pidValue) -or -not [long]::TryParse($lines[2],[ref]$unix)) { throw 'DISPOSABLE_PID_FILE_REJECTED' }
    $proc=Get-CimInstance Win32_Process -Filter ('ProcessId='+$pidValue) -ErrorAction Stop
    if ($null -eq $proc) { throw 'DISPOSABLE_PROCESS_UNAVAILABLE' }
    $owner=Invoke-CimMethod -InputObject $proc -MethodName GetOwnerSid -ErrorAction Stop
    if ($owner.ReturnValue -ne 0) { throw 'DISPOSABLE_OWNER_UNAVAILABLE' }
    $all=@(Get-NetTCPConnection -State Listen -ErrorAction Stop)
    $target=@($all | Where-Object LocalPort -eq 55437)
    if ($target.Count -ne 1) { throw 'DISPOSABLE_LISTENER_REJECTED' }
    $handle=[Diagnostics.Process]::GetProcessById($pidValue)
    try {
        $created=$proc.CreationDate.ToUniversalTime()
        $o=[pscustomobject]@{Pid=$pidValue;PidFilePid=[int]$lines[0];Data=$lines[1].Replace('/','\');
            Executable=$proc.ExecutablePath;OwnerSid=$owner.Sid;Port=[int]$target[0].LocalPort;
            Address=$target[0].LocalAddress;ListenerPid=[int]$target[0].OwningProcess;ListenerCount=$target.Count;
            Exited=$handle.HasExited;StartTicks=$created.Ticks;HandleStartTicks=$handle.StartTime.ToUniversalTime().Ticks;
            StartAtTicks=$startAt.ToUniversalTime().Ticks;PidFileUnixSeconds=$unix;
            ProcessUnixSeconds=([DateTimeOffset]$created).ToUnixTimeSeconds();CommandLine=$proc.CommandLine;
            ProtectedPids=@($all | Where-Object LocalPort -in @(5432,55432,55434,55436) | Select-Object -ExpandProperty OwningProcess)}
        AssertDisposableIdentity $o
        return [pscustomobject]@{Pid=$pidValue;StartTicks=$o.HandleStartTicks}
    } finally { $handle.Dispose() }
}
