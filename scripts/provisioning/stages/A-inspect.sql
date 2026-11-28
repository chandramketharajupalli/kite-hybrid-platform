-- REVIEW TEMPLATE ONLY. No tool in Phase 14.48B executes this file.
-- A separately authorized inspector must pin 127.0.0.1:55432 before connecting.
-- Read-only observations do not authorize resource creation or adoption.
BEGIN TRANSACTION READ ONLY;
SELECT current_database() AS administrative_database, current_user AS inspector,
       host(inet_server_addr()) AS server_address, inet_server_port() AS server_port,
       current_setting('server_version') AS server_version,
       current_setting('TimeZone') AS session_timezone,
       replace(current_setting('data_directory'), chr(92), '/') AS data_directory,
       (SELECT system_identifier::text FROM pg_control_system()) AS system_identifier,
       current_setting('password_encryption') AS password_encryption;
SELECT oid, datname, pg_get_userbyid(datdba) AS owner, datallowconn
FROM pg_database
WHERE datname IN ('phase1447o_app_dev', 'phase1447o_registry_dev') ORDER BY datname;
SELECT oid, rolname, rolcanlogin, rolsuper, rolcreatedb, rolcreaterole,
       rolreplication, rolbypassrls, rolinherit
FROM pg_roles
WHERE rolname IN ('phase1447o_migrator', 'phase1447o_app_runtime', 'phase1447o_registry_runtime')
ORDER BY rolname;
SELECT datname, pid, usename, client_addr, state
FROM pg_stat_activity
WHERE pid <> pg_backend_pid() AND backend_type = 'client backend'
  AND datname IN ('phase1447o_app_dev', 'phase1447o_registry_dev');
SELECT database, owner FROM pg_prepared_xacts
WHERE database IN ('phase1447o_app_dev', 'phase1447o_registry_dev');
-- Do not select options: some authentication methods can contain sensitive data.
-- The future inspector must determine first matching rule, not merely find SCRAM anywhere.
SELECT rule_number, type, database, user_name, address, netmask, auth_method,
       error IS NOT NULL AS invalid_rule
FROM pg_hba_file_rules ORDER BY rule_number;
COMMIT;
