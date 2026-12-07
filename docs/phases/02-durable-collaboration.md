# Phase 02 — Durable collaboration

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Persist freehand strokes and prove ordering, authorization, retry, and notification behavior.

Prerequisites — P01-M01 and P01-M02.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p02-m01"></a>

## P02-M01 — Save and reconstruct a stroke

Dependencies — Phase 01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P02-M01-T01 | completed | Append StrokeAdded with its points, color, and width, then reconstruct on a fresh read. |

**Technical approach and trade-offs.** PostgreSQL holds the ordered event log. JdbcTemplate increments the board counter and inserts the event in one transaction.

**Acceptance and validation.** Reload returns the same ordered values. Invalid input and rollback leave history and sequence allocation consistent.

**Evidence or first check.** PR #3, StrokeSaveReloadTest.reloadsOneStrokeWithItsOriginalPointsColorAndThickness and BoardEventStoreTest.reusesTheSequenceAfterAnAppendRollsBack.

<a id="p02-m02"></a>

## P02-M02 — Board permissions

Dependencies — P02-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P02-M02-T01 | completed | Authenticate configured accounts and enforce editor/viewer membership on board reads and writes. |

**Technical approach and trade-offs.** HTTP Basic establishes identity. Database memberships authorize each board. Writes also require a session CSRF token. Persistent accounts and owner roles follow in Phase 06.

**Acceptance and validation.** Unauthenticated, nonmember, and viewer write attempts receive the documented statuses. Denied writes consume no sequence.

**Evidence or first check.** PR #4. StrokeSaveReloadTest membership and CSRF cases. Run the class from IntelliJ with JDK 21 and Docker.

<a id="p02-m03"></a>

## P02-M03 — Single-instance live updates

Dependencies — P02-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P02-M03-T01 | completed | Send ready and StrokeAdded SSE notices to authorized board subscribers after commit. |

**Technical approach and trade-offs.** An AFTER_COMMIT listener forwards to local subscribers. Delivery is transient and currently scoped to one application instance.

**Acceptance and validation.** An editor sees another editor’s committed save through HTTP/SSE. Rollback sends no notice and unauthorized subscription fails.

**Evidence or first check.** PR #5. StrokeSaveReloadTest.deliversTheSavedStrokeToAnEditorOnTheSameBoard and requiresBoardMembershipToSubscribe.

<a id="p02-m04"></a>

## P02-M04 — Concurrency and safe stroke retries

Dependencies — P02-M03.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P02-M04-T01 | completed | Prove overlapping database writes and implement same-key stroke retries without a second event or notification. |

**Technical approach and trade-offs.** A board row lock serializes keyed saves. Idempotency scope is board, username, and UUID key. Equivalent JSON returns the prior sequence. A changed payload returns 409.

**Acceptance and validation.** P5-B1 and P5-B2 below remain regression requirements. Concurrent copies share one sequence and unrelated boards/users have separate key scopes.

**Evidence or first check.** PRs #8 and #9. BoardEventStoreTest concurrency, rollback, and key-scope tests. StrokeSaveReloadTest retriesAStrokeWithoutAppendingOrBroadcastingItAgain.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Durable catch-up, distributed delivery, and persistent account lifecycle.

## Decisions and next action

None required for the recorded baseline.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P02 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |

## Legacy acceptance cross-reference

These requirement IDs retain their original meaning after phase reorganization.

| ID | Acceptance requirement |
| --- | --- |
| P5-B1 | Each board has one ordered history. Two overlapping successful saves on the same board get distinct, consecutive sequences. A rolled-back append leaves the next sequence available. |
| P5-B2 | A retried save is safe. For the same board, user, key, and stroke, a retry returns the original `201` and sequence. Concurrent copies append one event. The same key with a different stroke returns `409`. A successful retry emits no additional live notice. |
