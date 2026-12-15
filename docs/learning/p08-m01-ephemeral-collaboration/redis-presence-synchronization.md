# Redis presence notifications and reconciliation

## Where this pattern fits

This is **state synchronization**. A snapshot describes the whole visible state at the time of a read. An invalidation tells a consumer that its previous copy may be stale. Reconciliation periodically compares the consumer's view with the current state source. The same pattern applies to live dashboards and online-device lists.

## Why one notice is insufficient

Maya moves through app instance A. Lee's WebSocket is open on B. Redis Pub/Sub can prompt B to refresh, but it provides at-most-once delivery. If B misses the only notice and waits for another, stale information can persist even when both connections look healthy. A periodic read resolves that case. [Redis Pub/Sub delivery semantics](https://redis.io/docs/latest/develop/pubsub/#delivery-semantics)

## State and notification path

```mermaid
flowchart LR
    M["Maya's tab"] -->|Latest cursor| A["App A"]
    A -->|Accepted lease update| S[("Redis lease state")]
    A -->|Board UUID| T["Redis presence channel"]
    T -->|Mark board for refresh| B["App B"]
    Q["Five-second reconciliation"] --> B
    B -->|Read latest leases| S
    B -->|Check current membership| P[("PostgreSQL")]
    B -->|Authorized snapshot| L["Lee's tab"]
    classDef client fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef service fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef redis fill:#fef3c7,stroke:#a16207,color:#713f12
    classDef durable fill:#ffedd5,stroke:#c2410c,color:#7c2d12
    classDef coordination fill:#f3e8ff,stroke:#7e22ce,color:#581c87
    class M,L client
    class A,B service
    class S,T redis
    class P durable
    class Q coordination
```

The default topic is `whiteboard:local:presence-notices`, configured by `whiteboard.presence.redis-channel`. A message contains a board UUID. After receiving it, an app with a local recipient reads Redis lease state and checks sender and recipient membership in one board-scoped PostgreSQL query. Public cursor IDs let a client match its own tab while resume lease IDs stay private. Each snapshot groups tabs under their accounts. [Channel configuration](../../../backend/src/main/java/dev/whiteboard/presence/PresenceDeliveryConfiguration.java) · [Snapshot delivery](../../../backend/src/main/java/dev/whiteboard/presence/PresenceFanout.java)

The listener's work ends after marking the board dirty. Writes to browsers run on a bounded worker pool. A slow socket can have one snapshot in flight and one pending. A fresh pending snapshot replaces the old one because it contains the complete roster and cursor state. The Redis script keeps the board's rate at 20 Hz for small boards and switches to 10 Hz at six tabs. At five it retains the existing rate, preventing one fluctuating tab from toggling the policy. [Rate and lease script](../../../backend/src/main/resources/redis/presence-leases.lua)

## What happens when a publish is denied

```mermaid
sequenceDiagram
    participant A as App A
    participant R as Redis
    participant B as App B
    participant L as Lee
    rect rgb(254, 243, 199)
        A->>R: Store Maya's latest position
        R-->>A: Update applied
    end
    rect rgb(254, 226, 226)
        A->>R: Publish board UUID
        R-->>A: PUBLISH denied
    end
    rect rgb(243, 232, 255)
        B->>R: Reconcile on the five-second clock
        R-->>B: Current leases and position
        B-->>L: Authorized snapshot on the same socket
    end
```

`RedisPresenceNotices` reports a publish failure and lets the Redis mutation stand. App B's reconciliation deadline is separate from the invalidation path. Redis also reports the time remaining until the next visible cursor expires, so B can refresh from Redis near that deadline even if the board is quiet. An expired position disappears from the snapshot while Maya's lease remains active. Intermediate positions can disappear between reads. PostgreSQL retains durable drawing history independently and presence updates leave the event count and board head alone. [Publisher](../../../backend/src/main/java/dev/whiteboard/presence/RedisPresenceNotices.java) · [Durable recovery guide](../reliability.md)

## Trade-offs and checks

Sending each change as a delta uses fewer bytes for larger rooms. The client then needs ordering, deletion, and recovery rules to apply deltas consistently. Periodic polling alone can remove the channel, but tighter polling intervals spend more work on idle boards. This implementation uses full snapshots and a capped number of leases per board. If Redis state or current membership cannot be read, the affected streams close so they can recover with fresh authorization and state.

The two-instance test denies `PUBLISH` through Redis ACLs and confirms the rejection. Lee receives Maya's newer cursor through B without opening another socket. A separate board's roster stays isolated. The test also removes Maya's membership while her disconnected lease is still in Redis and checks that Lee's roster omits her. [Integration test](../../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

- **Concept.** Why is a Redis Pub/Sub notification separate from stored lease state?
- **Scenario.** If Maya moves twice between polls and both notices are lost, which position can Lee see?
- **Interview.** When would you switch to deltas, and what recovery contract would the client need?
- **Practice.** Run `reconcilesTheLatestCursorAcrossInstancesEvenWhenRedisCannotPublish` in IntelliJ with JDK 21 and Docker. Break where the publisher catches a denied command and where instance B reads the roster. Compare what is retained in Redis with what traveled over the channel.

The transferable pattern is to use notifications to reduce wait time and give subscribers a separate path to recover current state.
