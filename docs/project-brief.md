# Project brief

## Problem

People working together on a whiteboard can lose useful earlier versions when a shared board changes. Time-Travel Whiteboard lets collaborators inspect how the board evolved and continue an earlier idea in a separate board.

## Portfolio goals

- Treat hands-on learning as the primary goal. Build in small steps and use real problems in the project to practice debugging, testing, and design.
- Demonstrate backend and system design through decisions you can explain, including how writes are ordered, why the event log is durable, and how clients recover when delivery fails.
- Practice the full delivery workflow from acceptance criteria and failing tests through pull request review, CI, deployment, smoke testing, and rollback.
- Give reviewers evidence they can inspect or reproduce. Include a short demo, architecture and trade-off notes, selected pull requests, and measured results with the test conditions and limitations.

## Phase 1 checkpoint 1 — MVP and requirements

**Status:** Draft for review.

The first audience is two collaborators exploring an idea together. One draws a freehand stroke, the other sees it, and they can return to the state just before it was drawn. Either can continue from that earlier state on a fork.

### What to demonstrate

| Requirement | How to verify it |
| --- | --- |
| **MVP-1.** An editor can save a freehand stroke on a board. | Add a stroke, reload the board, and verify that the stroke still appears. |
| **MVP-2.** A second editor on the same board sees the stroke live. | Open two editor sessions and draw in one. The other shows the stroke without a reload. |
| **MVP-3.** A viewer can read a board. The server rejects a viewer's drawing attempt. | Submit a mutation as a viewer and verify that it is rejected and the board is unchanged. Exercise each exposed write path once it exists. |
| **MVP-4.** An editor can inspect an earlier board state. | Start with a board containing a stroke. Select the point just before that stroke and verify that the historical view excludes it. Return to the latest state and verify that it appears again. |
| **MVP-5.** An editor can fork from an earlier board state and edit the fork independently. | Fork the earlier state, add a stroke to the fork, and verify that the parent board is unchanged. |

The first vertical slice is **MVP-1**, one stroke from the API through PostgreSQL and back. The single-instance demo is complete when all five rows can be demonstrated. Account setup and invitations can stay minimal as long as the demo can exercise the editor and viewer roles.

See [ADR 0001](adr/0001-store-history-from-the-first-stroke.md) for why the first slice records board history.

### Portfolio release scope

The portfolio release adds snapshots, Redis fan-out, reconnect catch-up, and measured load and recovery results. The recovery demo stops the instance serving one client and checks that the client catches up through a healthy instance. Verify that acknowledged strokes survive and that a retry creates no duplicate.

Additional drawing tools, presence and cursors, richer invitations, and undo and redo can follow the first demo. AI and voice or video remain stretch goals. Keep a reproducible local Docker Compose demo and deploy a versioned release to a separate environment. Choose the deployment target before release. A permanent public demo link is optional.

## Phase 1 checkpoint 2 — First-slice architecture

**Status:** Proposed for review.

The browser captures and displays the stroke. The Spring Boot backend handles the board request and rebuilds the board from its ordered events. PostgreSQL keeps the event history so a fresh session can load it again.

```mermaid
sequenceDiagram
    participant Browser as Browser canvas
    participant API as Spring Boot backend
    participant DB as PostgreSQL event log

    Browser->>API: Submit completed stroke A
    API->>DB: Append StrokeAdded to the board history
    alt Database confirms the commit
        DB-->>API: Committed event and board sequence
        API-->>Browser: Confirm saved stroke
    else Database confirms the write rolled back
        DB-->>API: Write failed
        API-->>Browser: Report save failure
    end
    Browser->>API: Load board in a fresh session
    API->>DB: Read board events in sequence order
    DB-->>API: Return stored events
    API->>API: Apply events to reconstruct board state
    API-->>Browser: Return board state to display
```

**Recommendation.** Use ordinary HTTP requests for this slice. A request and response are enough to verify saving and loading against PostgreSQL. Starting with WebSockets would let us practice live delivery sooner, and it would add connection handling to the first persistence test. Add a push channel when the second browser needs to see a change without requesting a reload.

See [ADR 0002](adr/0002-use-http-for-the-first-vertical-slice.md) for the proposed transport decision.

**Failure to reason about.** A lost reply leaves the browser unsure whether the commit happened. That case motivates sending the same client request ID on retry. The exact transaction and retry behavior will be designed with the write path.

**Verification.** Save stroke A, then load the board in a fresh session and check that A is present exactly once. In the confirmed rollback case, check that the save reports failure and a fresh load shows the prior board state.

## Candidate correctness checks

- The project owner will confirm these when we design the corresponding behavior.
- Successful writes to the same board get unique, gap-free sequence numbers, including under concurrent writes.
- Retrying an accepted client event returns its original sequence and appends no extra event.
- Replaying the whole log produces the same state as rebuilding from a snapshot and later events.
- A viewer can read a board. The server rejects their mutations on every exposed write path.
- A reconnecting client recovers the missed events in sequence order. Editing a fork leaves its parent unchanged.
