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
           (11, '27', 'V27__approved_eod_ownership.sql', 1692923985)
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
           ('trading', 'eod_approved_ownership_snapshots'),
           ('trading', 'eod_approved_owned_entries'),
           ('trading', 'eod_approved_settlement_pins')
), expected_columns(table_name, column_name, column_type) AS (
    VALUES ('eod_approved_ownership_snapshots', 'snapshot_id', 'uuid'),
           ('eod_approved_ownership_snapshots', 'account_id', 'uuid'),
           ('eod_approved_ownership_snapshots', 'session_id', 'uuid'),
           ('eod_approved_ownership_snapshots', 'trading_date', 'date'),
           ('eod_approved_ownership_snapshots', 'calendar_fingerprint', 'character(64)'),
           ('eod_approved_ownership_snapshots', 'captured_at', 'timestamp with time zone'),
           ('eod_approved_ownership_snapshots', 'approved_at', 'timestamp with time zone'),
           ('eod_approved_ownership_snapshots', 'owned_entry_count', 'integer'),
           ('eod_approved_owned_entries', 'snapshot_id', 'uuid'),
           ('eod_approved_owned_entries', 'entry_order_id', 'uuid'),
           ('eod_approved_owned_entries', 'instrument_id', 'uuid'),
           ('eod_approved_owned_entries', 'initial_idempotency_key', 'character varying(128)'),
           ('eod_approved_owned_entries', 'initial_quantity', 'bigint'),
           ('eod_approved_owned_entries', 'initial_limit_price', 'numeric'),
           ('eod_approved_owned_entries', 'initial_disclosed_quantity', 'bigint'),
           ('eod_approved_settlement_pins', 'snapshot_id', 'uuid'),
           ('eod_approved_settlement_pins', 'entry_order_id', 'uuid'),
           ('eod_approved_settlement_pins', 'settled_version', 'bigint'),
           ('eod_approved_settlement_pins', 'reconciliation_id', 'uuid'),
           ('eod_approved_settlement_pins', 'filled_units', 'bigint')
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
), ownership_columns AS (
    SELECT c.relname AS table_name, a.attname AS column_name, format_type(a.atttypid, a.atttypmod) AS column_type,
           a.attnotnull, a.atthasdef, a.attidentity, a.attgenerated
    FROM app_relations c
    JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid
    WHERE c.nspname = 'trading' AND c.relkind = 'r'
      AND c.relname IN (SELECT table_name FROM expected_columns)
      AND a.attnum > 0 AND NOT a.attisdropped
), scoped_roles AS (
    SELECT *
    FROM pg_catalog.pg_roles
    WHERE rolname IN ('eod_ownership_v27_owner', 'eod_ownership_v27_producer', 'eod_ownership_v27_reader')
), runtime_roles AS (
    SELECT oid FROM scoped_roles WHERE rolname IN ('eod_ownership_v27_producer', 'eod_ownership_v27_reader')
)
SELECT EXISTS (
    SELECT
    FROM pg_catalog.pg_database db, pg_catalog.pg_roles admin, scoped_roles owner_role
    WHERE current_user = 'eod_ownership_v27_bootstrap'
      AND session_user = current_user
      AND admin.rolname = current_user AND admin.rolcanlogin AND admin.rolsuper
      AND current_database() = 'eod_ownership_v27_baseline' AND db.datname = current_database()
      AND inet_server_port() = 55446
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
      AND owner_role.rolname = 'eod_ownership_v27_owner'
      AND (SELECT count(*) = 3 AND bool_and(NOT rolcanlogin AND NOT rolinherit AND NOT rolsuper
            AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls)
           FROM scoped_roles)
      AND (SELECT count(*) = 2 FROM runtime_roles)
      AND NOT EXISTS (
          SELECT FROM pg_catalog.pg_auth_members m
          WHERE m.member IN (SELECT oid FROM scoped_roles) OR m.roleid IN (SELECT oid FROM scoped_roles)
      )
      AND db.datdba = owner_role.oid AND db.datallowconn AND NOT db.datistemplate
      AND pg_encoding_to_char(db.encoding) = 'UTF8'
      AND NOT EXISTS (
          SELECT FROM runtime_roles r
          WHERE NOT EXISTS (
              SELECT FROM aclexplode(db.datacl) acl
              WHERE acl.grantee = r.oid AND acl.grantor = owner_role.oid
                AND acl.privilege_type = 'CONNECT' AND NOT acl.is_grantable
          )
             OR NOT has_database_privilege(r.oid, db.oid, 'CONNECT')
             OR has_database_privilege(r.oid, db.oid, 'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
             OR has_parameter_privilege(r.oid, 'session_replication_role', 'SET')
      )
      AND NOT EXISTS (
          SELECT FROM aclexplode(coalesce(db.datacl, acldefault('d', db.datdba))) acl
          WHERE acl.grantee <> owner_role.oid
            AND (acl.grantee NOT IN (SELECT oid FROM runtime_roles) OR acl.grantor <> owner_role.oid
              OR acl.privilege_type <> 'CONNECT' OR acl.is_grantable)
      )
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
          SELECT FROM app_schemas s CROSS JOIN runtime_roles r
          WHERE has_schema_privilege(r.oid, s.oid, 'USAGE,CREATE')
      )
      AND (SELECT count(*) = 13 FROM app_relations WHERE relkind = 'r')
      AND NOT EXISTS (
          SELECT FROM expected_tables e
          WHERE NOT EXISTS (
              SELECT FROM app_relations c
              WHERE c.nspname = e.schema_name AND c.relname = e.table_name
                AND c.relkind = 'r' AND c.relpersistence = 'p'
                AND NOT c.relrowsecurity AND NOT c.relforcerowsecurity AND NOT c.relhasrules
          )
      )
      AND NOT EXISTS (
          SELECT FROM app_relations c WHERE c.relkind NOT IN ('r','i') OR c.relowner <> owner_role.oid
      )
      AND NOT EXISTS (
          SELECT FROM pg_catalog.pg_inherits i JOIN app_relations c ON c.oid IN (i.inhrelid, i.inhparent)
      )
      AND (SELECT count(*) = 20 FROM ownership_columns)
      AND NOT EXISTS (
          SELECT FROM expected_columns e
          WHERE NOT EXISTS (
              SELECT FROM ownership_columns a
              WHERE a.table_name = e.table_name AND a.column_name = e.column_name AND a.column_type = e.column_type
                AND a.attnotnull AND NOT a.atthasdef AND a.attidentity = '' AND a.attgenerated = ''
          )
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
          SELECT FROM app_relations c CROSS JOIN runtime_roles r WHERE CASE
              WHEN c.relkind = 'r' THEN
                  has_table_privilege(r.oid, c.oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER,MAINTAIN')
                  OR has_any_column_privilege(r.oid, c.oid, 'SELECT,INSERT,UPDATE,REFERENCES')
              WHEN c.relkind = 'S' THEN has_sequence_privilege(r.oid, c.oid, 'USAGE,SELECT,UPDATE')
              ELSE false
          END
      )
      AND (SELECT count(*) = 1 FROM app_functions)
      AND EXISTS (
          SELECT FROM app_functions f JOIN pg_catalog.pg_language lang ON lang.oid = f.prolang
          WHERE f.oid = to_regprocedure('trading.eod_approved_ownership_append_only()')
            AND f.proowner = owner_role.oid AND f.prokind = 'f' AND NOT f.prosecdef AND NOT f.proretset
            AND f.prorettype = 'pg_catalog.trigger'::regtype AND f.provolatile = 'v' AND lang.lanname = 'plpgsql'
            AND f.proconfig = ARRAY['search_path=pg_catalog']::text[]
            AND btrim(replace(f.prosrc, chr(13), ''), chr(10)) =
                concat('BEGIN', chr(10), '    RAISE EXCEPTION ''EOD_APPROVED_OWNERSHIP_IMMUTABLE'';', chr(10), 'END;')
            AND NOT EXISTS (
                SELECT FROM runtime_roles r WHERE has_function_privilege(r.oid, f.oid, 'EXECUTE')
            )
            AND NOT EXISTS (
                SELECT FROM aclexplode(coalesce(f.proacl, acldefault('f', f.proowner))) acl
                WHERE acl.grantee <> owner_role.oid
            )
      )
      AND (SELECT count(*) = 3 FROM app_triggers)
      AND NOT EXISTS (
          SELECT FROM (SELECT DISTINCT table_name FROM expected_columns) e
          WHERE NOT EXISTS (
              SELECT FROM app_triggers t
              WHERE t.tgrelid = to_regclass('trading.' || e.table_name)
                AND t.tgname = e.table_name || '_append_only' AND t.tgtype = 58
                AND t.tgfoid = to_regprocedure('trading.eod_approved_ownership_append_only()')
                AND t.tgenabled = 'O' AND t.tgqual IS NULL AND t.tgattr::text = '' AND t.tgnargs = 0
          )
      )
      AND NOT EXISTS (SELECT FROM pg_catalog.pg_extension WHERE extname <> 'plpgsql')
) AS baseline_verified;
