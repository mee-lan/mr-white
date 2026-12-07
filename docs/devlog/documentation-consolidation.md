# Documentation consolidation — 7 December 2026

## Evidence and decisions

The owner approved an expanded ten-phase roadmap, a deployed portfolio release, version-controlled AGENTS.md, and explain-then-execute behavior for authorized work. Original accounts/invitations, drawing tools, presence, and undo/redo are required later increments. The original full project PDF supplies FR1–FR17. Later approved decisions replace particular implementation proposals without dropping their user outcomes.

The audit compared Markdown plans, original local PDFs, Java/TypeScript code, migrations, Maven/Vite/Compose/CI configuration, test cases, and Git/PR history. PR #11 was confirmed merged at 22f624b. Historical records report 32 backend tests and four browser tests through Spring and Vite. Application suites were not rerun for this documentation-only task.

Before migration, the complete documentation working tree, local AGENTS.md and kickoff, READMEs, ignore file, Git status, and binary working-tree diff were copied to `/tmp/whiteboard-docs-before-_kjzdy3v`. This is a local recovery copy. Durable retained knowledge lives in the destination documents and existing Git history. The original PDFs remain local reference material.

## Migration inventory

| Source | Disposition and destination |
| --- | --- |
| project-brief.md | Removed after moving vision, MVP mapping, scope, requirements, and architecture direction to PLAN.md and phase plans. |
| delivery-plan.md | Removed after moving workflow to docs/README.md and phase outcomes to PLAN.md and phases/. |
| README-KICKOFF.md | Removed after migrating learning/workflow intent. Old machine/environment observations were obsolete. Recovery copy retains original wording. |
| phase-5/plan.md | Removed after splitting implemented baseline and pending work across phases 02–05, 09–10. |
| phase-5/requirements.md | Removed after preserving exact P5-B, P5-S, P5-C, P5-R, and P5-D criteria in phases 02, 03, and 05. |
| phase-5/concepts.md | Moved to learning/reliability.md with updated links and checkpoint wording. |
| phase-5/ui-design-plan.md | Removed after moving useful interaction, fixture, accessibility, and design workflow guidance into design references. |
| design/00-product-discovery.md | Removed after moving requirements to PLAN.md, role/state behavior to workspace.md, and baseline evidence to architecture/phase plans. |
| design/02-visual-direction.md and 03-wireframing.md | Removed after consolidating approved behavior and preserving Figma evidence links. Dated devlogs retain decision history. |
| design/04-design-system.md | Consolidated as design/design-system.md using current locally edited content. |
| design/05-high-fidelity.md and 06-prototype.md | Consolidated as design/README.md evidence and workspace behavior, preserving external design links. |
| design/07-design-to-code.md | Consolidated as design/workspace.md with implemented stack and save behavior corrections. |
| design/README.md | Replaced duplicate progress ledger with design index and recorded verification boundaries. |
| README.md, frontend/README.md, api.md | Updated references and current workflow wording. Setup and API usage retained. |
| adr/0001 and 0002 | Retained. ADR 0002 now records implemented acceptance and links the subsequent SSE decision. |
| adr/0003 and 0004 | Added retrospective transport and browser/save decisions with evidence and trade-offs. |
| learning-notes.md, devlog/, build-in-public/ | Retained distinct teaching, historical, and publishing purposes. Repaired references and marked superseded historical design guidance. |
| AGENTS.md and .gitignore | Refactored agent process and removed the AGENTS.md ignore rule so it can be versioned. |
| PLAN.md, docs/README.md, architecture.md, phases/ | Added authoritative roadmap, governance, implemented architecture, and ten phase ledgers. |

## Contradictions resolved

| Finding | Resolution |
| --- | --- |
| Kickoff says implementation/CI are ahead, brief labels shipped work draft | Phase ledgers record merged baseline from tests/history. |
| Original STOMP/native browser proposals conflict with HTTP/SSE and React/Konva | ADRs 0003/0004 record implemented decisions and alternatives. |
| Dashed pending stroke and saving/saved frames conflict with owner feedback | Current workspace specification uses solid queued ink and quiet routine saves. |
| Several documents nominate a different next checkpoint | PLAN.md links to P04-M02, with forks following panning. |
| Fork API completion can be mistaken for browser completion | P03-M02 records backend completion, P04-M03 tracks browser work. |
| Design route checks can be mistaken for interactive verification | Design index distinguishes recorded Figma checks, unverified presenter playback, and browser tests. |
| Reduced demo scope hides original later features | PLAN.md maps FR1–FR17, restores required feature groups to later phases, and labels optional features. |
| Agent file local-only and repeated approval gates | Owner chose tracked AGENTS.md and continued authorized execution with material decisions reserved. |
| Old system-design deployment detail could appear already selected | Phase 10 names provider selection as pending, with AWS as an option. |

## Legacy navigation

Former delivery phases 1–2 map to P01, phase 3 to P02-M01, phase 4 to P02/P03, phase 5 to P02-M04 and P03–P05/P09, and phase 6 to P10. Design milestones 00–07 are provenance for P04-M01, and design milestones 08–09 are represented by P04 tasks. Legacy requirement IDs are retained verbatim in their owning plans.

## Outstanding decisions and next work

P04-M02 decides camera gestures, zoom scope, and view persistence before implementation. Later milestones own catch-up reconciliation, identity/token migration, event/conflict and undo semantics, presence transport, measured budgets, snapshot automation, and deployment target. These are refinement tasks with explicit dependencies.

Next product action is P04-M02-T01. This documentation consolidation is ready for review after the validation recorded below. Sharing decision is Devlog only.

## Validation

The final audit checked 44 Markdown files, 28 unique milestone definitions, and 50 unique task definitions. Local file links and heading anchors resolve. All FR1–FR17 rows and legacy acceptance criteria are preserved, and milestone/task references resolve. Every original Figma reference URL remains in the consolidated design references. The retired-path search found only intentional migration-inventory entries. Both staged and working-tree whitespace checks passed. The tracked diff is limited to Markdown and the AGENTS.md ignore rule. Application tests were not rerun.

The owner authorized committing the consolidation and opening a pull request on docs/project-roadmap. The documentation change includes the retained devlogs and publication references required by the new workflow. Merge remains the owner’s decision.
