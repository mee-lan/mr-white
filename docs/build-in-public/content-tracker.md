# Content tracker

Add a row when a meaningful milestone passes validation, even if the final decision is `Devlog only`. Keep each row linked to evidence. Use `Idea`, `Draft`, `Approved`, `Published`, or `Devlog only` for status. `Approved` requires the owner's explicit approval for the specific copy and any asset. Add the URL when publication is confirmed, and return revised copy or assets to `Draft` for review.

## Suggested posting order

Open with the project announcement and the durable-stroke demo. Follow with the rollback lesson while the save path is fresh. Then alternate product behavior and engineering lessons with replay, SSE, forks, and the concurrent-write test. This is a suggested order, with dates left open for the owner.

| Order | Topic | Category | Evidence | Status | Visual to prepare | Published URL |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | [Project announcement](drafts/initial-posts.md#1-project-announcement) | Product milestones | [Backend retrospective](../devlog/backend-milestone-retrospective.md) | Draft | Illustrated board timeline | — |
| 2 | [Save and reload a stroke](drafts/initial-posts.md#2-milestone--save-and-reload-a-stroke) | Product milestones | [PR #3](https://github.com/mee-lan/mr-white/pull/3) | Draft | Save and fresh-read terminal panels | — |
| 3 | [Rollback and sequence allocation](drafts/initial-posts.md#3-technical-learning--rollback-and-sequence-allocation) | Backend engineering | [Transaction lesson](../learning-notes.md#assign-a-sequence-and-save-in-one-transaction) | Draft | Counter and insert rollback diagram | — |
| 4 | [Read an earlier board](drafts/initial-posts.md#4-milestone--read-an-earlier-board) | Product milestones | [PR #6](https://github.com/mee-lan/mr-white/pull/6) | Draft | API outputs at zero, one, and latest | — |
| 5 | [Notify only after commit](drafts/initial-posts.md#5-technical-learning--notify-only-after-commit) | System design | [PR #5](https://github.com/mee-lan/mr-white/pull/5) | Draft | Commit and rollback SSE diagram | — |
| 6 | [Fork an earlier board](drafts/initial-posts.md#6-milestone--fork-an-earlier-board) | Product milestones | [PR #7](https://github.com/mee-lan/mr-white/pull/7) | Draft | Split-screen terminal recording | — |
| 7 | [Prove concurrent saves overlap](drafts/initial-posts.md#7-technical-learning--prove-concurrent-saves-overlap) | Testing and infrastructure | [PR #8](https://github.com/mee-lan/mr-white/pull/8) | Draft | PostgreSQL wait timeline | — |
| — | Milestone 00 product discovery | Product milestones | [Discovery devlog](../devlog/2026-12-03-product-discovery.md) | Devlog only | — | — |
| — | Milestone 01 Figma workspace and MCP setup | Testing and infrastructure | [Setup devlog](../devlog/2026-12-03-figma-setup.md) | Devlog only | — | — |
| — | Milestone 02 Canvas first visual direction | Product milestones | [Visual direction devlog](../devlog/2026-12-03-canvas-first.md) | Devlog only | — | — |
| — | Milestone 03 low-fidelity wireframing | Product milestones | [Wireframing devlog](../devlog/2026-12-03-wireframing.md) | Devlog only | — | — |
| — | Milestone 04 Light and Dark design system | Product milestones | [Design system devlog](../devlog/2026-12-03-design-system.md) | Devlog only | — | — |
| — | Milestone 05 high-fidelity whiteboard | Product milestones | [High-fidelity devlog](../devlog/2026-12-03-high-fidelity.md) | Devlog only | — | — |
| — | Milestone 06 interactive prototype | Product milestones | [Prototype devlog](../devlog/2026-12-03-prototype.md) | Devlog only | — | — |
| — | Milestone 07 design-to-code handoff | System design | [Handoff devlog](../devlog/2026-12-03-design-handoff.md) | Devlog only | — | — |
| — | P04-M02 full-viewport drawing and panning | Product milestones | [Viewport devlog](../devlog/2026-12-08-viewport-panning.md) | Devlog only | — | — |
| — | P04-M03 browser forks and lineage | Product milestones | [Browser forks devlog](../devlog/2026-12-08-browser-forks.md) | Devlog only | — | — |
| — | P04-M04 two-editor verification and browser CI | Testing and infrastructure | [Browser CI devlog](../devlog/2026-12-08-browser-quality-ci.md) | Devlog only | — | — |
| — | P05-M01 recovery after a missed SSE notice | System design | [Durable catch-up devlog](../devlog/2026-12-10-durable-catch-up.md) | Devlog only | — | — |
| — | P05-M02 browser recovery and pinned History | System design | [Browser recovery devlog](../devlog/2026-12-10-browser-durable-recovery.md) | Devlog only | — | — |
| — | P05-M03 Redis fan-out across two instances | System design | [Redis fan-out devlog](../devlog/2026-12-10-redis-fan-out.md) | Devlog only | — | — |
| — | P05-M04 failover and replay measurements | Testing and infrastructure | [Failover and replay devlog](../devlog/2026-12-10-failover-and-replay.md) | Devlog only | — | — |
| — | P06-M01 persistent accounts and JWT sessions | System design | [JWT sessions devlog](../devlog/2026-12-11-jwt-sessions.md) | Devlog only | — | — |
| — | P06-M02 board ownership and invitations | System design | [Board access devlog](../devlog/2026-12-11-board-access.md) | Devlog only | — | — |
| — | P07-M01 stable object IDs and drawing replay | System design | [Drawing events devlog](../devlog/2026-12-12-drawing-events.md) | Devlog only | — | — |
| — | P07-M02 drawing tools and camera zoom | Product milestones | [Drawing tools devlog](../devlog/2026-12-12-drawing-tools.md) | Devlog only | — | — |
| — | P07-M03 undo, redo, and activity | System design | [Board undo devlog](../devlog/2026-12-12-board-undo.md) | Devlog only | — | — |
| — | P08-M01 live presence and cursors | System design | [Presence devlog](../devlog/2026-12-14-presence-and-cursors.md) | Devlog only | — | — |
| — | P09-M01 first drawing-budget slice | System design | [Write budget devlog](../devlog/2026-12-15-drawing-write-budgets.md) | Devlog only | — | — |
| — | P09-M01 operational signals | Testing and infrastructure | [Operational signals devlog](../devlog/2026-12-15-operational-signals.md) | Devlog only | — | — |
| — | P09-M02 capacity baseline | Testing and infrastructure | [Capacity baseline devlog](../devlog/2026-12-15-capacity-baseline.md) | Devlog only | — | — |
| — | P09-M02 measured local capacity | Testing and infrastructure | [Capacity profile devlog](../devlog/2026-12-16-capacity-profile.md) | Devlog only | — | — |
| — | [P10-M01 packaged failover demo](drafts/release-artifact.md) | System design | [Release artifact devlog](../devlog/2026-12-16-release-artifact.md) | Draft | Two browser windows and Nginx upstream evidence | — |
| — | P10-M02 local staging rehearsal | Testing and infrastructure | [Staging rehearsal devlog](../devlog/2026-12-17-staging-rehearsal.md) | Devlog only | — | — |
| — | P07-M04 whiteboard editing and navigation | Product milestones | [Whiteboard editing devlog](../devlog/2026-12-26-whiteboard-editing.md) | Devlog only | — | — |
| — | P07-M05 toolbar and drawing styles | Product milestones | [Toolbar and drawing styles](../devlog/2026-12-26-whiteboard-toolbar.md) | Devlog only | — | — |

Documentation consolidation is recorded in the [devlog](../devlog/documentation-consolidation.md). Sharing decision is Devlog only.
