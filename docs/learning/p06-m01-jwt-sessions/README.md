# P06-M01 — How JWT sign-in and logout work

Maya signs in on A and watches a board on B. The browser carries a signed access JWT so B can verify who issued it and which account and login it describes. B validates the access JWT locally. PostgreSQL tracks whether Maya can renew the login with her refresh token.

## Start with the two cookies

| Cookie | What it contains | How it is used |
| --- | --- | --- |
| `WB_ACCESS` | Signed JWT with account ID, username, session ID, issuer, audience, and expiration | Sent to board requests and to the browser's same-origin SSE connection |
| `WB_REFRESH` | Random opaque value | Sent only to `/auth` and exchanged for a new pair when access expires |

Both are `HttpOnly`. The browser can send them while React cannot read them. Both are `Secure` by default. The CSRF cookie pairs with an `X-CSRF-TOKEN` header that the frontend obtains from the server. This is why the browser can use a native `EventSource` and still needs a CSRF token on writes.

## What a JWT proves

A JWT has a header, a payload, and a signature. The payload is readable. The signature makes changes detectable. We keep passwords, refresh tokens, and board roles out of the JWT. Board permissions are checked against the database where the requested board lives.

In [AccessTokens.java](../../../backend/src/main/java/dev/whiteboard/security/AccessTokens.java), the subject is Maya's account UUID and `sid` refers to one login.

```java
var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCE)).issuedAt(now)
        .expiresAt(expires).subject(session.accountId().toString())
        .claim("sid", session.sessionId().toString()).claim("preferred_username", session.username()).build();
```

On a request, Spring's JWT library checks the signature, issuer, and audience. The app checks the exact expiry and takes the account from the signed claims. A and B can do this with the same signing key. Both still ask PostgreSQL whether the account can access the requested board. A role change can take effect without waiting for the token to expire. [JWT validation](../../../backend/src/main/java/dev/whiteboard/security/AccessTokens.java)

## Refresh replaces the old token

Suppose Maya's access JWT expires. Her next board request receives 401, so the browser asks `/auth/refresh` to renew the session. The server hashes the opaque refresh value to look it up. It locks the owning session row before consuming the credential.

```sql
UPDATE whiteboard.refresh_tokens SET used_at = now()
WHERE digest = ? AND used_at IS NULL
```

One request can consume that row. If a later request presents the same token, the server can detect reuse and revoke that login, including the replacement token. The revocation must commit before the controller returns 401. Otherwise a rollback could leave the replacement usable. The browser coordinates refresh across tabs so two normal requests are less likely to reuse the same token. If a refresh response is lost and the spent token is presented again, Maya signs in again. [Rotation code](../../../backend/src/main/java/dev/whiteboard/security/AccountSessions.java) · [Browser refresh](../../../frontend/src/account-api.ts)

## What logout revokes on another instance

```mermaid
sequenceDiagram
    participant Browser
    participant A as Instance A
    participant DB as PostgreSQL
    participant B as Instance B
    Browser->>A: POST /auth/logout with cookies and CSRF header
    A->>DB: Revoke refresh for this login
    A-->>Browser: Expire both authentication cookies
    Note over Browser: Close the local workspace stream
    Browser->>B: Try to renew with the old refresh token
    B->>DB: Check refresh permission
    DB-->>B: Revoked
    B-->>Browser: 401
```

Now imagine another client still has a copy of Maya's access JWT. B can verify the signature and expiry entirely locally, so that client can still use the JWT until it expires. An existing SSE stream can still receive board notices during that window. The server closes it when an authorization check sees that the JWT expired or board membership was removed. [Logout controller](../../../backend/src/main/java/dev/whiteboard/security/AccountsController.java) · [SSE authorization](../../../backend/src/main/java/dev/whiteboard/board/BoardUpdatesController.java)

The original design checked the session in PostgreSQL on every access request. That made logout take effect for copied tokens on the next check. The current design saves that lookup and accepts a remaining window of up to ten minutes. In the local benchmark, median validation was **0.030 ms with JWT only** and **0.172 ms with the session lookup**. Those timings are useful for comparing the two paths locally. Refresh, logout, and board permissions still use PostgreSQL.

## Why the migration matters

Before this phase, Maya's accepted save key belonged to a username. [V8](../../../backend/src/main/resources/db/migration/V8__persist_accounts_and_sessions.sql) assigns Maya an account UUID and uses that UUID for both her board membership and the saved key. A retry after the upgrade still identifies the old stroke and returns its original sequence. A name that only appears in legacy records remains reserved until a trusted operator provisions that identity.

## Try explaining it

- Why can B reject refresh immediately after logout on A while still accepting an unexpired access JWT? Refresh consults the revoked session in PostgreSQL. Access checks the JWT's signed claims and expiry locally.
- Why remember a refresh token after it has been used? A stored digest lets the server identify which login to revoke if that token is replayed.
