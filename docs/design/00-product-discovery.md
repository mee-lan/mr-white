# Milestone 00 — Product Discovery

**Time-Travel Whiteboard · 3 December 2026 · Reviewed in ChatGPT**

This report uses the Milestone 00 brief as its acceptance criteria. The API baseline is local `main` at `e5b33cd` (PR #9), read alongside the working branch `docs/build-in-public` at `0f50920` and its Phase 5 notes. The working branch predates the merged idempotent save code. The backend retrospective covers merges through PR #8. [Project brief](../project-brief.md) · [Delivery plan](../delivery-plan.md) · [Backend retrospective](../devlog/backend-milestone-retrospective.md) · [Phase 5 requirements](../phase-5/requirements.md)

## 1. Product purpose and scope

Two collaborators need to preserve ideas as a shared whiteboard changes. They can draw together, see exactly what was on the board at an earlier version, and continue from that version on a separate board. A viewer can follow the live board and inspect earlier versions. The first browser demo should make it obvious which board and version are on screen and whether the user can draw there. The broader portfolio release also demonstrates server-side replay performance and recovery across instances. [Project brief](../project-brief.md) · [Phase 5 plan](../phase-5/plan.md)

## 2. Implemented and planned features

| Status | Capability | Evidence or next checkpoint |
| --- | --- | --- |
| Implemented on `main` | Java 21 and Spring Boot API, Maven and CI, PostgreSQL with Flyway, local Compose setup. | Foundation and database startup merged in PRs #1–#2. [README](../../README.md) |
| Implemented on `main` | Save and reload freehand strokes with their points, color and width. PostgreSQL stores ordered `StrokeAdded` events. Concurrent accepted saves get consecutive per-board sequences. A rolled-back append leaves its sequence available. | PRs #3 and #8. [Backend retrospective](../devlog/backend-milestone-retrospective.md) |
| Implemented on `main` | Preconfigured Basic-auth accounts, board-level editor and viewer membership, authorization on reads and writes, and CSRF protection on writes. | PR #4. [Board security](../../backend/src/main/java/dev/whiteboard/security/BoardSecurity.java) |
| Implemented on `main` | Single-instance server-sent events (SSE) notify board members of committed strokes. Historical reads reconstruct an inclusive version. An editor can create a separate fork from that version. | PRs #5–#7. [Backend retrospective](../devlog/backend-milestone-retrospective.md) |
| Implemented on `main` | Keyed stroke retries return the original sequence and emit no second notice. A key reused with a different payload returns `409`. | PR #9, merged after the current branch diverged. [Phase 5 baseline](../phase-5/requirements.md#baseline--concurrent-writes-and-retries) |
| Planned for Phase 5 | Snapshot-backed replay with the same visible result as full replay, followed by frontend design and a single-instance browser build. | Snapshot implementation awaits owner approval. Product discovery supplies the input for the later design review. [Phase 5 plan](../phase-5/plan.md#checkpoints-in-order) |
| Planned for later Phase 5 | Durable catch-up, periodic detection of missed updates, Redis fan-out across instances, a Java failover harness, and measured replay and recovery results. Browser catch-up follows verification of the protocol. | [Phase 5 requirements](../phase-5/requirements.md) |
| Planned for Phase 6 | Staging, versioned release, health and metrics review, smoke tests and rollback rehearsal. | [Delivery plan](../delivery-plan.md) |

## 3. Roles and permissions

| Role or access state | Latest and historical reads | Live stream | Save a stroke | Fork |
| --- | --- | --- | --- | --- |
| Board editor (`EDITOR`) | Allowed | Allowed | Allowed by API. Offer drawing in live mode. | Allowed. Offer the action from the selected historical version. |
| Board viewer (`VIEWER`) | Allowed | Allowed | Denied | Denied |
| Signed-in nonmember | Denied for an existing board | Denied | Denied | Denied |
| Unauthenticated visitor | Basic-auth challenge | Basic-auth challenge | Authentication and CSRF required | Authentication and CSRF required |

Roles are assigned per board in PostgreSQL. Maya and Lee are preconfigured demo accounts when their passwords are set. The local walkthrough assigns Maya editor and Lee viewer on its fixture board. A fork initially grants only its creator editor access. Membership on the source gives no automatic access to the child. The API checks permissions independently of the interface. [Local setup](../../README.md#run-with-local-postgresql) · [Board security](../../backend/src/main/java/dev/whiteboard/security/BoardSecurity.java) · [Fork store](../../backend/src/main/java/dev/whiteboard/board/BoardForkStore.java)

## 4. Required screens and dialogs

| Surface | Content and actions |
| --- | --- |
| Board workspace | One canvas-first layout. Show board identity, current view mode, permission and connection status, freehand drawing for a live editor, history controls, and contextual save feedback. Live editor, live viewer, and historical view are variants of this workspace. |
| Fork confirmation dialog | Identify the source board and selected version, explain that the child opens separately from the source history, and offer confirm and cancel. Include in-progress and failed outcomes. |
| Fork workspace | Reuse the workspace with the child identity, inherited strokes, and source board/version when available. Draw on the child and continue through its own history. |
| Board entry and access feedback | Enter via a known board link in the demo. Use the existing Basic-auth challenge. Design loading, unavailable, missing-board, and access-denied views within the board entry flow. A branded sign-in screen would require a separate authentication decision. |

Use the board UUID as a functional identifier when only the existing contract is available. Any friendly board label in a wireframe is fixture text. [Phase 5 UI design plan](../phase-5/ui-design-plan.md) · [Board read contract](../../backend/src/main/java/dev/whiteboard/board/BoardController.java)

## 5. Primary user journeys

1. **Draw, share, reload.** Maya and Lee open the same prepared board in separate authenticated browser sessions. Maya draws a blue L. The workspace distinguishes the pending stroke from saved work. Lee sees it live and can reload to see the saved result. Repeat with two editor sessions for the original collaboration requirement.
2. **Inspect history and return to live.** Start with the blue L at version `1` and a red line at `2`. Maya selects `2`, then another editor adds a green circle at `3`. The historical canvas keeps the first two strokes. The latest version indicator can advance when the head is known. **Return to live** shows all three strokes and restores the editor’s drawing controls. Version `0` shows the board before any strokes.
3. **Continue an earlier idea.** From version `2`, Maya reviews and confirms the fork. The child opens with the blue L and red line. Maya can add a new stroke at version `3` of the child. The parent’s version `3` still contains its own green circle. Board identity matters because both versions are numbered `3`.
4. **Follow as a viewer.** Lee sees the same live updates and can select history and return to live. Read-only status stays visible through both modes. The backend denies direct attempts to save or fork. Lee would need a separate grant to open Maya’s child.
5. **Recover from an interruption.** Keep the last rendered view when the stream drops. Show that live updates may be stale. A confirmed refresh can restore the current board in the initial demo. The later catch-up journey restores missing events from the last applied sequence. If a stroke save lost its reply, retry represents the same intended stroke.

[MVP requirements](../project-brief.md#what-to-demonstrate) · [Browser walkthrough](../phase-5/plan.md#single-instance-browser-walkthrough) · [Phase 5 concepts](../phase-5/concepts.md)

## 6. Loading, empty, error, offline and permission states

Design view mode, edit permission, connection status and action progress so they can be read together. A viewer can be in history while reconnecting. An editor can have an unconfirmed save during a stream interruption.

| State | Recommended UI behavior |
| --- | --- |
| First load or opening a fork | Show loading feedback with the target board identity when available. Enable drawing only after the workspace and editing permission are known. |
| Changing historical version | Keep the last rendered canvas, identify which version it shows, and mark the new selection as loading. Only the latest requested version can replace the display if responses arrive out of order. |
| Empty live board or version `0` | Invite a live editor to draw. Tell a live viewer the board has no strokes yet. Label the historical state **Version 0** and keep **Return to live** available. |
| Saving, rejected save, or unknown save result | Show pending strokes separately from confirmed strokes. Use distinct feedback for a rejected request and a lost response that may already have committed. Offer a same-save retry for uncertain results. On `409`, show a conflict and keep the intended drawing available for review. |
| Board load or history failure | Offer retry for transient failures. If a requested version is unavailable, preserve the last rendered view with its correct label and offer a return to latest. An unknown board gets a missing-board state. |
| Fork pending, failure, or unknown result | Keep the chosen cutoff visible and prevent duplicate submissions while the request is pending. Preserve the historical view on failure. For an uncertain outcome, explain that a child may already exist. The current contract cannot safely retry fork creation after a lost response. |
| Stream disconnected, offline, or reconnecting | Retain the last rendered board and indicate possible staleness. Treat loss of SSE separately from loss of write connectivity. **Proposal for the first browser slice** — pause new submissions when the write API is unreachable, retain any in-flight stroke for recovery, and show the result of a fresh read before indicating the workspace is current. |
| Credentials or permission problem | For a `401` on read, offer the Basic-auth entry path. For a denied read, show an access state without rendering board data. On a write `403`, distinguish role denial from a possible stale CSRF token by confirming authorization and refreshing the token where appropriate. |

[UI state plan](../phase-5/ui-design-plan.md) · [Board controller](../../backend/src/main/java/dev/whiteboard/board/BoardController.java) · [Fork controller](../../backend/src/main/java/dev/whiteboard/board/BoardForkController.java)

## 7. Existing frontend implementation

The working tree and local `main` contain a Spring Boot API, SQL migrations, integration tests, and a CLI walkthrough. There is no browser app, HTML or CSS workspace, JavaScript package, canvas renderer, or frontend test suite in either tree. React is a recorded preference for the implementation discussion. The browser stack, rendering approach, hosting and test tools remain open. [README](../../README.md) · [Phase 5 plan](../phase-5/plan.md#decisions-for-the-frontend-session)

## 8. API contracts and UI implications

| Contract on `main` | Design or integration implication |
| --- | --- |
| `GET /boards/{boardId}` returns ordered `{strokes}`. Optional `atSequence` is an inclusive, nonnegative integer. `0` yields an empty history. Invalid input gives `400`. An unknown board or a cutoff above the head gives `404`. A signed-in nonmember gets `403` for an existing board. | Keep live and historical mode distinct. The response exposes neither the role nor an explicit committed head or cursor. It also lacks a title and lineage. A selected cutoff is not the latest head. [Board controller](../../backend/src/main/java/dev/whiteboard/board/BoardController.java) |
| `POST /boards/{boardId}/strokes` takes `{points:[{x,y}],color,width}` and returns `201` with `{sequence}`. Coordinates must be finite, points nonempty, color nonblank, and width finite and positive. On `main`, the optional UUID `Idempotency-Key` identifies a save for a given board and user. | Render in committed sequence order. Reconcile an HTTP acknowledgement with the SSE event for the same sequence. Hold the original payload and key for retries, and refresh CSRF after an uncertain response. Define a shared point coordinate and width convention before implementing responsive rendering. [Board controller](../../backend/src/main/java/dev/whiteboard/board/BoardController.java) · [Merged retry requirements](../phase-5/requirements.md#baseline--concurrent-writes-and-retries) |
| Protected board endpoints use Basic auth. A successful board read supplies `X-CSRF-TOKEN`. Writes need credentials, the session cookie and current token. Successful writes return a token for subsequent requests. | Verify the browser hosting and credential flow early, including cookies, token renewal, concurrent write handling and the SSE connection. Browser write errors can involve CSRF as well as membership. [README](../../README.md#run-with-local-postgresql) · [Board security](../../backend/src/main/java/dev/whiteboard/security/BoardSecurity.java) |
| `GET /boards/{boardId}/events` sends `ready` and then named `StrokeAdded` messages with the board sequence as event ID and the stroke as JSON. It delivers after commit on one instance and times out after up to five minutes. The current endpoint has no replay or resume contract. | `ready` means connected. A separate check is needed to establish freshness. Handle the initial load and subscription race, duplicates, gaps and stream expiry. Never let live events move the historical canvas to a different version. [Subscription controller](../../backend/src/main/java/dev/whiteboard/board/BoardUpdatesController.java) · [SSE implementation](../../backend/src/main/java/dev/whiteboard/board/BoardStrokeUpdates.java) |
| `POST /boards/{boardId}/forks` takes `{atSequence}` and returns `201`, the child `boardId`, and an API `Location`. The backend copies events through the cutoff and saves the source and cutoff. The request has no idempotency key. | Switch to the child identity on success. The frontend can show lineage immediately using its confirmation context. A refreshed or directly opened child needs a contract to retrieve lineage. Treat the `Location` as an API address when planning application routing. [Fork controller](../../backend/src/main/java/dev/whiteboard/board/BoardForkController.java) · [Fork store](../../backend/src/main/java/dev/whiteboard/board/BoardForkStore.java) |
| Planned `GET /boards/{boardId}/catch-up?afterSequence=N` returns a committed head and up to 100 ordered events per page. The planned protocol uses `ready`, notices and periodic checks as triggers. Snapshots are planned to preserve the board read response. | Separate the version being viewed, the latest known committed head and the last contiguous event the live client has applied. Expose reconnect feedback. Snapshot and Redis decisions belong to the backend and require no additional workspace screens. [Phase 5 requirements](../phase-5/requirements.md) |

### Decisions for the owner before browser implementation

| Option for role, initial state and version | Benefit and cost |
| --- | --- |
| **Proposal A, recommended for owner review.** Agree on server-provided board metadata and pair the latest board state with its committed sequence in a consistent response. Confirm role from the server and include lineage if it must survive refresh. | Supports the single-instance browser checkpoint before durable catch-up. Requires an approved API change and a verified strategy for reconciling the initial read with SSE. |
| **Proposal B.** Use fixture-provided role and lineage during wireframing and a controlled local demo. | Gives design review realistic editor and viewer flows immediately. A latest stroke count happens to equal the head in the current stroke-only history, but relying on it would make the demo depend on an undocumented response property. The server still authorizes actions. |
| **Proposal C.** Initialize the live cursor from the planned catch-up endpoint and obtain role and lineage separately. | Provides an ordered event path for initial load and recovery. Requires the later endpoint or a checkpoint reorder and can require several pages on a larger history. |

Proposal A fits the current sequence of checkpoints. If the owner schedules durable catch-up before the browser build, revisit Proposal C. The owner also needs to choose the demo hosting and authentication approach, the first reconnect behavior, and what the UI should do when a fork may have succeeded without a reply. [Frontend decisions](../phase-5/plan.md#decisions-for-the-frontend-session)

## 9. Recommended minimum viable frontend

- Open a prepared board by link in two authenticated sessions on one Spring Boot instance. Use one reusable workspace for an editor, viewer and fork, plus the fork confirmation and entry/access states. Include one freehand drawing tool. Choosing a default color and width is sufficient for the first slice.
- Support saving, following committed updates, reloading, moving one version at a time between `0` and the known head, returning live, and opening an independent fork. Provide visible save, permission and connection feedback. Represent durable reconnect as a later capability in the prototype annotations.
- Use the Phase 5 fixture at desktop and narrow sizes (`1440 × 900` and `390 × 844` review frames). Carry visible focus, named history controls, arrow-key stepping and readable status text into the wireframes. Keep board identity, selected version and **Return to live** legible in both sizes. Define how the drawing maps to a narrower viewport for the implementation handoff.
- Build later editable Figma frames around a small set of recurring controls and states. Use named typography, spacing, surface, text, border, action, focus and status styles. Annotate permissions, API dependencies, expected tab order and announcements before generating component code. [Phase 5 UI design plan](../phase-5/ui-design-plan.md)

**Discovery review.** Ask the owner to follow Maya and Lee through the shared fixture, explain why version `2` stays visible after `3` commits, and point out which board receives a new stroke after the fork. Include a lost save response and a disconnected viewer in the walkthrough. Review the open contract choices before advancing to wireframes. [Single-instance walkthrough](../phase-5/plan.md#single-instance-browser-walkthrough)

## 10. Outside the initial design scope

- Account registration and recovery, member management and invitations, public sharing, a board dashboard, board search, and a blank-board creation flow. The demo starts from a provisioned board and creates new boards by forking. Dashboard and standalone creation would be product proposals.
- Eraser, shapes, text, richer styling, undo and redo, presence and remote cursors, AI, and voice or video. These are deferred or stretch capabilities in the brief. [Project brief](../project-brief.md#portfolio-release-scope)
- Offline editing and a persistent write queue would be new proposals. Snapshot controls, Redis or failover settings, monitoring dashboards, load simulation, and staging/release screens belong outside the first collaborator workspace. Preserve connection feedback for the later recovery demo. [Phase 5 scope and handoff](../phase-5/plan.md#scope-and-handoff)
