-- Read-only catalog check for a separately authorized, sealed owner window.
WITH expected_history(installed_rank, version, script, checksum) AS (
    VALUES (1, '1', 'V1__platform_baseline.sql', 1126476710),
           (2, '2', 'V2__kite_access_tokens.sql', 2086892986),
           (3, '3', 'V3__kite_login_attempts.sql', -364876331),
           (4, '4', 'V4__orders.sql', 150280887),
           (5, '5', 'V5__risk_decisions.sql', 2140640158),
           (6, '6', 'V6__reconciliation_audit.sql', -1994852529),
           (7, '7', 'V7__order_broker_correlation.sql', -1075609537),
           (8, '8', 'V8__strategy_evaluations.sql', -1667990278),
           (9, '9', 'V9__execution_authorization_audit.sql', 1781249265),
           (10, '10', 'V10__unique_broker_order_identity.sql', -36485582),
           (11, '25', 'V25__protective_exit_claims.sql', -1089929346)
), expected_tables(schema_name, table_name) AS (
    VALUES ('public', 'flyway_schema_history'),
           ('trading', 'kite_access_tokens'),
           ('trading', 'kite_login_attempts'),
           ('trading', 'orders'),
           ('trading', 'order_idempotency'),
           ('trading', 'risk_decisions'),
           ('trading', 'reconciliation_decisions'),
           ('trading', 'reconciliation_trades'),
           ('trading', 'strategy_evaluations'),
           ('trading', 'execution_authorizations'),
           ('trading', 'protective_exit_claims'),
           ('trading', 'protective_exit_fills')
), expected_functions(signature) AS (
    VALUES ('trading.protective_exit_claim_advance_only()'),
           ('trading.protective_exit_fill_append_only()')
), expected_triggers(relation, trigger_name, trigger_type, signature) AS (
    VALUES ('trading.protective_exit_claims', 'protective_exit_claim_advance_only', 31,
            'trading.protective_exit_claim_advance_only()'),
           ('trading.protective_exit_claims', 'protective_exit_claims_no_truncate', 34,
            'trading.protective_exit_claim_advance_only()'),
           ('trading.protective_exit_fills', 'protective_exit_fill_append_only', 27,
            'trading.protective_exit_fill_append_only()'),
           ('trading.protective_exit_fills', 'protective_exit_fills_no_truncate', 34,
            'trading.protective_exit_fill_append_only()')
), app_schemas AS (
    SELECT oid, nspname, nspowner, nspacl
    FROM pg_catalog.pg_namespace
    WHERE nspname !~ '^pg_' AND nspname <> 'information_schema'
), app_relations AS (
    SELECT c.*, s.nspname
    FROM pg_catalog.pg_class c
    JOIN app_schemas s ON s.oid = c.relnamespace
), app_functions AS (
    SELECT p.*
    FROM pg_catalog.pg_proc p
    JOIN app_schemas s ON s.oid = p.pronamespace
), app_triggers AS (
    SELECT t.*
    FROM pg_catalog.pg_trigger t
    JOIN app_relations c ON c.oid = t.tgrelid
    WHERE NOT t.tgisinternal
), scoped_roles AS (
    SELECT *
    FROM pg_catalog.pg_roles
    WHERE rolname IN ('protective_v25_owner', 'protective_v25_runtime')
)
SELECT EXISTS (
    SELECT
    FROM pg_catalog.pg_database db, pg_catalog.pg_roles admin,
         scoped_roles owner_role, scoped_roles runtime_role
    WHERE current_user = 'protective_v25_bootstrap'
      AND session_user = current_user
      AND admin.rolname = current_user AND admin.rolcanlogin AND admin.rolsuper
      AND current_database() = 'protective_v25_baseline' AND db.datname = current_database()
      AND inet_server_port() = 55445
      AND host(inet_server_addr()) = '127.0.0.1' AND host(inet_client_addr()) = '127.0.0.1'
      AND current_setting('server_version_num')::integer / 10000 = 18
      AND current_setting('data_checksums') = 'on'
      AND current_setting('default_transaction_read_only') = 'on'
      AND current_setting('transaction_read_only') = 'on'
      AND current_setting('session_replication_role') = 'origin'
      AND NOT pg_is_in_recovery()
      AND EXISTS (
          SELECT FROM pg_catalog.pg_db_role_setting settings
          WHERE settings.setdatabase = db.oid AND settings.setrole = 0
            AND 'default_transaction_read_only=on' = ANY(settings.setconfig)
      )
      AND owner_role.rolname = 'protective_v25_owner'
      AND runtime_role.rolname = 'protective_v25_runtime'
      AND owner_role.oid <> runtime_role.oid
      AND (SELECT count(*) = 2 AND bool_and(NOT rolcanlogin AND NOT rolinherit AND NOT rolsuper
            AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls)
           FROM scoped_roles)
      AND NOT EXISTS (
          SELECT FROM pg_catalog.pg_auth_members m
          WHERE m.member IN (owner_role.oid, runtime_role.oid) OR m.roleid IN (owner_role.oid, runtime_role.oid)
      )
      AND db.datdba = owner_role.oid AND db.datallowconn AND NOT db.datistemplate
      AND pg_encoding_to_char(db.encoding) = 'UTF8'
      AND EXISTS (
          SELECT FROM aclexplode(db.datacl) acl
          WHERE acl.grantee = runtime_role.oid AND acl.grantor = owner_role.oid
            AND acl.privilege_type = 'CONNECT' AND NOT acl.is_grantable
      )
      AND NOT EXISTS (
          SELECT FROM aclexplode(coalesce(db.datacl, acldefault('d', db.datdba))) acl
          WHERE acl.grantee <> owner_role.oid
            AND (acl.grantee <> runtime_role.oid OR acl.grantor <> owner_role.oid
              OR acl.privilege_type <> 'CONNECT' OR acl.is_grantable)
      )
      AND has_database_privilege(runtime_role.oid, db.oid, 'CONNECT')
      AND NOT has_database_privilege(runtime_role.oid, db.oid, 'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
      AND NOT has_parameter_privilege(runtime_role.oid, 'session_replication_role', 'SET')
      AND (SELECT count(*) = 11 FROM public.flyway_schema_history)
      AND NOT EXISTS (
          SELECT FROM expected_history e
          WHERE NOT EXISTS (
              SELECT FROM public.flyway_schema_history h
              WHERE h.installed_rank = e.installed_rank AND h.version = e.version
                AND h.script = e.script AND h.checksum = e.checksum AND h.type = 'SQL' AND h.success
          )
      )
      AND (SELECT count(*) = 2 AND bool_and(nspname IN ('public', 'trading') AND nspowner = owner_role.oid)
           FROM app_schemas)
      AND NOT EXISTS (
          SELECT FROM app_schemas s
          CROSS JOIN LATERAL aclexplode(coalesce(s.nspacl, acldefault('n', s.nspowner))) acl
          WHERE acl.grantee <> owner_role.oid
      )
      AND NOT EXISTS (
          SELECT FROM app_schemas s WHERE has_schema_privilege(runtime_role.oid, s.oid, 'USAGE,CREATE')
      )
      AND (SELECT count(*) = 12 FROM app_relations WHERE relkind = 'r')
      AND NOT EXISTS (
          SELECT FROM expected_tables e
          WHERE NOT EXISTS (
              SELECT FROM app_relations c
              WHERE c.nspname = e.schema_name AND c.relname = e.table_name
                AND c.relkind = 'r' AND c.relpersistence = 'p'
                AND NOT c.relrowsecurity AND NOT c.relforcerowsecurity
          )
      )
      AND NOT EXISTS (
          SELECT FROM app_relations c WHERE c.relkind NOT IN ('r','i') OR c.relowner <> owner_role.oid
      )
      AND NOT EXISTS (
          SELECT FROM app_relations c CROSS JOIN LATERAL aclexplode(c.relacl) acl
          WHERE acl.grantee <> owner_role.oid
      )
      AND NOT EXISTS (
          SELECT FROM app_relations c JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid
          CROSS JOIN LATERAL aclexplode(a.attacl) acl WHERE acl.grantee <> owner_role.oid
      )
      AND NOT EXISTS (
          SELECT FROM app_relations c WHERE CASE
              WHEN c.relkind = 'r' THEN
                  has_table_privilege(runtime_role.oid, c.oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER,MAINTAIN')
                  OR has_any_column_privilege(runtime_role.oid, c.oid, 'SELECT,INSERT,UPDATE,REFERENCES')
              WHEN c.relkind = 'S' THEN has_sequence_privilege(runtime_role.oid, c.oid, 'USAGE,SELECT,UPDATE')
              ELSE false
          END
      )
      AND (SELECT count(*) = 2 FROM app_functions)
      AND NOT EXISTS (
          SELECT FROM expected_functions e
          WHERE NOT EXISTS (
              SELECT FROM app_functions f
              WHERE f.oid = to_regprocedure(e.signature)
                AND f.proowner = owner_role.oid AND f.prokind = 'f' AND NOT f.prosecdef
                AND f.prorettype = 'trigger'::regtype
                AND NOT has_function_privilege(runtime_role.oid, f.oid, 'EXECUTE')
                AND NOT EXISTS (
                    SELECT FROM aclexplode(coalesce(f.proacl, acldefault('f', f.proowner))) acl
                    WHERE acl.grantee <> owner_role.oid
                )
          )
      )
      AND (SELECT count(*) = 4 FROM app_triggers)
      AND NOT EXISTS (
          SELECT FROM expected_triggers e
          WHERE NOT EXISTS (
              SELECT FROM app_triggers t
              WHERE t.tgrelid = to_regclass(e.relation)
                AND t.tgname = e.trigger_name AND t.tgtype = e.trigger_type
                AND t.tgfoid = to_regprocedure(e.signature) AND t.tgenabled = 'O'
          )
      )
      AND NOT EXISTS (SELECT FROM pg_catalog.pg_extension WHERE extname <> 'plpgsql')
) AS baseline_verified;
