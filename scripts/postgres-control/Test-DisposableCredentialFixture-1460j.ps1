# Inert fixtures only. The temporary random strings are never used for authentication.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Initialize-DisposableCredential-1460j.ps1')
$base = Join-Path ([IO.Path]::GetTempPath()) ('lease-fixture-' + [Guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($base) | Out-Null
$lease = Join-Path $base 'initdb.pw'
$credential = $null
function Open-FixtureFile([string]$path) {
    return [IO.File]::Open($path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
}
function New-FixtureProcess([bool]$finish, [int]$code) {
    $item = [pscustomobject]@{Finish=$finish; ExitCode=$code; HasExited=$finish; Kills=0; Waits=0; Disposed=$false}
    $item | Add-Member ScriptMethod WaitForExit {param([int]$ms)
        if ($this.Waits -eq 0 -and $ms -ne 12) { throw 'FIXTURE_FIRST_WAIT_UNBOUNDED' }
        if ($this.Waits -ne 0 -and $ms -ne 5000) { throw 'FIXTURE_SECOND_WAIT_UNBOUNDED' }
        $this.Waits++
        return $this.HasExited
    }
    $item | Add-Member ScriptMethod Kill { $this.Kills++; $this.HasExited=$true }
    $item | Add-Member ScriptMethod Dispose { $this.Disposed=$true }
    return $item
}
try {
    Invoke-DisposableInitdbLease $lease {param($file) Open-FixtureFile $file} {
        param($file)
        if ((Get-Item -LiteralPath $file).Length -ne 45) { throw 'LEASE_LENGTH_FAILED' }
    } ([ref]$credential)
    if ([IO.File]::Exists($lease) -or $credential.Length -ne 44 -or !$credential.IsReadOnly()) { throw 'SUCCESS_CLEANUP_FAILED' }
    $credential.Dispose()
    $credential = $null
    $observed = $false
    try {
        Invoke-DisposableInitdbLease $lease {param($file) Open-FixtureFile $file} { throw 'INERT_INITDB_FAILURE' } ([ref]$credential)
    } catch { $observed = $_.Exception.Message -ceq 'INERT_INITDB_FAILURE' }
    if (!$observed -or [IO.File]::Exists($lease) -or $null -ne $credential) { throw 'FAILURE_CLEANUP_FAILED' }

    # A rejected CreateNew must leave a pre-existing file alone.
    [IO.File]::WriteAllText($lease,'inert')
    $rejected = $false
    try {
        Invoke-DisposableInitdbLease $lease {param($file) Open-FixtureFile $file} { throw 'UNEXPECTED_INITIALIZATION' } ([ref]$credential)
    } catch { $rejected = $_.Exception.Message -ne 'UNEXPECTED_INITIALIZATION' }
    if (!$rejected -or [IO.File]::ReadAllText($lease) -cne 'inert' -or $null -ne $credential) { throw 'COLLISION_NOT_PRESERVED' }
    [IO.File]::Delete($lease)

    $process = New-FixtureProcess $true 0
    Wait-DisposableInitdbProcess $process 12
    if ($process.Waits -ne 1 -or $process.Kills -ne 0 -or !$process.Disposed) { throw 'SUCCESS_PROCESS_FAILED' }
    $process = New-FixtureProcess $false 0
    $observed = $false
    try { Wait-DisposableInitdbProcess $process 12 } catch { $observed = $_.Exception.Message -ceq 'DISPOSABLE_INITDB_TIMEOUT' }
    if (!$observed -or $process.Waits -ne 2 -or $process.Kills -ne 1 -or !$process.Disposed) { throw 'TIMEOUT_PROCESS_FAILED' }
    $process = New-FixtureProcess $true 1
    $observed = $false
    try { Wait-DisposableInitdbProcess $process 12 } catch { $observed = $_.Exception.Message -ceq 'DISPOSABLE_INITDB_FAILED' }
    if (!$observed -or $process.Kills -ne 0 -or !$process.Disposed) { throw 'NONZERO_PROCESS_FAILED' }
    $observed = $false
    try { Initialize-DisposableCredential 'INVALID' ([ref]$credential) ([datetime]::UtcNow) } catch { $observed = $_.Exception.Message -ceq 'EXACT_APPROVAL_REQUIRED' }
    if (!$observed) { throw 'APPROVAL_GUARD_FAILED' }
    'PASS disposable init credential fixture: cleanup, failure, collision, bounded process success/failure/timeout and invalid approval'
} finally {
    if ($null -ne $credential) { $credential.Dispose() }
    if ([IO.File]::Exists($lease)) { [IO.File]::Delete($lease) }
    [IO.Directory]::Delete($base)
}
