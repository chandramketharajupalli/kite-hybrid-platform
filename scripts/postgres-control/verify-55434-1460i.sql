BEGIN READ ONLY;

SELECT system_identifier::text,
       pg_control_version,
       catalog_version_no
FROM pg_control_system();

SELECT current_database(),
       current_user,
       host(inet_server_addr()) AS server_address,
       inet_server_port() AS server_port,
       pg_is_in_recovery() AS in_recovery;

SELECT name, setting, pending_restart
FROM pg_settings
WHERE name IN (
  'server_version_num', 'data_directory', 'config_file',
  'hba_file', 'ident_file', 'port', 'listen_addresses',
  'TimeZone', 'log_timezone', 'password_encryption',
  'data_checksums', 'fsync', 'synchronous_commit',
  'full_page_writes', 'default_transaction_read_only',
  'transaction_read_only', 'statement_timeout',
  'lock_timeout', 'transaction_timeout'
)
ORDER BY name;

SELECT data_page_checksum_version
FROM pg_control_init();

SELECT count(*) AS hba_parse_errors
FROM pg_hba_file_rules
WHERE error IS NOT NULL;

SELECT datname, datallowconn, datistemplate
FROM pg_database
ORDER BY datname;

SELECT rolname, rolsuper, rolcreaterole,
       rolcreatedb, rolcanlogin, rolreplication
FROM pg_roles
WHERE rolname !~ '^pg_'
ORDER BY rolname;

SELECT count(*) AS other_client_backends
FROM pg_stat_activity
WHERE backend_type = 'client backend'
  AND pid <> pg_backend_pid();

ROLLBACK;