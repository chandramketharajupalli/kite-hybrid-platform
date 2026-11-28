# Phase 14.60F Kite and genuine research closure packages

Prepared on2026-11-28; not sent or executed. No authenticated provider request,
password/TOTP automation or genuine-data acquisition occurred. Synthetic research
never qualifies a real stock–strategy pair. These packages are separate from
paper-only deployment and its fixture feed.

## Shortest authentication closure

1. Privately confirm the registered app/callback and intended owner; no secret
   belongs in this document. Verify callback origin/path, HTTPS/proxy behavior,
   browser cookie settings and existing state-attempt lifetime with mock tests.
2. Inspect the locally generated login URL only with redaction. The official
   flow supports round-tripping state through encoded `redirect_params`. Preserve
   the existing browser binding, single-use consumption and missing-state rejection;
   introduce no cookie-only fallback. [Official login flow](https://kite.trade/docs/connect/v3/user/).
3. After a separate bounded approval, one visible owner-assisted browser login
   uses the existing Java login endpoint. The owner enters passwords/TOTP privately.
   Record only state/cookie presence, exact routing booleans, finite failure stage
   and attempt-consumption result. Never retain tokens, query strings, HAR/browser
   storage exports or screenshots containing credentials. Stop on missing state;
   no repeated real login attempts are implied.
4. Only Java exchanges the request token and owns encrypted session persistence.
   Python receives neither trading credentials nor broker authority. Token expiry
   is next-day06:00 or earlier invalidation; refresh entitlement is restricted.
   Daily operator-assisted renewal/revocation remains explicit. [Token lifecycle](https://kite.trade/docs/connect/v3/user/).
5. If explicitly included in that approval, one read-only profile check verifies
   the expected account locally, with booleans/redaction only. Instrument refresh
   is a separate opt-in read-only GET, validated before atomic registry replacement.
   The daily instrument dump is not a fresh execution price. [Instruments](https://kite.trade/docs/connect/v3/market-quotes/).
6. WebSocket validation requires separate approval, an existing authenticated
   Java `KiteSession`, a tiny reviewed subscription list, time/output bounds and
   one clean disconnect. No strategy/orders/signals/risk execution belongs in
   that diagnostic. Normal automated tests remain fake-transport only.
   [WebSocket contract](https://kite.trade/docs/connect/v3/websocket/).

Executable scope before real login: bind exact source commit, local application
and callback configuration fingerprints, owner/app identity privately, one browser
attempt and deadline, existing encrypted-store identity, permitted follow-up GETs,
sanitized evidence destination and cleanup. Configuration values must be concrete
before approval; this template does not invent account identifiers or authorize
application/database startup. Missing private configuration is an owner action.

## Account-specific broker clarification draft — not sent

Please identify the applicable policy and confirm in writing for my account and
Kite application, supplied privately through my registered support channel:

- Whether my self-developed intraday equity system is classified as a Tech-savvy
  retail client, with the exact undertaking, hosting, tagging, registration,
  order-type and account-specific rate/modification requirements.
- The allowed static-IP/egress arrangement, registration and ownership rules,
  primary/secondary IPs and change limits. The broker currently distinguishes
  order-placement whitelisting from read/WebSocket access. Please confirm this
  account's rules and all current exchange revisions. [Broker static-IP guidance](https://support.zerodha.com/category/trading-and-markets/general-kite/kite-api/articles/static-ip),
  [NSE FAQ](https://nsearchives.nseindia.com/web/sites/default/files/inline-files/FAQ_Retail%20Algo_03112025_NSE.pdf).
- Operator-assisted login, callback parameters, revocation and daily token expiry;
  no unattended credential/TOTP automation is proposed.
- Explicit permission, if any, for six/twelve-month five-minute research over
  1,115 symbols and six frozen strategies: acquisition, in-memory processing,
  raw/cached retention duration, cancellation, reconstructable outputs versus
  aggregate reports, required audit retention and deletion duties.
- Any permitted use of data for paper simulation. Current terms restrict API/live
  data use for mock trading and permanent copies/redistribution. We use fabricated
  fixtures for paper tests and need an attributable permission or separately
  licensed simulation/research source before changing that boundary. [Kite terms](https://kite.trade/terms/).

Public documentation is not account-specific approval. The NSE FAQ itself defers
to governing circulars. This draft asks for applicability rather than treating
low order rates or successful authentication as live-trading permission. No
message-sending action is authorized by this document.

## Next genuine backtesting execution package

First obtain attributable acquisition/retention/output permission or choose a
licensed source with those rights. Then seal a package containing the supplier,
permission reference, exact1,115-symbol instrument/universe fingerprint, six
unchanged strategy/version fingerprints, six/twelve-month calendar windows,
five-minute Series v1 methodology, frozen qualification-policy hash, requests/
bytes/deadline/cancellation caps, retention/deletion and sanitized output scope.
Preserve13,380 combinations and the existing causal partitions, confidence/fold/
drawdown/cost rules; no genuine pair is inferred from a synthetic fixture.

Java performs approved acquisition/read-only provider work and validates/export
contracts. Python consumes the permitted research export offline using the
existing environment/unchanged lock; it never authenticates or trades. Use the
existing bounded acquisition and causal backtesting commands after binding their
actual arguments to the permission. Missing rights/data/callback evidence remains
an explicit input, not a reason to download first. No genuine backtest runs under
this preparation-only package.
