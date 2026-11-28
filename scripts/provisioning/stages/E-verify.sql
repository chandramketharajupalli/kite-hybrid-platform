-- REVIEW TEMPLATE ONLY. No Phase 14.48B execution or inferred ownership.
-- Future executor must verify exact approved database, recorded OID/owner,
-- cluster identity and per-stage authorization before applying this inspection.
BEGIN TRANSACTION READ ONLY;
SELECT current_database() AS database_name, current_user AS inspector,
       host(inet_server_addr()) AS server_address, inet_server_port() AS server_port,
       current_setting('server_version') AS server_version,
       current_setting('TimeZone') AS session_timezone,
       replace(current_setting('data_directory'), chr(92), '/') AS data_directory,
       (SELECT system_identifier::text FROM pg_control_system()) AS system_identifier;
SELECT oid, datname, pg_get_userbyid(datdba) AS owner, datacl
FROM pg_database WHERE datname IN ('phase1447o_app_dev', 'phase1447o_registry_dev');
SELECT oid, rolname, rolcanlogin, rolsuper, rolcreatedb, rolcreaterole,
       rolreplication, rolbypassrls, rolinherit
FROM pg_roles
WHERE rolname IN ('phase1447o_migrator', 'phase1447o_app_runtime', 'phase1447o_registry_runtime');
SELECT granted.rolname AS granted_role, member.rolname AS member_role, m.admin_option
FROM pg_auth_members m JOIN pg_roles granted ON granted.oid=m.roleid
JOIN pg_roles member ON member.oid=m.member
WHERE granted.rolname IN ('phase1447o_migrator', 'phase1447o_app_runtime', 'phase1447o_registry_runtime')
   OR member.rolname IN ('phase1447o_migrator', 'phase1447o_app_runtime', 'phase1447o_registry_runtime');
SELECT nspname, pg_get_userbyid(nspowner) AS owner, nspacl
FROM pg_namespace WHERE nspname IN ('public','trading');
SELECT c.relname, c.relkind, pg_get_userbyid(c.relowner) AS owner, c.relacl
FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
WHERE n.nspname IN ('trading','public') AND c.relkind IN ('r','p','S') ORDER BY n.nspname,c.relname;
SELECT c.relname, a.attname, a.attacl
FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid
JOIN pg_namespace n ON n.oid=c.relnamespace
WHERE n.nspname='trading' AND a.attnum>0 AND NOT a.attisdropped AND a.attacl IS NOT NULL;
SELECT p.proname, p.prosecdef, p.proacl, pg_get_userbyid(p.proowner) AS owner
FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='trading';
SELECT installed_rank, version, description, type, script, checksum, success
FROM public.flyway_schema_history ORDER BY installed_rank;
SELECT datname, pid, usename, client_addr, state
FROM pg_stat_activity
WHERE pid <> pg_backend_pid() AND backend_type='client backend'
  AND datname IN ('phase1447o_app_dev','phase1447o_registry_dev');
SELECT database, owner FROM pg_prepared_xacts
WHERE database IN ('phase1447o_app_dev','phase1447o_registry_dev');
-- A privileged inspector may check SCRAM algorithm without exposing verifiers.
SELECT rolname, coalesce(rolpassword LIKE 'SCRAM-SHA-256$%', false) AS scram_verifier
FROM pg_authid
WHERE rolname IN ('phase1447o_migrator', 'phase1447o_app_runtime', 'phase1447o_registry_runtime');
COMMIT;
