# Phase 14.60G: Kite authentication and permissions

Preparation only. No real provider request or communication was made. The paper
runtime does not scan the broker authentication components. Authentication needs
the separately configured existing Java application and its existing token/attempt
stores; it is not enabled by the paper deployment profile.

## One-attempt diagnostic binding

Proposed reference `PHASE-14.60G-KITE-AUTH-01`, pending owner-provided private
configuration and final approval. Bind the exact source revision and built artifact
hash, process owner, existing application's start/stop commands and deadline,
registered callback scheme/host/port/path, TLS and proxy routing, existing attempt
store and encrypted-token store identities, expected account/app identity, and
protected sanitized evidence destination. Establish those values locally without
printing secrets. Confirm the application and stores can be used under their own
existing authorization; this packet does not authorize operational migration.

One visible browser, one login attempt, maximum ten minutes from nonce issuance:

1. Verify disabled trading/live/order/streaming components and existing secure
   operator access. Start only the specifically bound authentication application
   if its startup is included in the final approved packet. Record configuration
   checks as booleans, not values. No automatic retry.
2. Navigate to `/api/broker/kite/auth/login` at the registered callback origin.
   Owner enters password and TOTP directly into the official browser page. Inspect
   only redacted facts: outer `redirect_params` present and decoding to exactly
   one `state` parameter, origin routing and cookie attributes. Do not record the
   actual URL, state, cookie, request token, API key, secret or browser storage.
3. Allow the one callback and, only after validated state and browser nonce, the
   existing Java one-shot `/session/token` exchange and encrypted persistence.
   Record finite result code and callback state/cookie presence/match/consumption
   booleans. Stop at missing/invalid state, cookie, routing, store, exchange or
   identity failure. No replay or state bypass. No profile, instruments, websocket,
   historical or order calls are included.
4. Verify local authenticated status and encrypted-store success without exposing
   tokens; stop the bounded process according to the approved plan. Preserve only
   sanitized evidence. Subsequent daily login is interactive; expired/revoked state
   requires a fresh separately authorized flow, never automated credentials.

The actual adapter URL-encodes `state=<nonce>` inside `redirect_params`, matching
the [official login contract](https://kite.trade/docs/connect/v3/user/). The login
controller canonicalizes origin before setting host-only `KITE_LOGIN_NONCE`,
HttpOnly, SameSite=Lax, path `/api/broker/kite/auth`, Secure when callback uses
HTTPS. State and cookie are both mandatory, equal and single-use; duplicate state
or cookies fail closed. The 32-byte random nonce expires after ten minutes; only
its SHA-256 digest is stored. The callback consumes the attempt before exchange.
Previously missing callback state is an observed failure, not proof of its cause.
The actual browser/proxy roundtrip remains unverified until the approved attempt.

## Consolidated broker clarification — draft, not sent

Subject: Account-specific Kite Connect data rights and retail algo requirements

Please confirm in writing for my account and registered Kite application (details
provided privately through the registered support channel):

1. May I acquire six- and twelve-month five-minute historical equity candles for
   1,115 instruments, process them in memory across six strategies, retain any
   raw/cache data, and retain aggregate or per-instrument derived backtest results?
   Please specify request limits, permitted duration, deletion and audit duties.
2. May instrument identifiers and symbol mapping snapshots be retained for
   reproducibility? What retention and redistribution restrictions apply?
3. May historical or live Kite data be used in paper/mock simulation? If so,
   what written permission, restrictions and retention terms apply? Current
   [Kite terms](https://kite.trade/terms/) restrict mock/live-data use; API access
   alone is not assumed to grant this purpose.
4. What retail algo classification, registration, tagging, hosting, order types,
   rates, modification limits and other execution restrictions apply to my
   self-developed intraday system? Which current exchange circulars govern it?
5. What static IP registration, ownership and change rules apply to my account,
   and which operations require it? The current [broker guidance](https://support.zerodha.com/category/trading-and-markets/general-kite/kite-api/articles/static-ip)
   distinguishes API order placement from read/WebSocket access; please confirm
   the applicable account-specific requirements.
6. Please confirm interactive daily login, callback parameter behavior, session
   expiry and revocation requirements for this application.

If rights do not cover a requested use, obtain a written licence from an exchange
data vendor whose contract expressly permits the specific acquisition, retention,
derived results and simulation use. No particular vendor is represented as
licensed for this account without contract verification. The draft is for owner
review and has not been sent.
