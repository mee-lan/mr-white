# Engineering devlog

Record completed, validated milestones here. Give each future entry a date and a descriptive filename such as `YYYY-MM-DD-board-replay.md`. Use the [milestone template](../build-in-public/templates/milestone.md) and link to the relevant PR, test, ADR, or [learning notes](../learning-notes.md) where the details already live.

- [Backend milestone retrospective](backend-milestone-retrospective.md) covers the merged work through PR #8 and supplies evidence for the first set of drafts.
- [Milestone 00 product discovery](2026-12-03-product-discovery.md) records the first browser scope and open design decisions.
- [Milestone 01 Figma setup](2026-12-03-figma-setup.md) records the Education workspace, MCP access, and native-layer edit check.
- [Milestone 02 Canvas first](2026-12-03-canvas-first.md) records the approved visual direction and the trade-off to test in wireframing.
- [Milestone 03 wireframing](2026-12-03-wireframing.md) records the approved layouts, state checks, and final-design feedback.
- [Milestone 04 design system](2026-12-03-design-system.md) records the shared Light and Dark foundation and linked component checks.
- [Milestone 05 high-fidelity whiteboard](2026-12-03-high-fidelity.md) records the desktop and narrow frames and their interaction decisions.
- [Milestone 06 prototype](2026-12-03-prototype.md) records the flow starts and native reaction checks.

Use the [Build in Public strategy](../build-in-public/strategy.md) at handoff and record the sharing decision in the [content tracker](../build-in-public/content-tracker.md).

- [Documentation consolidation](documentation-consolidation.md) records the migration, contradictions, and new workflow.
- [Full-viewport drawing and panning](2026-12-08-viewport-panning.md) records the coordinate transform and browser evidence for P04-M02.
- [Browser forks and lineage](2026-12-08-browser-forks.md) records fork isolation, lineage permissions, and lost-response evidence for P04-M03.
- [Browser quality and continuous integration](2026-12-08-browser-quality-ci.md) records the two-editor test and browser workflow for P04-M04.
- [Durable catch-up after a missed notice](2026-12-10-durable-catch-up.md) records the cursor design and recovery checks for P05-M01.
- [Browser durable catch-up](2026-12-10-browser-durable-recovery.md) records the missed-notice, reconnect, and access-loss checks for P05-M02.
- [Committed board notices across two instances](2026-12-10-redis-fan-out.md) records Redis fan-out and recovery after publication failure.
- [Board failover and replay measurements](2026-12-10-failover-and-replay.md) records recovery across instances and the cost of warm replay.
- [Persistent accounts and revocable JWT sessions](2026-12-11-jwt-sessions.md) records refresh rotation and logout across instances.
- [Board ownership and collaborative invitations](2026-12-11-board-access.md) records legacy ownership, membership changes, and concurrent link redemption.
- [Stable object IDs and ordered drawing edits](2026-12-12-drawing-events.md) records move ordering, replay equivalence, and legacy snapshots.
- [Drawing tools and camera zoom](2026-12-12-drawing-tools.md) records canvas gestures, save recovery, and both zoom anchors.
- [Per-user undo on a shared board](2026-12-12-board-undo.md) records compensation, the two-editor conflict, and the retry behavior.
- [Live presence and cursors](2026-12-14-presence-and-cursors.md) records the browser behavior, missed-notice recovery, and stalled-reader check.

- [Shared drawing write budgets](2026-12-15-drawing-write-budgets.md) records the first Phase 09 slice and its failing-to-passing two-instance check.

- [Observe commits separately from delivery failures](2026-12-15-operational-signals.md) records the Phase 09 observability slice and reproducible dashboard acceptance exercise.

- [Verify a capacity harness before scaling it](2026-12-15-capacity-baseline.md) records the bounded P09-M02 baseline and failure checks.

- [Accept a measured local capacity profile](2026-12-16-capacity-profile.md) records the final P09-M02 profile, unmet stretch goals, reporting fixes, and recovery evidence.

- [Package the whiteboard and test it through Nginx](2026-12-16-release-artifact.md) records the packaged build and cross-instance delivery evidence.
- [Restore a board and roll back its app separately](2026-12-17-staging-rehearsal.md) records the local HTTPS staging and recovery rehearsal.
- [Whiteboard editing and navigation](2026-12-26-whiteboard-editing.md) records the canvas controls and saved shape appearance follow-up.
- [Whiteboard toolbar and drawing styles](2026-12-26-whiteboard-toolbar.md) records header controls, Diamond editing, and the pen preview investigation.
