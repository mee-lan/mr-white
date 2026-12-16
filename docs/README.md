# Documentation and engineering workflow

Start with [PLAN.md](../PLAN.md), follow its active milestone link, and inspect the relevant implementation and tests. This project uses lightweight iterative-incremental delivery, rolling-wave planning, Kanban states, and practical Extreme Programming practices such as small increments, regression tests, refactoring with green checks, and frequent integration.

## Ownership and authority

| Source | Responsibility | Update trigger |
| --- | --- | --- |
| [Master plan](../PLAN.md) | Vision, requirements, scope, roadmap, dependencies, active milestone pointer | Scope, sequencing, or active milestone changes |
| Phase plans in `phases/` | Tasks, status, approach, acceptance, blockers, evidence, next action | Start, material discovery, handoff, merge |
| [Architecture](architecture.md) and `adr/` | Implemented system and architectural rationale | Significant technical decision or implementation change |
| [API reference](api.md) and generated OpenAPI | API usage and current wire contract | API change, alongside controller annotations and contract tests |
| Root and frontend READMEs | Setup, commands, troubleshooting, demonstrations | Changed setup or verified operating procedure |
| [Design references](design/README.md) | Current visual and interaction specifications, Figma evidence | Approved UX change or visual verification |
| [AGENTS.md](../AGENTS.md) | Agent execution rules | Workflow or agent convention changes |
| Learning notes, devlogs, publication material | Concepts, dated engineering evidence, and sharing workflow | Meaningful learning or validated milestone |

The owner approves material scope and correctness decisions. The author of a change updates the affected authoritative documents in the same change. Reviewers check consistency. Issues and PRs link to milestone IDs and supply discussion/evidence. They do not become a second task ledger.

Resolve conflicts using current owner decisions, accepted ADRs, and verified implementation evidence. Code proves current behavior but cannot silently cancel a requirement. Record a discrepancy as a task or documented deviation. Historical PDFs and devlogs explain provenance. Preserve significant superseded decisions with a reason and link to the replacement.

## Work states

Task status lives only in its phase plan. Milestone completion follows its tasks and acceptance evidence. The master roadmap links to this ledger.

| State | Meaning |
| --- | --- |
| backlog | Identified work that still needs refinement or prerequisites |
| ready | Scope, dependencies, acceptance, and required decisions are sufficient to start |
| in progress | Actively being implemented or validated |
| blocked | Cannot advance, with a named dependency, decision, and unblock action |
| review | Work and checks are ready for owner/PR review, integration pending |
| completed | Acceptance evidence exists and the work is integrated, with deployment evidence where required |

Default to one active implementation milestone. Move to another useful task if blocked and record why. Queued future work with unmet prerequisites stays backlog. No ceremonies or fixed sprint schedule are required.

Use `P04-M02` for milestones and `P04-M02-T01` for tasks. Never reuse retired IDs. Older requirement identifiers retain their meanings and are cross-referenced in phase plans. Record removed requirements in the change record with their reason.

## Delivery workflow

1. Read the current milestone, dependencies, acceptance criteria, applicable decisions, relevant code, and existing tests. Explain the increment and how it will be demonstrated. Teach unfamiliar concepts when useful.
2. Work on a short descriptive branch such as `feature/`, `fix/`, or `docs/`. Inspect the working tree and preserve existing edits. Continue authorized work without repeated approval requests. Ask the owner about material scope, architecture, or correctness decisions before dependent implementation.
3. For behavior changes, begin with a meaningful regression or acceptance check, observe the expected failure, implement, and refactor with checks green. For documentation and infrastructure, define a reproducible validation check. Avoid tests that merely mirror implementation.
4. Update task status, affected references, and significant deviations as evidence develops. API changes update controller OpenAPI annotations, API examples, and contract verification together. Design changes update the workspace specification and record any Figma discrepancy.
5. Run checks appropriate to the changed boundary using the READMEs. Review the diff and record results, limitations, and the next action. Distinguish newly run checks from historical evidence. Include IntelliJ test entry points for backend work.
6. Follow the owner's existing authorization for commits and pushes. Recommend coherent commits and a PR when ready. Merge and release remain owner decisions. Integrate small verified increments regularly and inspect required CI results.
7. After merge, mark tasks completed using merge evidence and add useful new concepts to learning notes. At meaningful milestone handoffs, add a concise devlog and follow the build-in-public strategy. Publication requires explicit authorization.

## Definition of Done

An integrated increment satisfies its acceptance criteria, relevant regression checks, reviewed diff, required CI, and merge. Affected documentation and significant decisions are recorded. There are no concealed failing checks or unverified completion claims. Deployment milestones additionally identify the deployed revision and smoke, restore, or rollback evidence specified by their acceptance criteria.

The pull request workflow defines separate Maven and Chromium jobs. The browser job runs the same frontend build and disposable PostgreSQL and Redis suite used for local verification. P04-M04 tracks the first GitHub Actions run of the browser job. [CI workflow](../.github/workflows/ci.yml) · [Browser verification](../frontend/README.md#verify-the-browser-flow)

## Change management

Update an existing document whenever its responsibility covers the new information. New requirements enter PLAN.md and an owning phase. Record material phase deviations with date, affected IDs, reason, and evidence. Use an ADR for architectural choices affecting correctness, storage, transport, security, compatibility, or operations. Mark it proposed until the required owner decision is made, then accepted or superseded as appropriate.

Future phase refinement is work with deliverables. An unresolved decision names the milestone that will resolve it and the implementation it blocks. Keep implementation detail proportional to proximity. Avoid speculative schema or provider commitments.

Create a new documentation category only when it has a distinct audience, purpose, and update trigger. Historical records retain their date and scope. Amend factual errors explicitly and link later changes rather than rewriting historical observations as current behavior.

## Documentation validation

Before handoff, check Markdown local paths and anchors, unique milestone/task definitions, requirement coverage, dependency references, retired-path references, and consistency with code/configuration. Confirm each deletion has a migration destination or recoverable historical version. Run `git diff --check`. A documentation-only change does not require rerunning application suites unless it uncovers a behavior claim that needs runtime verification.

## Documentation layout

```text
PLAN.md                         requirements and roadmap
AGENTS.md                       agent execution rules
README.md                       backend and local setup
frontend/README.md              browser setup and walkthrough
docs/
  README.md                     governance and shared workflow
  architecture.md               implemented architecture
  api.md                        current API usage
  phases/01-...md through 10-...md  milestone and task ledgers
  adr/                          significant technical decisions
  design/README.md              Figma reference and verification index
  design/design-system.md       visual foundations and components
  design/workspace.md           current interaction specification
  learning-notes.md              concise retained lessons
  learning/reliability.md        deeper replay and recovery exercises
  devlog/                       dated engineering evidence
  build-in-public/               sharing strategy, tracker, and drafts
```

## Phase learning guides

The [Phase 09 guide](learning/p09-performance-and-resilience/README.md) connects both performance/resilience milestones to code excerpts, small whiteboard examples, measured evidence, and IntelliJ exercises. The phase plan remains the source of task status and acceptance decisions.
