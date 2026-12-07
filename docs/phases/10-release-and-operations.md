# Phase 10 — Release and operations

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Deliver a reproducible versioned portfolio release with operational evidence and a reviewer-facing demonstration.

Prerequisites — P09 for final release. Packaging can begin after P04-M04.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p10-m01"></a>

## P10-M01 — Reproducible release artifact

Dependencies — P04-M04, final artifact includes later required increments.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P10-M01-T01 | backlog | Build frontend and backend into a versioned application image and a reproducible full local Compose demo. |
| P10-M01-T02 | backlog | Publish images through verified CI, identify artifacts by immutable revision, and record configuration and migration compatibility. |

**Technical approach and trade-offs.** The current Maven resource step copies an already-built frontend. The release pipeline must explicitly build both layers from a fresh checkout. Choose registry and tagging details during refinement.

**Acceptance and validation.** Fresh checkout produces the complete browser/API artifact. Compose demo starts required services and applies migrations. Image provenance links revision and successful checks.

**Evidence or first check.** Verify the packaged workspace route and authenticated write/read in a clean environment.

<a id="p10-m02"></a>

## P10-M02 — Deploy, observe, restore, and roll back

Dependencies — P10-M01 and P09-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P10-M02-T01 | backlog | Choose provider/budget, topology, HTTPS, secret delivery, health/readiness, backup retention, and deployment permissions. |
| P10-M02-T02 | backlog | Deploy to a separate environment, verify authenticated workflows and metrics, rehearse backup restoration and rollback. |

**Technical approach and trade-offs.** Provider selection remains open. The original AWS/Compose system-design reference is an option. Verify current cost and platform constraints when choosing. Review readiness policy against recovery design so a transient Redis outage is handled intentionally.

**Acceptance and validation.** Record deployed revision, health, authenticated smoke results, resource observations, successful restore and rollback, and migration compatibility. Document recovery limits and operating costs.

**Evidence or first check.** Run smoke, restore, and rollback procedures using synthetic data with evidence tied to the artifact revision.

<a id="p10-m03"></a>

## P10-M03 — Portfolio handoff and completion

Dependencies — P10-M02 and all required roadmap outcomes.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P10-M03-T01 | backlog | Review requirement dispositions, resolve release-blocking gaps, and collect architecture, decisions, measured results, known limits, and a short demo. |
| P10-M03-T02 | backlog | Prepare release notes and publication drafts for owner review, then record authorized release/publication outcomes. |

**Technical approach and trade-offs.** Keep commands reproducible and explain what each result proves. Link selected PRs and ADRs. A permanent public demo URL is optional.

**Acceptance and validation.** A new reviewer can run the demo and understand drawing, history, forks, concurrency, and recovery. Required requirements are accepted with evidence, optional backlog is explicit, and the owner approves release.

**Evidence or first check.** Rehearse the README journey from a fresh environment and review the final requirement-to-evidence cross-reference.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Unapproved cloud spending, automatic external publication, and perpetual public-service operation.

## Decisions and next action

P10-M01 selects registry/artifact details. P10-M02 selects provider and operational budgets. Owner authorization is required for deployment expenditures, release, and publication.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P10 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
