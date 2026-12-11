# P06-M01 — How JWT sign-in and logout work

Maya signs in on A and watches a board on B. The browser carries a signed access JWT so B can verify who issued it and which account and login it describes. PostgreSQL tells B whether that login is still active. The two checks answer different questions.

## Start with the two cookies

| Cookie | What it contains | How it is used |
| --- | --- | --- |
| `WB_ACCESS` | Signed JWT with account ID, session ID, issuer, audience, and expiration | Sent to board requests and to the browser's same-origin SSE connection |
| `WB_REFRESH` | Random opaque value | Sent only to `/auth` and exchanged for a new pair when access expires |

Both are `HttpOnly`. The browser can send them while React cannot read them. Both are `Secure` by default. The CSRF cookie pairs with an `X-CSRF-TOKEN` header that the frontend obtains from the server. This is why the browser can use a native `EventSource` and still needs a CSRF token on writes.

## What a JWT proves

A JWT has a header, a payload, and a signature. The payload is readable. The signature makes changes detectable. We keep passwords, refresh tokens, and board roles out of the JWT. Board permissions are checked against the database where the requested board lives.

In [AccessTokens.java](../../../backend/src/main/java/dev/whiteboard/security/AccessTokens.java), the subject is Maya's account UUID and `sid` refers to one login.

```java
var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCE)).issuedAt(now)
        .expiresAt(expires).subject(session.accountId().toString())
        .claim("sid", session.sessionId().toString()).build();
```

On a request, Spring's JWT library checks the signature, issuer, and audience. The application then checks the exact expiry and the PostgreSQL session identified by `sid`. A and B can do this with the same signing key and database. Storing board roles in the token would make a role change depend on when the JWT expires. [Session check](../../../backend/src/main/java/dev/whiteboard/security/AccountSessions.java)

## Refresh replaces the old token

Suppose Maya's access JWT expires. Her next board request receives 401, so the browser asks `/auth/refresh` to renew the session. The server hashes the opaque refresh value to look it up. It locks the owning session row before consuming the credential.

```sql
UPDATE whiteboard.refresh_tokens SET used_at = now()
WHERE digest = ? AND used_at IS NULL
```

One request can consume that row. If a later request presents the same token, the server can detect reuse and revoke that login, including the replacement token. The revocation must commit before the controller returns 401. Otherwise a rollback could leave the replacement usable. The browser coordinates refresh across tabs so two normal requests are less likely to reuse the same token. If a refresh response is lost and the spent token is presented again, Maya signs in again. [Rotation code](../../../backend/src/main/java/dev/whiteboard/security/AccountSessions.java) · [Browser refresh](../../../frontend/src/account-api.ts)

## Why logout works on another instance

```mermaid
sequenceDiagram
    participant Browser
    participant A as Instance A
    participant DB as PostgreSQL
    participant B as Instance B
    Browser->>A: POST /auth/logout with cookies and CSRF header
    A->>DB: Revoke the login session
    A-->>Browser: Expire the access and refresh cookies
    Note over B: An existing board stream belongs to that session
    B->>DB: Check session before the next notice
    DB-->>B: Revoked
    B-->>Browser: Close the SSE stream
```

Imagine a copy of Maya's old JWT still exists. Its signature can still be valid. Sending it back to B after logout returns 401 because the session it names has been revoked. The stream on B uses the same session check before sending another stroke. Idle streams are checked periodically. Redis carries strokes between instances, and both instances read revocation from PostgreSQL. [Logout controller](../../../backend/src/main/java/dev/whiteboard/security/AccountsController.java) · [SSE authorization](../../../backend/src/main/java/dev/whiteboard/board/BoardUpdatesController.java)

## Why the migration matters

Before this phase, Maya's accepted save key belonged to a username. [V8](../../../backend/src/main/resources/db/migration/V8__persist_accounts_and_sessions.sql) assigns Maya an account UUID and uses that UUID for both her board membership and the saved key. A retry after the upgrade still identifies the old stroke and returns its original sequence. A name that only appears in legacy records remains reserved until a trusted operator provisions that identity.

## Try explaining it

- How can B reject a JWT with a valid signature immediately after logout on A? The signature verifies the claims. PostgreSQL verifies that the claimed session is still active.
- Why remember a refresh token after it has been used? A stored digest lets the server identify which login to revoke if that token is replayed.
