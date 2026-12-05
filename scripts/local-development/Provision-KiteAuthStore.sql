\set ON_ERROR_STOP on

-- Require the new loopback cluster identity before any mutation.
SELECT 1 / CASE WHEN current_database() = 'postgres'
    AND current_user = 'kite_auth_diagnostic_admin'
    AND inet_server_addr() = inet '127.0.0.1'
    AND inet_server_port() = 55439
    AND (pg_control_system()).system_identifier::text = :'system_identifier'
    AND :'system_identifier' NOT IN ('7703302551191064340', '7713151317417665228', '7715065384338227840')
    THEN 1 ELSE 0 END AS target_checked \gset

SET password_encryption = 'scram-sha-256';
CREATE ROLE kite_auth_diagnostic_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE
    NOINHERIT NOREPLICATION NOBYPASSRLS;
\password kite_auth_diagnostic_app
CREATE DATABASE kite_auth_diagnostic TEMPLATE template0 ENCODING 'UTF8';
REVOKE ALL ON DATABASE kite_auth_diagnostic FROM PUBLIC;
GRANT CONNECT ON DATABASE kite_auth_diagnostic TO kite_auth_diagnostic_app;
\connect kite_auth_diagnostic

BEGIN;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
CREATE SCHEMA trading;
\ir ../../apps/trading-core/src/main/resources/db/migration/V2__kite_access_tokens.sql
\ir ../../apps/trading-core/src/main/resources/db/migration/V3__kite_login_attempts.sql
GRANT USAGE ON SCHEMA trading TO kite_auth_diagnostic_app;
GRANT EXECUTE ON FUNCTION pg_catalog.pg_control_system() TO kite_auth_diagnostic_app;
GRANT SELECT, INSERT, DELETE ON trading.kite_login_attempts TO kite_auth_diagnostic_app;
-- Row locking during nonce cleanup requires UPDATE on at least one column.
GRANT UPDATE (expires_at) ON trading.kite_login_attempts TO kite_auth_diagnostic_app;
GRANT SELECT, INSERT ON trading.kite_access_tokens TO kite_auth_diagnostic_app;
GRANT UPDATE (token_ciphertext, nonce, issued_at, expires_at)
    ON trading.kite_access_tokens TO kite_auth_diagnostic_app;
COMMIT;
