# Board API reference

The examples use `http://localhost:8080`. Start the app, configure the local accounts, and grant them membership on an existing board using the [README setup](../README.md#run-with-local-postgresql). Replace `<board-id>` with that board's UUID. The examples assume the editor saves the first stroke on an empty board.

## Use Swagger UI

1. Open [Swagger UI](http://localhost:8080/swagger-ui/index.html) with the backend running. Use **Authorize** to enter a configured board account's Basic credentials.
2. Run a board read with **Try it out**. For writes, copy `X-CSRF-TOKEN` from the read response headers into the write operation's header field. Stay in the same browser session so it sends the matching cookie. Copy the new token after a successful write or read the board again.
3. Use the [live updates command](#subscribe-to-live-updates) to watch SSE frames as they arrive.

The [generated OpenAPI JSON](http://localhost:8080/v3/api-docs) comes from the Spring controllers and their annotations. See the [delivery workflow](README.md) for how API changes are documented and verified.

## Authentication and permissions

Use HTTP Basic credentials on every request. An `EDITOR` can read, subscribe, save strokes, clear the live board, and fork. A `VIEWER` can read and subscribe. Roles are assigned per board.

For writes, get a token from a successful board read. Keep its session cookie and send it with the `X-CSRF-TOKEN` header and Basic credentials. Use the fresh token from a successful write or a later catch-up read in the same session. In the examples, `board.cookies` holds the session and `$CSRF_TOKEN` is the token value copied from the preceding response.

## Read a board

`GET /boards/{boardId}`

Omit `atSequence` to read the latest committed state. Supply a nonnegative integer to read through that sequence, inclusive. At version `0`, `strokes` is an empty array.

```sh
curl -i --user maya -c board.cookies \
  'http://localhost:8080/boards/<board-id>'
```

After the example stroke is saved, requesting the same URL with `?atSequence=1` returns `200 OK` with an `X-CSRF-TOKEN` header and this JSON body. Strokes are in sequence order.

```json
{
  "strokes": [{"points":[{"x":10,"y":10},{"x":10,"y":30}],"color":"#0000ff","width":4}],
  "role": "EDITOR",
  "headSequence": 1,
  "displayedSequence": 1,
  "clearSequences": [],
  "parentBoardId": null,
  "forkedAtSequence": null
}
```

- `role` is the authenticated caller's membership on this board, either `EDITOR` or `VIEWER`.
- `headSequence` is the latest committed sequence in the database view used for this read.
- `displayedSequence` is the version represented by `strokes`. A historical read can have a lower displayed sequence than the head. A latest read returns the same value for both.
- `clearSequences` lists committed clear versions through the head in ascending order. The returned strokes include only the strokes after the last clear at or before `displayedSequence`.
- `parentBoardId` and `forkedAtSequence` identify the immediate source board and inclusive cutoff for a fork. Both values are present together on live and historical reads when the caller can read the parent. Both are `null` for a root board or when the caller has access only to the child. A cutoff of `0` identifies a fork from an empty source version.

| Status | Condition |
| --- | --- |
| `400` | The board ID is malformed or `atSequence` is empty, negative, or outside the signed 64-bit integer format or range. |
| `401` | Basic credentials are missing or invalid. |
| `403` | The caller lacks membership on an existing board. |
| `404` | The board is unknown, or the requested sequence is above the head of a board the caller can read. |

## Save a stroke

`POST /boards/{boardId}/strokes`

Send JSON with a nonempty array of points, finite numeric `x` and `y` coordinates, a nonblank `color` string, and a finite positive `width`.

```sh
curl -i --user maya -b board.cookies -c board.cookies \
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
| `401` | Basic credentials are missing or invalid and the CSRF check passes. |
| `403` | The CSRF check fails, or the caller lacks the editor role on an existing board. |
| `404` | The board is unknown. |
| `409` | The same user and board already used this key for a different board action. |

## Clear the live board

`POST /boards/{boardId}/clear`

Send an authenticated editor request with CSRF and a new UUID `Idempotency-Key`. The request has an empty body. The server appends a `BoardCleared` event. All strokes sequenced before the clear disappear from the live board, and versions before it remain available in History. A stroke that commits after the clear remains visible.

```sh
curl -i --user maya -b board.cookies -c board.cookies -X POST \
  -H "X-CSRF-TOKEN: $CSRF_TOKEN" \
  -H 'Idempotency-Key: 550e8400-e29b-41d4-a716-446655440001' \
  'http://localhost:8080/boards/<board-id>/clear'
```

The response is `201 Created` with an `X-CSRF-TOKEN` header and the committed sequence, for example `{"sequence":2}`. Retry a lost response with a fresh CSRF token and the same key to receive the original sequence. The retry preserves strokes committed after that clear.

| Status | Condition |
| --- | --- |
| `400` | The board ID or key is invalid, or the key is missing. |
| `401` | Basic credentials are missing or invalid and the CSRF check passes. |
| `403` | The CSRF check fails, or the caller lacks the editor role on an existing board. |
| `404` | The board is unknown. |
| `409` | The same user and board already used this key for a different board action. |

## Fork a board

`POST /boards/{boardId}/forks`

Send `atSequence` as a nonnegative JSON integer. The child gets the parent's events through that sequence, inclusive, and starts at that sequence. Version `0` creates an empty child. The caller becomes the child's initial editor. Parent memberships aren't copied, and edits to the child leave the parent unchanged.

```sh
curl -i --user maya -b board.cookies -c board.cookies \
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
| `401` | Basic credentials are missing or invalid and the CSRF check passes. |
| `403` | The CSRF check fails, or the caller lacks the editor role on an existing board. |
| `404` | The board is unknown, or the requested sequence is above the head of a board the caller can fork. |

## Catch up on committed events

`GET /boards/{boardId}/catch-up?afterSequence=N`

Editors and viewers can read up to 100 events strictly after the required cursor `N`. Start at zero to read from the beginning. PostgreSQL supplies the committed head and the page from the same database view.

```sh
curl --user lee 'http://localhost:8080/boards/<board-id>/catch-up?afterSequence=0'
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

Events arrive in ascending sequence. Apply them in order and send the last successfully applied sequence as the next cursor. A request at the committed head returns `200` with that head and an empty `events` array. An SSE frame can prompt a catch-up read. A periodic check also recovers events when a final frame is missed and the stream stays open.

A successful catch-up read returns `X-CSRF-TOKEN` when the caller supplies an existing session cookie. A client can start a session and obtain its first token with a full board read.

| Status | Condition |
| --- | --- |
| `400` | The board ID is malformed, or the cursor is missing, malformed, negative, or outside the signed 64-bit integer range. |
| `401` | Basic credentials are missing or invalid. |
| `403` | The caller lacks membership on an existing board. |
| `404` | The board is unknown, or the cursor exceeds the head of an accessible board. |

## Subscribe to live updates

`GET /boards/{boardId}/events`

Open the stream before saving the example stroke to see both frames.

```sh
curl -i -N --user lee -H 'Accept: text/event-stream' \
  'http://localhost:8080/boards/<board-id>/events'
```

The response is `200 OK` with `Content-Type: text/event-stream`. The server sends `ready` once the subscription is registered. A committed stroke sends its JSON in a `StrokeAdded` frame. A committed clear sends `{}` in a `BoardCleared` frame. Both use the board sequence as the event ID.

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

The stream lasts up to five minutes. Local mode delivers notices committed on the connected instance. In Redis mode, the connected instance forwards notices for the board from all instances sharing the Redis channel. After reconnecting, the Java watcher and browser use the catch-up endpoint from their last applied cursor.

| Status | Condition |
| --- | --- |
| `400` | The board ID is malformed. |
| `401` | Basic credentials are missing or invalid. |
| `403` | The caller lacks membership on an existing board. |
| `404` | The board is unknown. |

The [board API integration tests](../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java) exercise the HTTP contract, including durable catch-up and fork lineage permissions.
