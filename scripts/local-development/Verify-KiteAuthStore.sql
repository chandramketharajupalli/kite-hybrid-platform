\set ON_ERROR_STOP on

SELECT 1 / CASE WHEN current_database() = 'kite_auth_diagnostic'
    AND current_user = 'kite_auth_diagnostic_app'
    AND inet_server_addr() = inet '127.0.0.1'
    AND inet_server_port() = 55439
    AND (pg_control_system()).system_identifier::text = :'system_identifier'
    AND NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)
    AND NOT has_database_privilege(current_database(), 'CREATE')
    AND NOT has_database_privilege(current_database(), 'TEMPORARY')
    AND NOT has_schema_privilege('trading', 'CREATE')
    AND NOT has_table_privilege('trading.kite_access_tokens', 'DELETE')
    THEN 1 ELSE 0 END AS target_checked
    FROM pg_roles WHERE rolname = current_user \gset

-- Exercise the runtime permissions with fabricated values and leave no row.
BEGIN;
INSERT INTO trading.kite_login_attempts (store_id, nonce_digest, created_at, expires_at)
VALUES (repeat('0', 64), repeat('1', 64), now(), now() + interval '1 minute');
WITH locked_attempt AS (
    SELECT store_id, nonce_digest FROM trading.kite_login_attempts
        WHERE store_id = repeat('0', 64) FOR UPDATE SKIP LOCKED
)
DELETE FROM trading.kite_login_attempts AS attempt USING locked_attempt AS locked
    WHERE attempt.store_id = locked.store_id AND attempt.nonce_digest = locked.nonce_digest;
INSERT INTO trading.kite_access_tokens (store_id, token_ciphertext, nonce, issued_at, expires_at)
VALUES (repeat('0', 64), decode(repeat('00', 17), 'hex'), decode(repeat('00', 12), 'hex'), now(), now() + interval '1 minute')
ON CONFLICT (store_id) DO UPDATE
SET token_ciphertext = EXCLUDED.token_ciphertext, nonce = EXCLUDED.nonce,
    issued_at = EXCLUDED.issued_at, expires_at = EXCLUDED.expires_at;
SELECT 1 / CASE WHEN count(*) = 1 THEN 1 ELSE 0 END AS store_checked
    FROM trading.kite_access_tokens WHERE store_id = repeat('0', 64) \gset
ROLLBACK;
SELECT 'KITE_AUTH_STORE_READY' AS result;
