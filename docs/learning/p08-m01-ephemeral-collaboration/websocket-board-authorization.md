# WebSocket upgrades and board authorization

## Where the upgrade fits

WebSocket is a bidirectional transport. On the HTTP/1.1 path used here, the browser starts with an HTTP request that asks the server to upgrade. A successful `101 Switching Protocols` response establishes a connection on which either side can send messages. Cookie authentication can run during the HTTP request. After upgrade, the application must enforce any permissions that can change while the connection stays open. [WebSocket protocol](https://www.rfc-editor.org/rfc/rfc6455) · [Spring WebSocket API](https://docs.spring.io/spring-framework/reference/web/websocket/server.html)

## Why three checks matter

Lee signs in and can open Maya's workshop as a viewer. A different board may belong to someone else. The access cookie proves Lee's identity, while the current PostgreSQL membership determines which board he can join. The browser's `Origin` header answers a third question: which page initiated the connection? A site on a different origin is refused even if the request contains a valid access cookie. Non-browser clients can supply their own origin header, so membership and authentication still control their access.

Long-lived connections create a timing problem. Maya can remove Lee after he upgrades. If the server relied on the handshake alone, Lee could keep renewing the lease with no current board access.

## Where Whiteboard checks access

```mermaid
flowchart LR
    C["Lee's browser"] -->|GET and Upgrade| O["Access cookie and origin"]
    O -->|Authenticated account and board| M["Membership lookup"]
    M --> P[("PostgreSQL")]
    M -->|Member| W["Presence WebSocket"]
    M -->|Nonmember| D["Reject upgrade"]
    W -->|Lease transitions| R[("Redis")]
    classDef browser fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef backend fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef database fill:#ffedd5,stroke:#c2410c,color:#7c2d12
    classDef redis fill:#fef3c7,stroke:#a16207,color:#713f12
    classDef security fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    class C browser
    class M,W backend
    class P database
    class R redis
    class O,D security
```

`BoardSecurity` authenticates the upgrade request using `WB_ACCESS`. The Spring handshake interceptor in `PresenceWebSocketConfiguration` checks the same origin, reads the board ID from the route, and asks `BoardMemberships` for current membership by account UUID. A successful upgrade attaches the board and the verified caller to the connection. Later frames carry a command and, when resuming, a lease ID. The server supplies the board, account, and login session from the connection's verified identity.

```java
attributes.put(BINDING_ATTRIBUTE, new Binding(boardId, caller));
```

The interceptor exists only in the Redis profile. It sends HTTP errors before upgrade. The handler sends WebSocket close frames after upgrade. An ordinary HTTP request can still return a result to the caller by status code. Once the socket is established, applications define a message or close-event contract to communicate later failures.

[Security filter](../../../backend/src/main/java/dev/whiteboard/security/BoardSecurity.java) · [Handshake](../../../backend/src/main/java/dev/whiteboard/presence/PresenceWebSocketConfiguration.java) · [Membership query](../../../backend/src/main/java/dev/whiteboard/board/BoardMemberships.java) · [Lifecycle handler](../../../backend/src/main/java/dev/whiteboard/presence/PresenceWebSocket.java)

## Reconnect, revocation, and failure

```mermaid
sequenceDiagram
    participant L as Lee
    participant A as Instance A
    participant B as Instance B
    participant R as Redis
    rect rgb(219, 234, 254)
        L->>A: Upgrade and join
        A->>R: Open lease for verified board and login
        A-->>L: Joined with lease ID
        L->>B: Upgrade and join with same lease ID
        B->>R: Resume and advance connection generation
        B-->>L: Joined with same lease ID
    end
    rect rgb(254, 226, 226)
        Note over A,B: Maya removes Lee's membership
        L->>B: Heartbeat
        B-->>L: Close with policy violation
    end
```

The handler rechecks JWT expiry and board membership before processing a command and during five-second idle sweeps. If it detects removal, it tries to release the lease with its current generation. Redis expiry covers missed cleanup. When the connection JWT expires, the socket closes and the lease can still be resumed if the tab can authenticate again with the same login before the deadline. A fresh login creates a different login session and cannot resume that lease.

Authoritative lookups avoid relying on a cached membership window. They cost database work on processed commands and idle checks. Cursor fan-out batches current membership checks by board before delivering snapshots. A Redis revocation notification could shorten cleanup time. An independent authorization check is still needed because Pub/Sub delivery can be missed. [Presence ADR](../../adr/0014-separate-ephemeral-presence-from-durable-collaboration.md) · [Snapshot delivery](redis-presence-synchronization.md)

## Knowledge check

- Explain how a valid cookie and a same-origin request can still get `403` for a particular board.
- Suppose a browser reconnects with the same lease ID but a different login. Which check fails, and why is the lease ID insufficient on its own?
- Run `authorizesAPresenceWebSocketBeforeUpgrading` and the takeover scenario in `CrossInstanceBoardUpdatesTest` from IntelliJ with JDK 21 and Docker. Break in the handshake interceptor to inspect the HTTP upgrade, then break in `join` to inspect the binding and lease generation. The [API reference](../../api.md#open-a-presence-websocket) lists the handshakes and messages. [Two-instance test](../../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

The transferable pattern is to authenticate a long-lived transport at entry, bind it to a verified resource and identity, and revalidate permissions at the operations that depend on them.
