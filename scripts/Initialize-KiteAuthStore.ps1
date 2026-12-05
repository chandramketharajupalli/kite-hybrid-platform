# One initialization of a fresh, owner-private native PostgreSQL directory.
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT -or
    $PSVersionTable.PSEdition -ne 'Core' -or [Console]::IsInputRedirected) {
    throw 'Run this in a visible local Windows PowerShell 7 console.'
}
. (Join-Path $PSScriptRoot 'Initialize-LocalApplication.ps1')

$authRoot = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'KiteAuthDiagnostic-55439'
$data = Join-Path $authRoot 'data'
$log = Join-Path $authRoot 'postgres.log'
$bin = 'C:\Program Files\PostgreSQL\18\bin'
if (Test-Path -LiteralPath $authRoot) {
    throw 'The auth store directory already exists. Stop and inspect the existing setup.'
}
if (@([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
        Where-Object Port -eq 55439).Count) {
    throw 'Port 55439 already has a listener. Stop and verify its ownership.'
}
if (@(Get-ChildItem Env: -Name | Where-Object { $_ -match '^PG[A-Z_]+$' }).Count) {
    throw 'Use a local console without inherited PostgreSQL client overrides.'
}
foreach ($tool in @('initdb.exe', 'pg_ctl.exe', 'postgres.exe', 'pg_controldata.exe', 'psql.exe')) {
    if ((Get-Item -LiteralPath (Join-Path $bin $tool)).VersionInfo.FileVersion -cne '18.6') {
        throw 'Expected the installed PostgreSQL 18.6 binaries.'
    }
}

New-LocalApplicationPrivateDirectory $authRoot
Write-Host 'Set and confirm a new isolated administrator password at the hidden initdb prompts.'
& (Join-Path $bin 'initdb.exe') -D $data -U kite_auth_diagnostic_admin -E UTF8 --locale=C --auth=scram-sha-256 -W
if ($LASTEXITCODE -ne 0) { throw 'Isolated initdb failed. Leave the directory for inspection.' }

Assert-LocalApplicationPrivatePath $data
$control = & (Join-Path $bin 'pg_controldata.exe') -D $data
if ($LASTEXITCODE -ne 0 -or -not ($control -match '^Database cluster state:\s+shut down\s*$')) {
    throw 'Cannot verify the newly initialized auth cluster.'
}
$identifiers = @($control | ForEach-Object {
    if ($_ -match '^Database system identifier:\s+([0-9]{19,20})\s*$') { $Matches[1] }
})
if ($identifiers.Count -ne 1 -or $identifiers[0] -in @('7703302551191064340','7713151317417665228','7715065384338227840')) {
    throw 'New auth cluster system identifier was not verified.'
}
$identifier = $identifiers[0]

$hba = @(
    'host postgres kite_auth_diagnostic_admin 127.0.0.1/32 scram-sha-256',
    'host kite_auth_diagnostic kite_auth_diagnostic_admin 127.0.0.1/32 scram-sha-256',
    'host kite_auth_diagnostic kite_auth_diagnostic_app 127.0.0.1/32 scram-sha-256'
)
[IO.File]::WriteAllLines((Join-Path $data 'pg_hba.conf'), $hba, [Text.UTF8Encoding]::new($false))
& (Join-Path $bin 'pg_ctl.exe') start -D $data -p (Join-Path $bin 'postgres.exe') -l $log -o '-h 127.0.0.1 -p 55439' -w -t 60
if ($LASTEXITCODE -ne 0) { throw 'Isolated startup failed. Do not rerun or assume the process exited.' }

$psql = Join-Path $bin 'psql.exe'
$common = @('-X', '-W', '--host=127.0.0.1', '--port=55439', "--set=system_identifier=$identifier")
Write-Host 'Enter the isolated administrator password. At the two new app-role prompts, choose and confirm a separate password.'
& $psql @common --username=kite_auth_diagnostic_admin --dbname=postgres --file (Join-Path $PSScriptRoot 'local-development/Provision-KiteAuthStore.sql')
if ($LASTEXITCODE -ne 0) { throw 'Auth store setup failed. Keep the existing directory and report the failed stage.' }
Write-Host 'Enter the new app-role password to verify the restricted store.'
& $psql @common --username=kite_auth_diagnostic_app --dbname=kite_auth_diagnostic --file (Join-Path $PSScriptRoot 'local-development/Verify-KiteAuthStore.sql')
if ($LASTEXITCODE -ne 0) { throw 'Auth store verification failed. Do not start a broker login.' }

$identifierPath = Join-Path $authRoot 'system-identifier.txt'
[IO.File]::WriteAllText($identifierPath, $identifier, [Text.Encoding]::ASCII)
Write-Output ('KITE_AUTH_STORE_READY Port=55439 SystemIdentifier=' + $identifier)
