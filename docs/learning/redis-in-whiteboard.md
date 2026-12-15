# Redis in Time-Travel Whiteboard

## Start with the roles

Redis serves two jobs in this project. **Pub/Sub** carries messages between app instances. **Keys** hold the current live presence records and expiry deadlines. PostgreSQL is authoritative for committed board events, account membership, and historical board state.

A **key** names stored data that a client can read later. A **channel** names a route for messages to clients listening at that moment. Subscribing to a channel does not create a history of the messages. This distinction explains most of the recovery design.

```mermaid
flowchart LR
    A["Maya's browser"] -->|HTTP and WebSocket| S["App instance A"]
    S -->|Commit drawing| P[("PostgreSQL")]
    S -->|Post-commit notice| D["Redis board-notices channel"]
    S -->|Update cursor lease| K[("Redis presence keys")]
    S -->|Board ID changed| E["Redis presence-notices channel"]
    D --> T["App instance B"]
    E --> T
    T -->|Reconcile presence| K
    T -->|Read committed history| P
    T -->|SSE and WebSocket| B["Lee's browser"]
    classDef client fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef app fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef durable fill:#ffedd5,stroke:#c2410c,color:#7c2d12
    classDef redis fill:#fef3c7,stroke:#a16207,color:#713f12
    class A,B client
    class S,T app
    class P durable
    class D,K,E redis
```

## The two channels

| Default channel | Publisher | Payload | Subscriber behavior |
| --- | --- | --- | --- |
| `whiteboard:local:board-notices` | `RedisBoardNotices` after a PostgreSQL commit | JSON with board ID, sequence, event type, and event payload | Each app instance forwards the notice to its authorized local SSE clients for that board. |
| `whiteboard:local:presence-notices` | `RedisPresenceNotices` after a presence change | The board UUID as a string | Each app marks that board dirty and reads a fresh presence snapshot for its local WebSockets. |

All instances in one environment need the same channel and key namespace settings. The Redis database number does not give Pub/Sub channels separate namespaces. Use `whiteboard.notices.redis-channel`, `whiteboard.presence.redis-channel`, and `whiteboard.presence.redis-namespace` to keep deployments distinct. [Durable publisher](../../backend/src/main/java/dev/whiteboard/board/RedisBoardNotices.java) · [Presence publisher](../../backend/src/main/java/dev/whiteboard/presence/RedisPresenceNotices.java) · [Redis Pub/Sub](https://redis.io/docs/latest/develop/pubsub/)

## Story 1 — Maya saves a stroke

```mermaid
sequenceDiagram
    participant A as App instance A
    participant P as PostgreSQL
    participant R as Redis
    participant B as App instance B
    participant L as Lee's browser
    rect rgb(255, 237, 213)
        A->>P: Append stroke and commit sequence 8
        P-->>A: Committed
    end
    rect rgb(254, 243, 199)
        A->>R: Publish committed board notice
        R-->>B: Forward the notice
    end
    rect rgb(243, 232, 255)
        B-->>L: SSE prompts catch-up
        L->>B: Read committed events after version 7
        B->>P: Read ordered events
        B-->>L: Apply sequence 8
    end
```

Spring publishes through `CommittedBoardEvents` after commit. If `PUBLISH` fails, Maya's committed stroke is still in PostgreSQL. Lee's periodic catch-up or SSE reconnect can recover it from version 7. Redis carries a message derived from the committed event. The board's sequence and event live in PostgreSQL. [Commit listener](../../backend/src/main/java/dev/whiteboard/board/CommittedBoardEvents.java) · [Durable catch-up ADR](../adr/0007-recover-from-the-board-event-log.md)

## Story 2 — Maya moves her cursor

```mermaid
sequenceDiagram
    participant A as App instance A
    participant R as Redis
    participant B as App instance B
    participant L as Lee's browser
    rect rgb(254, 243, 199)
        A->>R: Atomically update Maya's lease and cursor
        A->>R: Publish the board UUID
    end
    rect rgb(254, 226, 226)
        Note over R,B: A notification can be missed
    end
    rect rgb(243, 232, 255)
        B->>R: Reconcile after at most one healthy polling interval
        R-->>B: Current unexpired leases and positions
        B-->>L: Fresh authorized roster snapshot
    end
```

App B reads the latest state through the Redis lease script and checks membership in PostgreSQL before dispatch. A five-second reconciliation repairs a missed notification while the existing socket stays open. If Maya moved through several positions, Lee may see only the latest still-valid one. If Redis state becomes unavailable, the presence connection may close. The browser clears stale presence and reconnects with bounded backoff. Durable drawing still uses PostgreSQL and its catch-up flow. [Presence delivery](../../backend/src/main/java/dev/whiteboard/presence/PresenceFanout.java) · [Two-instance test](../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

## What's inside the presence keys?

Substitute the board UUID for `B` in the names below.

| Redis key | Type | Contents |
| --- | --- | --- |
| `whiteboard:local:presence:{B}:leases` | Hash | One JSON field per tab lease, plus an internal board rate. Lease fields track account and login ownership, the connection generation, the cursor counter, and the latest position and cursor deadline. |
| `whiteboard:local:presence:{B}:expiry` | Sorted set | A lease ID as member and its expiry time in epoch milliseconds as score. Use the score to find expired leases. |

The braces place the keys in the same Redis Cluster hash slot. The project exercises the Redis 7 configuration in Compose and Testcontainers. In this setup a Lua script checks ownership, generation, and update order and updates both keys atomically. It uses Redis time to set deadlines. An accepted heartbeat renews a 30-second lease. A cursor position has a separate five-second lifetime. With no live leases, the board keys disappear. [Lease script](../../backend/src/main/resources/redis/presence-leases.lua) · [Lease walkthrough](p08-m01-ephemeral-collaboration/redis-leases-and-takeover.md)

## Inspect a local demo

1. Start PostgreSQL, Redis, and the two app instances with the [local Redis setup](../../README.md#run-two-instances-with-redis-notices). Open the same board as Maya and Lee in separate browser profiles.
2. In a terminal, subscribe to the local demo channels. Move a cursor and save a stroke. Compare the board-ID-only presence message with the durable notice.

```sh
docker compose exec redis redis-cli SUBSCRIBE whiteboard:local:board-notices whiteboard:local:presence-notices
```

3. Open another terminal. Set `board_id` to the demo board from your workspace URL. Inspect the index, the key lifetime, and a bounded sample of the hash.

```sh
docker compose exec -T redis redis-cli --scan --pattern 'whiteboard:local:presence:*'
docker compose exec -T redis redis-cli ZRANGE "whiteboard:local:presence:{${board_id}}:expiry" 0 -1 WITHSCORES
docker compose exec -T redis redis-cli PTTL "whiteboard:local:presence:{${board_id}}:leases"
docker compose exec -T redis redis-cli HSCAN "whiteboard:local:presence:{${board_id}}:leases" 0 COUNT 5
```

4. Stop moving while leaving the board open. The pointer disappears while the lease continues. Close the tab and inspect the index again after the lease expires. The sample contains local login and lease identifiers. Use synthetic accounts when sharing terminal output.
5. Step through `reconcilesTheLatestCursorAcrossInstancesEvenWhenRedisCannotPublish` in IntelliJ. It denies `PUBLISH` in disposable Redis and verifies that an already-open socket recovers through the periodic snapshot.

## Keep these distinctions

- Pub/Sub tells app instances that something happened. A source of state lets a consumer discover what is true afterward.
- Durable collaboration needs ordered recovery of every committed drawing event. Live cursors need an authorized current snapshot.
- A Redis key TTL removes a whole key. The sorted-set scores let several leases under one board expire independently.
- A connection generation answers who owns a lease now. A cursor counter answers which sample wins within the lease.
