# Zerodha Kite Connect support ticket draft

**Review status** Draft awaiting owner review.

## Subject

Kite Connect final redirect omits the callback state parameter

## Message

Hello Zerodha Kite Connect Support,

Could you help us understand why the final `/connect/finish` redirect to our registered loopback callback omitted the top-level `state` parameter?

- **Application login link, verified offline.** The outer `redirect_params` parameter is present and contains a nested `state` key. The live initial Kite request was unobserved.
- **Final Kite redirect, observed.** The `Location` header from `/connect/finish` omitted top-level `state`.
- **Registered callback, observed.** The parameters `action`, `type`, `status`, and `request_token` were present. The `state` parameter was absent, so our application rejected the callback before token exchange.

The Kite Connect login documentation describes forwarding the keys supplied in `redirect_params` to the registered redirect URL. [Kite Connect login flow](https://kite.trade/docs/connect/v3/user/#login-flow)

Is `/connect/finish` expected to preserve a supplied `state` key for loopback redirects? Are there documented conditions under which it is omitted? Please confirm the supported login URL format or flow for reliably returning `state` so we can keep callback validation in place.

Thank you.
