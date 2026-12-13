# ADR 0014 — Separate ephemeral presence from durable collaboration

**Status** — Accepted by the owner on 13 December 2026 for P08-M01.

## Transport and participation

Use a board-scoped WebSocket for presence, heartbeats, and cursor messages. The initial design uses a small JSON protocol on Spring's WebSocket API. HTTP continues to carry durable commands and reads. SSE continues to carry committed notices and PostgreSQL catch-up repairs missed durable delivery. WebSocket removes a separate HTTP request per cursor sample and gives presence its own delivery path. Two persistent connections per live tab, WebSocket origin validation, and reconnect handling are the cost. Shared SSE would reduce connection count and couple both traffic types to one downstream connection. [Durable delivery](0003-http-and-sse-delivery.md) · [Durable recovery](0007-recover-from-the-board-event-log.md)

Current owners, editors, and viewers can see and share live cursors. Entering History pauses that tab's participation and hides the live presence UI while durable catch-up continues. Returning Live joins again. A fork has independent presence under its own board ID. Presence writes never append an event or advance a durable sequence.

## Identity, ordering, and expiry

Issue an opaque lease ID per live workspace tab, bound to the board, authenticated account, and login session. Group leases by account in the roster and retain a separate cursor per lease. A tab hides its own cursor. Resume an unexpired lease across instances using the ID kept in tab memory. A new connection takes over by changing the lease's connection generation. Old connections cannot update or clean up that lease. An explicit leave ends the lease when received. A reload or expired lease gets a new ID. A lease abandoned during a reload can remain until expiry.

Store records in an environment-scoped Redis hash per board with a sorted set of lease expiry deadlines. Use Redis time and short, bounded atomic scripts to check ownership and connection generation, apply updates, and maintain the index. Require a strictly increasing per-lease cursor counter for both positions and clears. Heartbeats renew the lease without replacing the cursor or advancing its counter. Prune expired entries and expire idle board keys. Redis key-per-lease storage still needs a board index, and native hash-field expiry would require an explicit Redis 7.4 minimum.

The starting limits are a heartbeat every 10 seconds, 30-second leases, five-second cursor expiry, four leases per account per board, and 32 leases per board. Pointer exit and touch end clear the cursor. Accepted cursor activity can renew the lease. Small boards start at 20 updates per second per lease. Switch to 10 at six live tabs and return to 20 at four, keeping the current mode between thresholds. Use the board's rate for both sending and movement delivery, with bounded server enforcement and latest-position coalescing. Control messages remain bounded. Participation limits preserve access to the drawing workspace.

## Authorization and revocation

Validate the allowed origin, access cookie, and board membership at the handshake. Bind the socket to the authenticated account and board. Check the active JWT and current PostgreSQL membership for presence participation. Before delivering a coalesced snapshot, check senders and recipients using a board-level membership query. A check begun after removal commits must filter or deny the removed member. An already authorized frame can be in flight. Close revoked or expired sockets and check idle sockets periodically, with five seconds as the starting interval. Pause delivery if membership cannot be verified.

Use best-effort lease cleanup after removal. If the server misses removal and the same account is re-invited before the old lease expires, the lease may briefly reappear once the account is authorized again. This policy uses existing membership identity and avoids adding a durable identifier for each grant. A demotion to viewer retains presence access. [Login and JWT policy](0009-persist-accounts-and-rotate-browser-sessions.md) · [Board membership](0010-own-boards-and-redeem-invitations.md)

## Fan-out, recovery, and isolation

Use a separate, environment-scoped Redis Pub/Sub topic for board invalidations. Coalesce notifications on each serving instance and deliver complete authorized snapshots. Send a fresh snapshot on open and reconcile from Redis every five seconds even if a notification was missed. A new socket's first snapshot replaces the old view. Current unexpired state is recoverable and intermediate positions can be skipped. Full snapshots repeat some data, but avoid per-delta merge and gap handling. The board limit bounds their size.

Use one serialized send in progress and one replaceable pending snapshot per socket. Give presence its own bounded dispatch workers and enforce a send deadline that releases stalled sockets. Redis callbacks can schedule delivery without waiting for browser I/O. A disconnected browser recovers with a fresh snapshot. [Committed notice fan-out](0008-publish-committed-board-notices-with-redis.md)

If Redis state reads fail, clear stale presence, show temporary unavailability, and retry with capped backoff and jitter. Once Redis recovers, get a fresh snapshot and resume a valid lease or join again. If only notifications fail, periodic snapshots can repair the view while Redis state remains readable. The PostgreSQL-only profile disables presence. Durable reads, writes, and catch-up remain available when PostgreSQL is healthy.

[Milestone and verification](../phases/08-presence-and-cursors.md#p08-m01)
