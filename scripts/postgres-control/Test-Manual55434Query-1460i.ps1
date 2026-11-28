# Inert parser contract test. Uses synthetic CSV only; no PostgreSQL access.
$ErrorActionPreference = 'Stop'
$source = Join-Path $PSScriptRoot 'Invoke-ControlledPostgres.ps1'
if ((Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash -cne 'BE619378DA069D83FF59F4899834FA9DCBAA16315F7AEAE48D6E5712D42E0A65') { throw 'RUNNER_PIN_MISMATCH' }
$tokens=$null; $errors=$null
$ast=[Management.Automation.Language.Parser]::ParseFile($source,[ref]$tokens,[ref]$errors)
$functions=@($ast.FindAll({param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -ceq 'ParseQuery'},$true))
if (@($errors).Count -or $functions.Count -ne 1) { throw 'RUNNER_SHAPE_MISMATCH' }
. ([scriptblock]::Create($functions[0].Extent.Text))
$pgData='C:\Users\Chandram K\AppData\Local\KiteLocalDevelopment\postgres18-55434\data'
$pgEvidence=Join-Path ([IO.Path]::GetTempPath()) ('paper-parser-1460i-' + [Guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($pgEvidence) | Out-Null
$queryPath=Join-Path $pgEvidence 'query-results.csv'
$settings=[ordered]@{server_version_num='180006';data_directory=$pgData;config_file=(Join-Path $pgData 'postgresql.conf');hba_file=(Join-Path $pgData 'pg_hba.conf');ident_file=(Join-Path $pgData 'pg_ident.conf');port='55434';listen_addresses='127.0.0.1';TimeZone='UTC';log_timezone='UTC';password_encryption='scram-sha-256';data_checksums='on';fsync='on';synchronous_commit='on';full_page_writes='on';default_transaction_read_only='on';transaction_read_only='on';statement_timeout='5000';lock_timeout='2000';transaction_timeout='30000'}
$rows=@('BEGIN','system_identifier,pg_control_version,catalog_version_no','7703302551191064340,1800,202506291','current_database,current_user,server_address,server_port,in_recovery','postgres,phase1456_cluster_admin,127.0.0.1,55434,f','name,setting,pending_restart')
foreach($key in $settings.Keys){$rows += "$key,$($settings[$key]),f"}
$rows+=@('data_page_checksum_version','1','hba_parse_errors','0','datname,datallowconn,datistemplate','postgres,t,f','template0,f,t','template1,t,t','rolname,rolsuper,rolcreaterole,rolcreatedb,rolcanlogin,rolreplication','phase1456_cluster_admin,t,t,t,t,t','other_client_backends','0','ROLLBACK')
try {
    [IO.File]::WriteAllLines($queryPath,$rows,[Text.UTF8Encoding]::new($false))
    ParseQuery
    $masked=$rows.Clone();$masked[4]='postgres,phase1456_cluster_admin,127.0.0.1/32,55434,f'
    [IO.File]::WriteAllLines($queryPath,$masked,[Text.UTF8Encoding]::new($false))
    $rejected=$false
    try { ParseQuery } catch { $rejected=$_.Exception.Message -ceq 'QUERY_SESSION_REJECTED' }
    if (-not $rejected) { throw 'MASKED_ADDRESS_NOT_REJECTED' }
    'PASS: host-normalized synthetic row accepted; masked row rejected'
} finally {
    if ([IO.File]::Exists($queryPath)) { [IO.File]::Delete($queryPath) }
    [IO.Directory]::Delete($pgEvidence)
}
