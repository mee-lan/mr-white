# Time-Travel Whiteboard roadmap

## Vision and release outcome

Collaborators draw together, inspect earlier versions, and continue an earlier idea on an independent board. This portfolio demonstrates durable event history, ordering, concurrency, recovery, and an explainable delivery process. Learning and reproducible engineering evidence are project objectives.

The completion target is a versioned portfolio release deployed to a separate environment with authenticated smoke tests, measured load and recovery results, observability, backup restoration, and rehearsed rollback. A permanent public demo URL is optional.

## Start here

Phases 07–09 are integrated. [Phase 09 — Performance and resilience](docs/phases/09-performance-and-resilience.md) is completed through [PR #24](https://github.com/mee-lan/mr-white/pull/24), merged on 16 December 2026 as `f46a93c` after Maven and Chromium CI passed. The accepted local budgets and unmet stretch goals remain recorded in the phase plan.

[P10-M01 — Reproducible release artifact](docs/phases/10-release-and-operations.md#p10-m01) is complete through [PR #25](https://github.com/mee-lan/mr-white/pull/25). P10-M02 uses a private Docker Hub repository for staging images.

Active: [P07-M05 — Toolbar and drawing follow-up](docs/phases/07-drawing-and-history-tools.md#p07-m05). Add header collaboration controls, drawing styles, and diamonds, and investigate the pen preview flicker.

[P10-M02 — Deploy, observe, restore, and roll back](docs/phases/10-release-and-operations.md#p10-m02) passed the private Docker Hub release and manual Azure rehearsal. The staging resources have been removed and the rehearsal evidence is in review. Task status and evidence live in the phase plan.

## Requirements and scope

The original baseline is the owner's local `Time-Travel Whiteboard Full Project Plan_1.pdf`, sections 1–3. This table makes its requirements available to a fresh checkout. On 7 December 2026 the owner confirmed that accounts/invitations, additional drawing tools, presence, and undo/redo belong in the eventual release. The narrower freehand demo remains an intermediate increment.

| ID | Required outcome and disposition | Owning milestones |
| --- | --- | --- |
| FR1 | Registration/login with access and refresh token lifecycle. | P06-M01 |
| FR2 | Create/list boards, owner/editor/viewer roles, invite by username or role-bearing share link. | P06-M02 |
| FR3 | Server-enforced viewer restrictions on every mutation and authorized subscription. | P02-M02, P06-M02, P07-M01 |
| FR4 | Join a board, load state, and follow live changes. HTTP plus SSE supersedes the original WebSocket transport proposal. | P02-M03, P04-M01, P05-M02 |
| FR5 | Freehand, clear the live board, rectangle, ellipse, text, move, delete, fill, and rotation tools, plus diamonds and drawing styles. | P04-M01, P04-M02, P07-M02, P07-M04, P07-M05 |
| FR6 | Live cursors and presence list. | P08-M01 |
| FR7 | Per-user undo/redo through compensating events. | P07-M03 |
| FR8 | Immutable events with per-board ordering. | P02-M01, P02-M04, P07-M01 |
| FR9 | Inspect any historical version and return live. History selection supersedes the slider presentation. Autoplay is optional. | P03-M01, P04-M01 |
| FR10 | Fork a historical version, expose lineage, and edit independently. | P03-M02, P04-M03 |
| FR11 | Activity history identifying who did what and when. | P07-M03 |
| FR12 | Recover committed events after missed delivery or reconnect. | P05-M01 through P05-M04 |
| FR13 | Retrying an intended write creates no duplicate. Stroke saves are implemented. Future event types must preserve this guarantee. Fork retries currently need a separate decision. | P02-M04, P04-M03, P07-M01 |
| FR14 | Rate limits per user and board, with measured behavior. | P09-M01 |
| FR15 | Metrics and dashboards for connections, throughput, delivery latency, and errors. | P09-M01, P09-M02, P10-M02 |
| FR16 | AI history summaries or generated shapes are optional backlog. | Outside required phases |
| FR17 | Voice/video are optional backlog. | Outside required phases |

The earlier MVP identifiers remain valid. MVP-1 maps to P02-M01 and P04-M01, MVP-2 to P02-M03 and P04-M04, MVP-3 to P02-M02 and P04-M04, MVP-4 to P03-M01 and P04-M01, and MVP-5 to P03-M02 and P04-M03.

Full CRDT/OT systems, native mobile apps, payments, custom media infrastructure, and a commercial public-service operating commitment are out of scope. Optional features require an explicit scope decision before scheduling.

## Non-functional requirements

- **Correctness.** Unique consecutive committed sequences per board, rollback without consuming a sequence, idempotent retries, replay equivalence, fork isolation, and permissions on each exposed path. Detailed checks live with their owning phases.
- **Recovery.** A missed final notification and an instance failure must recover all committed events without duplicate application. Acknowledged writes survive an app-instance loss.
- **Usability.** Responsive layouts, keyboard-operable controls, visible focus, accessible names, touch/pointer input, and meaningful recovery feedback. Historical views stay pinned while live state advances.
- **Compatibility.** Existing events, memberships, snapshots, forks, and API callers need migration or compatibility plans before their contracts change.
- **Performance.** Original provisional targets are p95 fan-out under 100 ms on one instance and 200 ms across instances, 1,000 simulated connections across three instances, approximately 500 events/second across boards, and board load under 500 ms at 100,000 events. On 15 December 2026 the owner refined the local board-load budget to 500 ms with 1,000 visible objects and 2 s with 100,000 visible objects, based on the [P09-M02 replay measurements](docs/phases/09-performance-and-resilience.md#p09-m02). On 16 December 2026 the owner accepted a provisional shared-host profile of 200 offered events/second, 1,000 SSE viewers plus 64 presence sockets, and up to 1 s p95 commit-record-to-SSE delivery. The original 500-events/second and 100/200-ms delivery targets remain unmet stretch goals. Eight-second measurement windows are local evidence, not service guarantees.
- **Operations.** Reproducible local demo, secure deployment configuration, versioned artifacts, observable failures, backup restoration, and rollback evidence.

## Roadmap and dependencies

| Phase | Milestones and completion criteria | Dependencies |
| --- | --- | --- |
| [01 Foundation](docs/phases/01-foundation.md) | P01-M01..M02 establish build, database, migrations, health, and CI reproducibly. | None |
| [02 Durable collaboration](docs/phases/02-durable-collaboration.md) | P02-M01..M04 prove persistence, permissions, live delivery, ordering, and retries. | 01 |
| [03 Replay, forks, snapshots](docs/phases/03-replay-forks-and-snapshots.md) | P03-M01..M03 prove historical reads, independent forks, and snapshot equivalence. | 02 |
| [04 Browser workspace](docs/phases/04-browser-workspace.md) | P04-M01..M04 deliver drawing, replay, panning, browser forks, and verified browser integration. | 03 |
| [05 Durable recovery](docs/phases/05-durable-recovery.md) | P05-M01..M04 recover missed events and survive instance loss using PostgreSQL and Redis notices. | 02–03, 04 for browser integration |
| [06 Accounts and boards](docs/phases/06-accounts-and-board-management.md) | P06-M01..M02 deliver persistent identities, board lifecycle, roles, and invitations. | 04, compatible with 05 |
| [07 Drawing and history tools](docs/phases/07-drawing-and-history-tools.md) | P07-M01..M03 deliver additional tools, [board zoom](docs/phases/07-drawing-and-history-tools.md#p07-m02), activity history, and compensating undo/redo. | 03–04, 06 identities, 05 recovery |
| [08 Presence and cursors](docs/phases/08-presence-and-cursors.md) | P08-M01 delivers authorized ephemeral collaboration across instances. | 05–06 |
| [09 Performance and resilience](docs/phases/09-performance-and-resilience.md) | P09-M01..M02 deliver limits, metrics, dashboards, capacity and failure evidence. | 05, final validation includes 06–08 |
| [10 Release and operations](docs/phases/10-release-and-operations.md) | P10-M01..M03 package, deploy, restore, roll back, and publish reproducible portfolio evidence. | 09 for final release, packaging can start after 04 |

Phases describe an incremental delivery sequence. Independent milestones can proceed once their documented prerequisites hold. Refine distant phases before marking their implementation tasks ready.

## Architecture direction

Java 21, Spring Boot 4, JdbcTemplate, PostgreSQL, and Flyway provide the durable backend. React, TypeScript, Vite, and Konva provide the browser. HTTP carries durable writes and reads, and SSE signals committed updates. PostgreSQL owns ordering and history. Redis Pub/Sub forwards notices across instances, with durable catch-up supplying recovery. For Phase 08, the owner approved a separate WebSocket for ephemeral presence. [Implemented architecture](docs/architecture.md) · [Presence decision](docs/adr/0014-separate-ephemeral-presence-from-durable-collaboration.md)

## Roadmap changes

| Date | Change and reason | Record |
| --- | --- | --- |
| 2026-12-07 | Replace six overlapping phases and a separate design tracker with ten increments. Restore original feature groups to the eventual release while retaining the focused browser demo. | Owner-approved consolidation, [migration record](docs/devlog/documentation-consolidation.md) |
| 2026-12-07 | Choose a deployed portfolio release, track AGENTS.md, and explain then execute authorized work. | [Governance](docs/README.md) |
| 2026-12-08 | Add shared Clear board with preserved history as a browser workspace follow-up. | Owner-approved [clear semantics](docs/adr/0005-clear-board-as-an-event.md) |
| 2026-12-08 | Schedule deferred board zoom in Phase 07. | [P07-M02-T03](docs/phases/07-drawing-and-history-tools.md#p07-m02) |
| 2026-12-13 | Record verified Phase 07 integration and approve the Phase 08 presence design. | [Phase 07 merge evidence](docs/phases/07-drawing-and-history-tools.md#decisions-and-next-action) · [ADR 0014](docs/adr/0014-separate-ephemeral-presence-from-durable-collaboration.md) |
| 2026-12-16 | Complete Phase 09 after verified PR #24 merge; identify P10-M01 refinement as the next action. | [Phase 09 integration evidence](docs/phases/09-performance-and-resilience.md#verified-integration--16-december-2026) |
| 2026-12-26 | Start an owner-approved canvas editing and navigation follow-up. | [P07-M04](docs/phases/07-drawing-and-history-tools.md#p07-m04) |
| 2026-12-26 | Authorize header controls, drawing styles, diamonds, and investigation of the pen preview. | [P07-M05](docs/phases/07-drawing-and-history-tools.md#p07-m05) |

Future scope changes update this table and affected phase records. Significant architectural decisions belong in ADRs.
