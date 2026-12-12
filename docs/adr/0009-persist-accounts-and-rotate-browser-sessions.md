# ADR 0009 — Persist accounts and rotate browser sessions

**Status** — Accepted by the owner on 11 December 2026 for P06-M01. The owner subsequently approved JWT-only access validation. The session lookup described in the original decision is superseded by the policy below.

## Identity and migration

Use UUID accounts in PostgreSQL. Migration V8 reserves every username referenced by board memberships or existing save keys, then moves both relationships to account UUIDs. The migration preserves event sequences, payloads, and retry keys. An account without a password hash cannot sign in. Trusted demo provisioning sets the Maya and Lee hashes once using explicit local configuration. Public registration cannot claim a reserved username. New usernames use lowercase ASCII, while legacy identities retain their exact names.

Registration requires 15 to 128 password characters and uses a small local blocklist for common passwords and username-based choices. Store individually salted Argon2id hashes using Spring Security. See [NIST password guidance](https://pages.nist.gov/800-63-4/sp800-63b.html#passwordver) and the [OWASP Argon2id parameters](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html).

## Browser credentials

Use a signed, ten-minute HS256 access JWT in the same-origin `WB_ACCESS` cookie. The signed claims include the account UUID, username, session ID, issuer, audience, and expiry. Each instance uses the same signing key and checks the algorithm, signature, issuer, audience, and expiry locally. PostgreSQL still supplies board permissions. Access validation needs neither PostgreSQL session state nor Redis. During the upgrade, an existing access cookie without the signed username is rejected and the browser can exchange its existing refresh cookie for the new format.

Issue a random opaque refresh credential in `WB_REFRESH`, scoped to `/auth`. Store its SHA-256 digest and keep spent digests through the session's seven-day absolute lifetime. Refresh locks the owning session row, consumes the current token, and inserts its replacement in the same transaction. Seeing a spent token revokes further refresh for that session and commits the revocation before responding with 401. A lost refresh reply can require a new login. The browser coordinates refreshes with a same-origin lock where supported. These choices follow the rotation and validation patterns in [RFC 9700](https://datatracker.ietf.org/doc/html/rfc9700#section-4.14.2) and [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725).

Both authentication cookies are `HttpOnly` and `SameSite=Lax`, with `Secure` by default. Local loopback HTTP can disable `Secure` explicitly. Spring's CSRF token repository uses a cookie and the matching `X-CSRF-TOKEN` request header. A same-origin client obtains the header value from `GET /auth/csrf` or a board read. The credentials stay in cookies, so native EventSource can continue to connect without custom headers or URL tokens. [Spring Security CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html) · [EventSource](https://html.spec.whatwg.org/multipage/server-sent-events.html#the-eventsource-interface)

## Logout and live access

Logout revokes refresh for the current login in PostgreSQL and expires both authentication cookies. The refresh token can identify the login even if the access cookie has expired. A client that kept a copy of an access JWT can still use it for its remaining lifetime, up to ten minutes, subject to current board membership. Refresh reuse has the same effect on previously issued access JWTs. The browser signing out closes its own workspace stream.

An already-open SSE connection can continue until its access JWT expires or board membership is removed. The server checks both before sending notices and rechecks idle connections. Redis Pub/Sub still carries board notices. PostgreSQL remains the shared source of truth for refresh rotation and logout revocation.

The original design checked PostgreSQL on every access validation to revoke an issued JWT on the next check. A warm local comparison measured 0.030 ms median for JWT-only validation and 0.172 ms for JWT plus the session lookup. The loopback HTTP comparison measured 1.396 ms and 1.864 ms respectively. The owner chose to accept the bounded access window and keep the protected request path independent of session storage. These figures describe one local run.

[Phase 06 ledger](../phases/06-accounts-and-board-management.md#p06-m01) · [Learning guide](../learning/p06-m01-jwt-sessions/README.md)
