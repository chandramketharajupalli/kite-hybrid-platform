-- Explicit owner-installed routines. Provisioning revokes PUBLIC execution in the same transaction.
CREATE FUNCTION trading.lock_protective_entry(target_order_id uuid, target_instrument_id uuid,
                                              target_version bigint, owned_units bigint)
RETURNS uuid
LANGUAGE sql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $protective_entry_lock$
    SELECT entry.order_id
    FROM trading.orders AS entry
    WHERE entry.order_id = $1
      AND entry.instrument_id = $2
      AND entry.version = $3
      AND $4 > 0
      AND ((entry.state = 'FILLED' AND entry.quantity = $4)
           OR (entry.state = 'CANCELLED' AND entry.quantity >= $4))
      AND entry.side = 'BUY'
      AND entry.product = 'INTRADAY'
      AND entry.order_type = 'LIMIT'
      AND entry.validity = 'DAY'
      AND entry.variety = 'REGULAR'
      AND entry.limit_price > 0 AND entry.limit_price < 'Infinity'::numeric
      AND entry.trigger_price IS NULL
      AND entry.broker_order_id <> ''
      AND entry.broker_correlation_id IS NOT NULL
      AND entry.failure_category IS NULL
    FOR SHARE OF entry
$protective_entry_lock$;

CREATE FUNCTION trading.lock_protective_sell(target_order_id uuid, target_account_id uuid,
                                             target_instrument_id uuid, target_trading_date date)
RETURNS uuid
LANGUAGE sql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $protective_sell_lock$
    SELECT sell.order_id
    FROM trading.protective_exit_claims AS claim
    JOIN trading.orders AS sell ON sell.broker_correlation_id = claim.correlation
    JOIN trading.order_idempotency AS identity
      ON identity.idempotency_key = sell.idempotency_key AND identity.order_id = sell.order_id
    WHERE sell.order_id = $1
      AND claim.account_id = $2 AND claim.instrument_id = $3 AND claim.trading_date = $4
      AND sell.order_id <> claim.entry_order_id
      AND sell.idempotency_key = 'protective-exit:' || claim.correlation
      AND sell.created_at = claim.started_at
      AND sell.instrument_id = claim.instrument_id AND sell.quantity = claim.owned_quantity
      AND sell.side = 'SELL' AND sell.product = 'INTRADAY'
      AND sell.validity = 'DAY' AND sell.variety = 'REGULAR'
      AND sell.trigger_price IS NULL AND sell.disclosed_quantity = 0 AND sell.failure_category IS NULL
      AND ((sell.order_type = 'MARKET' AND sell.limit_price IS NULL)
           OR (sell.order_type = 'LIMIT' AND sell.limit_price > 0 AND sell.limit_price < 'Infinity'::numeric))
      AND ((sell.state = 'SUBMITTING' AND claim.broker_order_id IS NULL
            AND sell.broker_order_id IS NULL AND sell.updated_at = claim.started_at)
           OR (sell.state IN ('PARTIALLY_FILLED', 'FILLED')
               AND sell.broker_order_id = claim.broker_order_id
               AND sell.updated_at = claim.exchange_updated_at))
    FOR UPDATE OF sell
$protective_sell_lock$;

CREATE FUNCTION trading.create_protective_sell(target_account_id uuid, target_instrument_id uuid,
                                               target_trading_date date, target_order_id uuid,
                                               approved_order_type text, approved_limit_price numeric,
                                               approved_fingerprint text)
RETURNS uuid
LANGUAGE sql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $protective_sell_create$
    WITH scoped_claim AS MATERIALIZED (
        SELECT claim.correlation, claim.instrument_id, claim.owned_quantity, claim.started_at
        FROM trading.protective_exit_claims AS claim
        JOIN trading.orders AS entry ON entry.order_id = claim.entry_order_id
        WHERE claim.account_id = $1 AND claim.instrument_id = $2 AND claim.trading_date = $3
          AND $4 IS NOT NULL AND $4 <> claim.entry_order_id
          AND claim.correlation IS NOT NULL AND claim.started_at >= entry.updated_at
          AND (entry.created_at AT TIME ZONE 'Asia/Kolkata')::date = claim.trading_date
          AND (claim.started_at AT TIME ZONE 'Asia/Kolkata')::date = claim.trading_date
          AND claim.broker_order_id IS NULL AND claim.exchange_updated_at IS NULL
          AND trading.lock_protective_entry(claim.entry_order_id, claim.instrument_id,
                                            claim.entry_version, claim.owned_quantity) = entry.order_id
          AND (($5 = 'MARKET' AND $6 IS NULL)
               OR ($5 = 'LIMIT' AND $6 > 0 AND $6 < 1e18::numeric AND $6 = trunc($6, 18)))
          AND $7 ~ '^[0-9a-f]{64}$'
        FOR UPDATE OF claim
    ), claimed_identity AS (
        INSERT INTO trading.order_idempotency (idempotency_key, command_fingerprint, order_id)
        SELECT 'protective-exit:' || correlation, $7, $4
        FROM scoped_claim
        ON CONFLICT (idempotency_key) DO NOTHING
        RETURNING idempotency_key, order_id
    ), created AS (
        INSERT INTO trading.orders (
            order_id, idempotency_key, instrument_id, side, quantity, order_type, product, validity,
            limit_price, trigger_price, disclosed_quantity, variety, state, broker_order_id,
            broker_correlation_id, failure_category, created_at, updated_at, version
        )
        SELECT identity.order_id, identity.idempotency_key, claim.instrument_id, 'SELL', claim.owned_quantity,
               $5, 'INTRADAY', 'DAY', $6, NULL, 0, 'REGULAR', 'SUBMITTING', NULL, claim.correlation,
               NULL, claim.started_at, claim.started_at, 0
        FROM claimed_identity AS identity
        JOIN scoped_claim AS claim ON identity.idempotency_key = 'protective-exit:' || claim.correlation
        RETURNING order_id
    )
    SELECT order_id FROM created
$protective_sell_create$;

CREATE FUNCTION trading.advance_protective_sell(target_account_id uuid, target_instrument_id uuid,
                                                target_trading_date date, target_order_id uuid,
                                                target_version bigint)
RETURNS boolean
LANGUAGE sql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $protective_sell_advance$
    WITH scoped_claim AS MATERIALIZED (
        SELECT claim.account_id, claim.instrument_id, claim.trading_date, claim.entry_order_id,
               claim.owned_quantity, claim.correlation, claim.started_at,
               claim.broker_order_id, claim.exchange_updated_at
        FROM trading.protective_exit_claims AS claim
        JOIN trading.orders AS entry ON entry.order_id = claim.entry_order_id
        WHERE claim.account_id = $1 AND claim.instrument_id = $2 AND claim.trading_date = $3
          AND claim.broker_order_id <> entry.broker_order_id
          AND trading.lock_protective_entry(claim.entry_order_id, claim.instrument_id,
                                            claim.entry_version, claim.owned_quantity) = entry.order_id
        FOR UPDATE OF claim
    ), totals AS (
        SELECT claim.*, fills.units, fills.in_scope
        FROM scoped_claim AS claim
        CROSS JOIN LATERAL (
            SELECT sum(fill.quantity) AS units,
                   bool_and(fill.filled_at BETWEEN claim.started_at AND claim.exchange_updated_at) AS in_scope
            FROM trading.protective_exit_fills AS fill
            WHERE fill.account_id = claim.account_id
              AND fill.instrument_id = claim.instrument_id
              AND fill.trading_date = claim.trading_date
        ) AS fills
    ), advanced AS (
        UPDATE trading.orders AS sell
        SET state = CASE WHEN totals.units = totals.owned_quantity THEN 'FILLED' ELSE 'PARTIALLY_FILLED' END,
            broker_order_id = totals.broker_order_id,
            updated_at = totals.exchange_updated_at,
            version = sell.version + 1
        FROM totals
        WHERE sell.order_id = $4 AND sell.version = $5
          AND sell.order_id <> totals.entry_order_id
          AND sell.broker_correlation_id = totals.correlation
          AND sell.idempotency_key = 'protective-exit:' || totals.correlation
          AND sell.created_at = totals.started_at
          AND sell.instrument_id = totals.instrument_id AND sell.quantity = totals.owned_quantity
          AND sell.side = 'SELL' AND sell.product = 'INTRADAY'
          AND sell.validity = 'DAY' AND sell.variety = 'REGULAR'
          AND sell.trigger_price IS NULL AND sell.disclosed_quantity = 0 AND sell.failure_category IS NULL
          AND ((sell.order_type = 'MARKET' AND sell.limit_price IS NULL)
               OR (sell.order_type = 'LIMIT' AND sell.limit_price > 0 AND sell.limit_price < 'Infinity'::numeric))
          AND ((sell.state = 'SUBMITTING' AND sell.broker_order_id IS NULL
                AND sell.updated_at = totals.started_at AND sell.updated_at <= totals.exchange_updated_at)
               OR (sell.state = 'PARTIALLY_FILLED' AND sell.broker_order_id = totals.broker_order_id
                   AND sell.updated_at < totals.exchange_updated_at))
          AND totals.units > 0 AND totals.units <= totals.owned_quantity AND totals.in_scope
          AND EXISTS (
              SELECT FROM trading.order_idempotency AS identity
              WHERE identity.idempotency_key = sell.idempotency_key AND identity.order_id = sell.order_id
          )
        RETURNING sell.order_id
    )
    SELECT EXISTS (SELECT FROM advanced)
$protective_sell_advance$;
