# ADR 0009 — Persist accounts and rotate browser sessions

**Status** — Accepted by the owner on 11 December 2026 for P06-M01.

## Identity and migration

Use UUID accounts in PostgreSQL. Migration V8 reserves every username referenced by board memberships or existing save keys, then moves both relationships to account UUIDs. The migration preserves event sequences, payloads, and retry keys. An account without a password hash cannot sign in. Trusted demo provisioning sets the Maya and Lee hashes once using explicit local configuration. Public registration cannot claim a reserved username. New usernames use lowercase ASCII, while legacy identities retain their exact names.

Registration requires 15 to 128 password characters and uses a small local blocklist for common passwords and username-based choices. Store individually salted Argon2id hashes using Spring Security. See [NIST password guidance](https://pages.nist.gov/800-63-4/sp800-63b.html#passwordver) and the [OWASP Argon2id parameters](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html).

## Browser credentials

Use a signed, ten-minute HS256 access JWT in the same-origin `WB_ACCESS` cookie. Its subject is the account ID, and `sid` identifies one login session. Pin the algorithm and validate issuer, audience, expiration, and the active PostgreSQL session. All serving instances use the same configured signing key. A standalone development process can use an ephemeral key. A signed JWT makes the claims independently verifiable and the session lookup makes logout effective across instances.

Issue a random opaque refresh credential in `WB_REFRESH`, scoped to `/auth`. Store its SHA-256 digest and keep spent digests through the session's seven-day absolute lifetime. Refresh locks the owning session row, consumes the current token, and inserts its replacement in the same transaction. Seeing a spent token revokes that session and commits the revocation before responding with 401. A lost refresh reply can require a new login. The browser coordinates refreshes with a same-origin lock where supported. These choices follow the rotation and validation patterns in [RFC 9700](https://datatracker.ietf.org/doc/html/rfc9700#section-4.14.2) and [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725).

Both authentication cookies are `HttpOnly` and `SameSite=Lax`, with `Secure` by default. Local loopback HTTP can disable `Secure` explicitly. Spring's CSRF token repository uses a cookie and the matching `X-CSRF-TOKEN` request header. A same-origin client obtains the header value from `GET /auth/csrf` or a board read. The credentials stay in cookies, so native EventSource can continue to connect without custom headers or URL tokens. [Spring Security CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html) · [EventSource](https://html.spec.whatwg.org/multipage/server-sent-events.html#the-eventsource-interface)

## Logout and live access

Logout revokes the current login in PostgreSQL and expires its browser cookies. The presented refresh token identifies the session even if its access cookie has expired. Each subsequent protected request checks the shared session. SSE checks session validity and board membership before delivering a notice, and a periodic check closes idle streams when authorization expires or is revoked. The check governs delivery decisions made after revocation is visible in PostgreSQL. A frame already being written can finish.

Session revocation uses PostgreSQL across instances. Redis Pub/Sub still carries committed board notices. This adds database reads to authenticated requests and SSE checks. Load testing and tuning are tracked in Phase 09.

[Phase 06 ledger](../phases/06-accounts-and-board-management.md#p06-m01) · [Learning guide](../learning/p06-m01-jwt-sessions/README.md)
