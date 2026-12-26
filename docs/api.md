# Board API reference

The examples use `http://localhost:8080`. Start the app, configure the local accounts, and grant them membership on an existing board using the [README setup](../README.md#run-with-local-postgresql). Replace `<board-id>` with that board's UUID. The examples assume the editor saves the first stroke on an empty board.

## Use Swagger UI

1. Open [Swagger UI](http://localhost:8080/swagger-ui/index.html) with the backend running. Sign in at `/login` on the same origin so the browser can send the access cookie.
2. Run a board read with **Try it out**. For writes, copy `X-CSRF-TOKEN` from the read response headers into the write operation's header field. Stay in the same browser session so it sends the matching cookie. Copy the new token after a successful write or read the board again.
3. Use the [live updates command](#subscribe-to-live-updates) to watch SSE frames as they arrive.

The [generated OpenAPI JSON](http://localhost:8080/v3/api-docs) comes from the Spring controllers and their annotations. See the [delivery workflow](README.md) for how API changes are documented and verified.

## Authentication and permissions

Board requests use the `WB_ACCESS` cookie. An owner or editor can read, subscribe, save strokes, clear the live board, and fork. A viewer can read and subscribe. Owners can also manage access and invitations. Roles are assigned per board.

| Method and route | Result |
| --- | --- |
| `GET /auth/csrf` | `204`, CSRF cookie and `X-CSRF-TOKEN` response header |
| `POST /auth/register` | `201` for a new username and password, `400` for a policy violation, `409` for a reserved or registered name |
| `POST /auth/login` | `204` and access and refresh cookies for valid credentials, `401` for rejected credentials |
| `GET /auth/me` | `200` and `{"username":"maya"}` for a valid session, `401` otherwise |
| `POST /auth/refresh` | `204` and a new pair, `401` for an expired, revoked, invalid, or reused refresh token |
| `POST /auth/logout` | `204`, revoke refresh for the current login and expire its authentication cookies |

All account and board POSTs require the CSRF cookie and matching header. Register and login take JSON with `username` and `password`. Refresh and logout use cookies and take an empty body. A copied access JWT can remain usable until its ten-minute expiry even after logout or refresh reuse. In the examples, `board.cookies` holds Maya's cookies and `lee.cookies` holds Lee's cookies, created with separate logins.

To sign in from curl, obtain the cookie and copy the `X-CSRF-TOKEN` response value into `CSRF_TOKEN`. Send your local login JSON on stdin. Use the same cookie jar for reads and writes.

```sh
curl -i -c board.cookies http://localhost:8080/auth/csrf
curl -i -b board.cookies -c board.cookies -H "X-CSRF-TOKEN: $CSRF_TOKEN" \
  -H 'Content-Type: application/json' --data @- http://localhost:8080/auth/login
```

For later writes, get the CSRF header from `/auth/csrf` or an authorized board read. Keep the matching cookie in the jar. Protect the jar like a password and remove it when finished.

## Manage boards and membership

| Method and route | Result |
| --- | --- |
| `GET /boards` | `200`, list only the caller's boards as `{boardId, name, role}` entries |
| `POST /boards` | `201`, create a board from `{"name":"Workshop notes"}` and return its summary and `Location` |
| `GET /boards/{boardId}/members` | Owner only. `200` with `{accountId, username, role}` entries |
| `PATCH /boards/{boardId}/members/{memberId}` | Owner only. Set the member's `role` to `EDITOR` or `VIEWER`. Returns `204` |
| `DELETE /boards/{boardId}/members/{memberId}` | Owner only. Remove the member and revoke outstanding username invites to that account for this board. Returns `204` |

Supply an authenticated access cookie. For POST, PATCH, and DELETE, send the CSRF cookie and matching header. Updating or removing the owner returns `409`. A caller lacking the owner role receives `403`. Invalid board names or roles return `400`, and missing boards or members return `404`.

## Invite someone to a board

| Method and route | Result |
| --- | --- |
| `GET /boards/{boardId}/invitations` | Owner only. `200` with pending `{invitationId, role, username, expiresAt}` entries. `username` is null for share links |
| `POST /boards/{boardId}/invitations` | Owner only. `201` with `{invitationId, code, expiresAt}`. The share code is returned at creation |
| `DELETE /boards/{boardId}/invitations/{inviteId}` | Owner only. Revoke a pending invitation. Returns `204` |
| `GET /boards/invitations` | `200` with the caller's addressed invitations as `{invitationId, boardId, boardName, role, expiresAt}` entries |
| `POST /boards/invitations/{inviteId}/accept` | Recipient only. `200` with `{boardId}` |
| `POST /boards/invitations/redeem` | Accept a share link with `{"code":"<share-code>"}`. `200` with `{boardId}` |

Create a username invitation with `{"kind":"USERNAME","username":"lee","role":"EDITOR"}` or a link with `{"kind":"LINK","role":"VIEWER"}`. A username invitation lasts seven days. A share link uses `/join#<share-code>` in the UI and lasts 24 hours. It can grant one new membership. Accepting with an existing membership keeps its role and leaves a valid share link available. An expired, revoked, or spent invite returns `404`, as does a username invitation addressed to someone else. All invitation mutations require CSRF.

## Read a board

`GET /boards/{boardId}`

Omit `atSequence` to read the latest committed state. Supply a nonnegative integer to read through that sequence, inclusive. At version `0`, `strokes` is an empty array.

```sh
curl -i -b board.cookies -c board.cookies \
  'http://localhost:8080/boards/<board-id>'
```

After the example stroke is saved, requesting the same URL with `?atSequence=1` returns `200 OK` with an `X-CSRF-TOKEN` header and this JSON body. Strokes are in sequence order.

```json
{
  "strokes": [{"points":[{"x":10,"y":10},{"x":10,"y":30}],"color":"#0000ff","width":4}],
  "shapes": [{"id":"legacy-1","kind":"STROKE","x":10,"y":10,
              "data":{"points":[{"x":10,"y":10},{"x":10,"y":30}],"color":"#0000ff","width":4}}],
  "name": "Workshop board",
  "role": "OWNER",
  "headSequence": 1,
  "displayedSequence": 1,
  "clearSequences": [],
  "parentBoardId": null,
  "forkedAtSequence": null
}
```

- `shapes` contains visible objects in painting order. Each has `id`, `kind`, world position `x` and `y`, and kind-specific `data`. A stroke position is the displayed position of its first point. Its `data` contains the original freehand geometry.
- `strokes` remains the compatible list of visible freehand strokes with moves applied to the points.
- `name` is the board's display name.
- `role` is the authenticated caller's membership on this board, one of `OWNER`, `EDITOR`, or `VIEWER`.
- `headSequence` is the latest committed sequence in the database view used for this read.
- `displayedSequence` is the version represented by `strokes`. A historical read can have a lower displayed sequence than the head. A latest read returns the same value for both.
- `clearSequences` lists committed clear versions through the head in ascending order. The returned strokes include only the strokes after the last clear at or before `displayedSequence`.
- `parentBoardId` and `forkedAtSequence` identify the immediate source board and inclusive cutoff for a fork. Both values are present together on live and historical reads when the caller can read the parent. Both are `null` for a root board or when the caller has access only to the child. A cutoff of `0` identifies a fork from an empty source version.

| Status | Condition |
| --- | --- |
| `400` | The board ID is malformed or `atSequence` is empty, negative, or outside the signed 64-bit integer format or range. |
| `401` | The access cookie is missing, expired, or invalid. |
| `403` | The caller lacks membership on an existing board. |
| `404` | The board is unknown, or the requested sequence is above the head of a board the caller can read. |

## Save a stroke

`POST /boards/{boardId}/strokes`

Send JSON with a nonempty array of points, finite numeric `x` and `y` coordinates, a nonblank `color` string, and a finite positive `width`.

```sh
curl -i -b board.cookies -c board.cookies \
  -H "X-CSRF-TOKEN: $CSRF_TOKEN" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000' \
  --data '{"points":[{"x":10,"y":10},{"x":10,"y":30}],"color":"#0000ff","width":4}' \
  'http://localhost:8080/boards/<board-id>/strokes'
```

The response is `201 Created` with an `X-CSRF-TOKEN` header and the committed board sequence.

```json
{"sequence":1}
```

`Idempotency-Key` is an optional UUID. Generate a new key for each intentional save. If the response is lost, get a fresh CSRF token and retry the same board, user, stroke, and key. The retry returns the original `201` and sequence with no additional stroke or live event.

| Status | Condition |
| --- | --- |
| `400` | The board ID, stroke body, or idempotency key is invalid. |
| `401` | The access cookie is missing, expired, or invalid and the CSRF check passes. |
| `403` | The CSRF check fails, or the caller lacks owner or editor access on an existing board. |
| `404` | The board is unknown. |
| `409` | The same user and board already used this key for a different board action. |

## Create or edit a drawable object

`POST /boards/{boardId}/shape-edits` requires owner or editor access, the CSRF cookie and header, and a UUID `Idempotency-Key`.

| Command | Required JSON fields |
| --- | --- |
| `ShapeCreated` | `type`, a new UUID `id`, `kind`, finite world `x` and `y`, and nonblank `color`. Use positive finite `width` and `height` for `RECTANGLE`, `ELLIPSE`, or `DIAMOND`, or nonblank `text` for `TEXT` |
| `ShapeMoved` | `type`, an active object's `id` from the board view, and finite absolute world `x` and `y` |
| `ShapeDeleted` | `type` and an active object's `id` |
| `ShapeFillChanged` | `type`, an active rectangle, ellipse, or diamond `id`, and boolean `filled` |
| `ShapeRotated` | `type`, an active rectangle, ellipse, or diamond `id`, and finite absolute clockwise `rotation` in degrees from 0 inclusive to 360 exclusive |

On geometric shape creation, send `"filled": false` for an outline. A diamond defaults to an outline. Legacy rectangle and ellipse commands that omit `filled` keep their solid appearance. Optional `outlineWidth` sets the positive, finite outline width in board units. Existing outlines default to 3 board units. Text supports internal line breaks and the existing limit of 1,000 characters. Fill and rotation are independent absolute updates ordered by board sequence. Rotation pivots around the shape center and preserves its world position. Both changes appear as named SSE notices and schema-2 catch-up events. The live view, History, snapshots, and forks include their effects. Undo and redo use the existing same-object conflict rule. A fill or rotation command against a non-geometric object returns `409`.

Creation uses the top-left of the shape's bounds as its world position. Move and delete also accept the `legacy-<sequence>` IDs of strokes. If two moves succeed, the last committed one sets the position. A move after deletion or clear returns `409` without advancing the head. Reusing an object ID or using an idempotency key for a different action also returns `409`. An accepted request and its same-key retry return `201` and `{"sequence":3}` with the original sequence. Missing or invalid input returns `400`, missing authentication returns `401`, missing write permission or CSRF returns `403`, and an unknown board returns `404`.

## Clear the live board

`POST /boards/{boardId}/clear`

Send an authenticated editor request with CSRF and a new UUID `Idempotency-Key`. The request has an empty body. The server appends a `BoardCleared` event. All strokes sequenced before the clear disappear from the live board, and versions before it remain available in History. A stroke that commits after the clear remains visible.

```sh
curl -i -b board.cookies -c board.cookies -X POST \
  -H "X-CSRF-TOKEN: $CSRF_TOKEN" \
  -H 'Idempotency-Key: 550e8400-e29b-41d4-a716-446655440001' \
  'http://localhost:8080/boards/<board-id>/clear'
```

The response is `201 Created` with an `X-CSRF-TOKEN` header and the committed sequence, for example `{"sequence":2}`. Retry a lost response with a fresh CSRF token and the same key to receive the original sequence. The retry preserves strokes committed after that clear.

| Status | Condition |
| --- | --- |
| `400` | The board ID or key is invalid, or the key is missing. |
| `401` | The access cookie is missing, expired, or invalid and the CSRF check passes. |
| `403` | The CSRF check fails, or the caller lacks owner or editor access on an existing board. |
| `404` | The board is unknown. |
| `409` | The same user and board already used this key for a different board action. |

## Fork a board

`POST /boards/{boardId}/forks`

Send `atSequence` as a nonnegative JSON integer. The child gets the parent's events through that sequence, inclusive, and starts at that sequence. Version `0` creates an empty child. The caller becomes the child's owner. Parent memberships aren't copied, and edits to the child leave the parent unchanged.

```sh
curl -i -b board.cookies -c board.cookies \
  -H "X-CSRF-TOKEN: $CSRF_TOKEN" -H 'Content-Type: application/json' \
  --data '{"atSequence":1}' \
  'http://localhost:8080/boards/<board-id>/forks'
```

The response is `201 Created` with `Location: /boards/2a79d24f-0203-4e76-8074-34f1bea0cf1a`, an `X-CSRF-TOKEN` header, and the new board ID.

```json
{"boardId":"2a79d24f-0203-4e76-8074-34f1bea0cf1a"}
```

A repeated fork request can create a second child, including when the first response was lost.

| Status | Condition |
| --- | --- |
| `400` | The board ID or request body is invalid, including a missing, negative, fractional, or out-of-range `atSequence`. |
| `401` | The access cookie is missing, expired, or invalid and the CSRF check passes. |
| `403` | The CSRF check fails, or the caller lacks owner or editor access on an existing board. |
| `404` | The board is unknown, or the requested sequence is above the head of a board the caller can fork. |

## Catch up on committed events

`GET /boards/{boardId}/catch-up?afterSequence=N`

Board members can read up to 100 events strictly after the required cursor `N`. Start at zero to read from the beginning. PostgreSQL supplies the committed head and the page from the same database view.

```sh
curl -b lee.cookies 'http://localhost:8080/boards/<board-id>/catch-up?afterSequence=0'
```

```json
{
  "headSequence": 2,
  "events": [
    {"sequence": 1, "type": "StrokeAdded", "payload": {"points": [{"x": 10, "y": 10}], "color": "#0000ff", "width": 4}},
    {"sequence": 2, "type": "BoardCleared", "payload": {}}
  ]
}
```

Events arrive in ascending sequence. Version 1 remains implicit for `StrokeAdded` and `BoardCleared`. Shape edits carry `"schemaVersion":2`. A create payload contains the stored object. Move carries its ID and absolute coordinates, and delete carries its ID. `ActionUndone` and `ActionRedone` carry `"schemaVersion":3` and the resulting drawing effect described below. Apply events in order and send the last successfully applied sequence as the next cursor. A request at the committed head returns `200` with that head and an empty `events` array. An SSE frame can prompt a catch-up read. A periodic check also recovers events when a final frame is missed and the stream stays open.

A successful catch-up read returns the current `X-BOARD-ROLE`, even for an empty event page. It also returns `X-CSRF-TOKEN` when the caller supplies an existing CSRF cookie. A client can obtain its first CSRF token with a full board read or the CSRF bootstrap endpoint.

| Status | Condition |
| --- | --- |
| `400` | The board ID is malformed, or the cursor is missing, malformed, negative, or outside the signed 64-bit integer range. |
| `401` | The access cookie is missing, expired, or invalid. |
| `403` | The caller lacks membership on an existing board. |
| `404` | The board is unknown, or the cursor exceeds the head of an accessible board. |

## Undo or redo a board action

`POST /boards/{boardId}/undo` and `POST /boards/{boardId}/redo` take no body. Owners and editors send the session cookie, CSRF token, and a UUID idempotency key.

```sh
curl -b maya.cookies -X POST -H "X-CSRF-TOKEN: $csrf" \
  -H "Idempotency-Key: $(uuidgen)" 'http://localhost:8080/boards/<board-id>/undo'
```

An accepted command returns `201` and `{"sequence":12}`. A retry with the same board, caller, key, and direction returns the same receipt. An unavailable action, a conflicting object edit, or key reuse for a different action returns `409`. A clear ends prior undo and redo history. A caller without write access receives `403`.

Catch-up and SSE publish the committed compensation under its event name. The payload contains `targetSequence` for the original action, `id` for its object, and `shape` for the resulting object. Apply a null `shape` as removal. Replace an existing object in its current slot. When inserting a restored object, insert before `beforeId` if present or append otherwise.

## Read board activity

`GET /boards/{boardId}/activity` returns up to 50 committed events, newest first, for any current board member. Pass `beforeSequence` from `nextBeforeSequence` to fetch older entries. A null cursor means the feed has reached the beginning.

```json
{
  "entries": [
    {"sequence":12,"type":"ActionUndone","actor":"maya","recordedAt":"2026-12-12T12:30:00Z",
     "inherited":false,"targetSequence":9}
  ],
  "nextBeforeSequence": null
}
```

The actor and timestamp can be null for legacy events. Inherited fork entries omit source-board attribution by returning null for both fields. Only compensations have a target sequence.

## Subscribe to live updates

`GET /boards/{boardId}/events`

Open the stream before saving the example stroke to see both frames.

```sh
curl -i -N -b lee.cookies -H 'Accept: text/event-stream' \
  'http://localhost:8080/boards/<board-id>/events'
```

The response is `200 OK` with `Content-Type: text/event-stream`. The server sends `ready` once the subscription is registered. A committed stroke sends its JSON in a `StrokeAdded` frame. A committed clear sends `{}` in a `BoardCleared` frame. Shape and compensation events use their type names and stored JSON payloads. All committed notices use the board sequence as the event ID.

```text
event:ready
data:connected

id:1
event:StrokeAdded
data:{"points":[{"x":10,"y":10},{"x":10,"y":30}],"color":"#0000ff","width":4}

id:2
event:BoardCleared
data:{}
```

The stream lasts up to five minutes and closes when an authorization check sees an expired access JWT or removed board membership. Authorization is checked before forwarding a notice and periodically while idle. Local mode delivers notices committed on the connected instance. In Redis mode, the connected instance forwards notices for the board from all instances sharing the Redis channel. After reconnecting, the Java watcher and browser use the catch-up endpoint from their last applied cursor.

| Status | Condition |
| --- | --- |
| `400` | The board ID is malformed. |
| `401` | The access cookie is missing, expired, or invalid. |
| `403` | The caller lacks membership on an existing board. |
| `404` | The board is unknown. |

The [board API integration tests](../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java) exercise the HTTP contract, including durable catch-up and fork lineage permissions.

## Open a presence WebSocket

With the `redis` Spring profile active, upgrade `GET /boards/{boardId}/presence` to a WebSocket. Use the workspace's origin and its `WB_ACCESS` cookie. The server verifies current board membership before upgrade. Owners, editors, and viewers can join presence.

Successful board reads include `X-BOARD-PRESENCE: true` in the Redis profile and `X-BOARD-PRESENCE: false` in PostgreSQL-only mode. The workspace opens its presence socket only when the board advertises support and a live view is displayed.

| HTTP status | Upgrade result |
| --- | --- |
| `101` | The socket opened. Send a join message to claim a lease. |
| `400` | The board ID is malformed. |
| `401` | The access cookie is missing, expired, or invalid. |
| `403` | The origin is absent or different from the workspace origin, or the caller lacks membership. |
| `404` | The board is unknown, or the presence route is disabled in PostgreSQL-only mode. |
| `503` | The server could not verify board membership. |

The text protocol covers the lease lifecycle, cursor messages, and roster snapshots.

| Client message | Server behavior |
| --- | --- |
| `{"type":"join"}` | Creates a tab lease and replies with `{"type":"joined","leaseId":"<uuid>","cursorId":"<uuid>"}`. Send join within five seconds of opening. |
| `{"type":"join","leaseId":"<uuid>"}` | Resumes an unexpired lease for the same board, account, and login session. The reply contains the same lease and cursor IDs. |
| `{"type":"heartbeat"}` | Renews the current lease and replies with `{"type":"heartbeat"}`. Send every ten seconds. Extra heartbeats within one second of an accepted attempt are ignored. |
| `{"type":"cursor","counter":1,"position":{"x":40,"y":60}}` | Queues the latest cursor in world coordinates. Use finite coordinates and strictly increasing positive safe-integer counters across reconnects. |
| `{"type":"cursor","counter":2,"position":null}` | Queues an ordered cursor clear, for example on pointer exit. |
| `{"type":"leave"}` | Releases a lease owned by the current socket and closes normally with code `1000`. |

A plain socket close leaves the lease eligible for reconnect until its 30-second deadline. Keep the lease ID in tab memory. If a join fails, the server sends `{"type":"error","code":"capacity"}` or `{"type":"error","code":"lease-unavailable"}` and closes with `1008`. A client receiving `lease-unavailable` can reconnect and ask for a fresh lease. The server also closes with `1008` when it sees expired authentication or removed membership, and with `1011` when Redis or PostgreSQL is unavailable during a lease operation.

After `joined`, the server sends complete snapshots of the currently authorized board roster. A snapshot replaces the previous state. Use the cursor ID in `joined` to hide the local tab's cursor. Only the tab that owns the lease receives its private lease ID.

```json
{
  "type": "snapshot",
  "cursorHz": 20,
  "members": [
    {
      "accountId": "<uuid>",
      "username": "maya",
      "tabs": [{"cursorId": "<uuid>", "cursor": {"x": 40, "y": 60}}]
    }
  ]
}
```

An absent or expired position is represented by a null cursor. A position expires after five seconds and can disappear while its tab remains in the roster. Keep only the latest unsent position and pace cursor messages using `cursorHz`. The service coalesces samples, so a move can be skipped when a newer sample supersedes it. Redis notifications prompt fast snapshots. An open socket also reconciles every five seconds and gets current state if a notification was missed. Under a transient Redis or authorization failure the affected socket closes, and a fresh connection receives a new complete snapshot once services recover. [WebSocket integration tests](../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

## Drawing write budget responses

When `whiteboard.limits.enabled=true`, `POST /boards/{boardId}/strokes`, `/clear`, `/shape-edits`, `/undo`, and `/redo` share per-account and per-board token budgets. An exhausted budget returns HTTP `429` with a positive integer `Retry-After` header in seconds. Wait at least that long, obtain a fresh CSRF token if needed, and retry the same intended action with its original key and payload. Another writer may spend available tokens before the retry; the delay is guidance, not a reservation.

Authorization and existing-key lookup happen before admission. A matching committed retry returns its original `201` receipt without spending tokens; a conflicting key still returns `409`. Rejection, invalid edits, and transaction rollback consume no sequence or budget. A revoked viewer cannot use a prior key to bypass authorization. Reads, catch-up, forks, board management, and authentication are outside this first budget policy. Redis notification failure does not undo an accepted save or disable these PostgreSQL-backed limits. [Configuration](../README.md#configure-durable-drawing-write-budgets) · [Decision](adr/0015-limit-new-drawing-events-in-postgresql.md)

## Operator metrics endpoint

With the `observability` profile, `GET http://127.0.0.1:9091/actuator/prometheus` serves Prometheus metrics on a separate management port. It is excluded from the board API and is intended for local operator scraping. The application port does not serve this endpoint in that profile. [Setup, privacy boundaries, and dashboard exercise](../README.md#inspect-operational-metrics-locally)
