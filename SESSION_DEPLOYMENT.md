# Railway session rollout

Use the existing PostgreSQL service, HTTPS proxies and production profile (`SPRING_PROFILES_ACTIVE=postgres`). Keep mock authentication disabled. No new secrets or services are required. Flyway V45 creates SPRING_SESSION, SPRING_SESSION_ATTRIBUTES and customer_device. Keep database access restricted to trusted operators and the backend. The session tables contain credentials and serialized state. Exclude cookies from logs.

Deploy the backend first, then both React apps together. Old in-memory sessions cannot be transferred. Expect a one-time sign-in and ask users to save work and refresh open tabs. The new clients send authenticated activity requests, so old clients must be refreshed. A rollback requires rolling the clients back too. Leave the additive tables intact and invalidate sessions and remembered devices before re-enabling after a security rollback.

Optional Railway backend overrides use Spring durations.

| Setting | Default |
| --- | --- |
| WEBMALL_CUSTOMER_IDLE | 2h |
| WEBMALL_CUSTOMER_MAX | 24h |
| WEBMALL_MERCHANT_IDLE | 1h |
| WEBMALL_POS_IDLE | 30m |
| WEBMALL_MERCHANT_MAX | 12h |
| WEBMALL_PLATFORM_IDLE | 15m |
| WEBMALL_PLATFORM_MAX | 8h |
| WEBMALL_REMEMBER_MAX | 30d |

Keep idle durations above the five-minute warning window. Changes apply fully on the next login. POS and merchant share a browser session. The latest active portal view selects its idle duration. Sign out of shared terminals when leaving. Only customers may opt into device restoration. The browser keeps a Secure, HttpOnly, SameSite=Strict cookie. The database stores its hash, customer revision and fixed expiration. Restoration rotates the token without extending that expiration. A non-secret browser flag tells the Marketplace to check for a returning session. Sign out removes the current device credential.

## Staging checks

1. Verify anonymous shopping and each sign-in over HTTPS. Verify the host-only session cookie flags and confirm no device cookie without customer opt-in.
2. Restart the backend against the same database without clearing browser cookies. Reload a protected page and confirm the account is unchanged.
3. On a staging account with a six-minute idle override, interact every minute for several minutes, then stop. Check the warning and both actions. Verify that background polling alone cannot renew the session. An absolute deadline requires a new session.
4. Check POS and normal portal timeouts separately. For customers, close and reopen the browser after opt-in, then sign out and verify restoration fails. Repeat after password reset.
