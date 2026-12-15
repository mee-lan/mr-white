# Redis leases and connection takeover

## Where leases fit

A **lease** grants temporary ownership or participation in a distributed system. Its owner renews it while active. A **heartbeat** is one way to provide that evidence. A **connection generation** fences off a previous holder when the lease moves to a new connection. A **cursor counter** orders position changes within the lease. These mechanisms also arise in worker coordination and device check-ins.

## Why timestamps alone are insufficient

Maya opens a board in two tabs. Lee should see Maya as one collaborator, but both tabs need separate lifetimes. A single record per account lets one tab overwrite or remove the other. An entry without expiry can also survive a crash indefinitely.

Now let Maya's first tab reconnect via a different server. The old server may have a cursor move or close queued. A deadline alone tells it the lease is still active. The generation tells it that the new connection owns it. A per-lease cursor counter handles reordered updates from the current connection, including a clear that must win over an older move.

## How the shared state works

A Redis **hash** maps fields to values under one key. Here each field is a lease ID and each value is its JSON record. A **sorted set** associates each unique member with a numeric score. Using epoch milliseconds as the score lets Redis find expired leases by score range without scanning unrelated boards. The Redis script uses the server's clock so both app instances compare against the same time.

Redis executes a script without interleaving commands from another client. This lets it check a generation, change a record, and refresh its deadline in the same transition. A successful check in Java followed by a separate Redis write would leave a window for another app instance to take over in between. Keep scripts short because other Redis work waits while a script runs. Script execution provides isolation from other commands. Arrange validation before state changes because Redis does not roll back earlier changes if a later command in the script fails. [Redis scripting](https://redis.io/docs/latest/develop/programmability/eval-intro/)

## Where it lives in Whiteboard

The storage adapter is a Spring component in the Redis profile. It receives board, account, and login identities from the presence WebSocket handler. Account and membership records live in PostgreSQL. The lease adapter owns the ephemeral state transitions, and the WebSocket layer checks browser authentication and authorization. [WebSocket authorization](websocket-board-authorization.md)

```mermaid
flowchart LR
    A["App instance A"] -->|Redis commands| S["Atomic lease script"]
    B["App instance B"] -->|Redis commands| S
    S -->|Records| H["Redis hash"]
    S -->|Deadlines| Z["Redis sorted set"]
    classDef backend fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef coordination fill:#f3e8ff,stroke:#7e22ce,color:#581c87
    classDef redis fill:#fef3c7,stroke:#a16207,color:#713f12
    class A,B backend
    class S coordination
    class H,Z redis
```

For a board with ID `B`, the keys are `whiteboard:local:presence:{B}:leases` and `whiteboard:local:presence:{B}:expiry`. The `{B}` hash tag places the pair in the same Redis Cluster slot. The default namespace is configurable through `whiteboard.presence.redis-namespace`. The app receives a random tab lease ID at join and a numeric connection generation. The lease has a 30-second expiry. A cursor position has its own five-second deadline, so Maya can stay present while her pointer disappears.

## Follow a takeover in the code

```mermaid
sequenceDiagram
    participant A as App instance A
    participant B as App instance B
    participant R as Redis
    rect rgb(254, 243, 199)
        A->>R: Join and publish move 10 under generation 1
        B->>R: Resume the same lease
        R-->>B: Generation 2
        B->>R: Clear cursor with counter 12
    end
    rect rgb(254, 226, 226)
        A->>R: Delayed move 13 and leave from generation 1
        R-->>A: STALE_CONNECTION for both
        B->>R: Move 11 from generation 2
        R-->>B: STALE_CURSOR
    end
    rect rgb(220, 252, 231)
        B->>R: Heartbeat and read snapshot
        R-->>B: Maya is present with no visible cursor
    end
```

1. `RedisPresenceLeases.join` creates the ID and calls the script with two board keys. The script prunes expired leases, enforces the account and board limits, sets generation `1`, and records the deadline.
2. `resume` verifies the account and login session and increments the generation inside Redis. Two app instances can use the same store without sharing process memory.
3. `updateCursor` checks generation before checking the counter. As a result, even counter `13` on the old connection loses to generation `2`. The script compares canonical decimal strings so Lua's numeric representation cannot blur two large counters together.

```lua
if lease.generation ~= tonumber(ARGV[5]) then
    return 'STALE_CONNECTION'
end
```

4. A successful clear advances the counter and removes the cursor. A heartbeat renews only the lease. The snapshot includes lease ID, account ID, and an unexpired position when one exists. Connection ownership data stays in the store.

[Java adapter](../../../backend/src/main/java/dev/whiteboard/presence/RedisPresenceLeases.java) · [Redis script](../../../backend/src/main/resources/redis/presence-leases.lua)

## Failures, limits, and alternatives

| Situation | Outcome |
| --- | --- |
| A socket disappears without leaving | The deadline eventually removes its entry. A snapshot read prunes expired leases and hides expired positions. |
| A prior socket tries to clear or leave after takeover | Its generation fails before the mutation. |
| Redis loses one key of the pair | The next operation discards the remaining half so a record without a known deadline cannot appear in a snapshot. A tab whose lease was lost can join again. |
| Two clients compete for the fourth lease for an account | Redis serializes the admission checks. At most one wins the final slot. |

Individual Redis keys can expire independently, which fits small records, but a board roster still needs a way to enumerate them and handle stale index entries. Native expiry on individual hash fields would require an explicit Redis 7.4 minimum. The chosen hash and sorted set work with the project's Redis 7 baseline. The present limits of four leases per account and 32 per board bound the script's scans. Larger rooms could use a per-account index and a bounded scan strategy after measurement. [Redis hash field expiry](https://redis.io/docs/latest/commands/hexpire/)

## Knowledge check

- **Concept.** Why does a newer cursor counter fail on an older generation? Explain which value controls ownership and which controls update order.
- **Scenario.** Maya closes one of two tabs while Lee is watching. Which records should vanish, and what lets Lee still see Maya?
- **Interview.** How would you implement a lease if a datastore offered compare-and-set on a single record but lacked a sorted set? Explain how you'd find abandoned records and what that changes for room size.
- **Practice.** Run `RedisPresenceLeasesTest` from IntelliJ with JDK 21 and Docker. Break just before the stale move assertion in the takeover test and inspect the original and resumed generations. To repeat on the command line, run `./backend/mvnw -f backend/pom.xml -B -Dtest=RedisPresenceLeasesTest test`. [Integration test](../../../backend/src/test/java/dev/whiteboard/presence/RedisPresenceLeasesTest.java)

The transferable pattern is to give short-lived participation its own identity, atomically verify current ownership before mutation, and use an explicit ordering rule for updates that can arrive late.
