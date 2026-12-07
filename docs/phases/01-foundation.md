# Phase 01 — Foundation

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Establish a reproducible engineering baseline and an explainable product direction.

Prerequisites — None.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p01-m01"></a>

## P01-M01 — Build and CI

Dependencies — None.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P01-M01-T01 | completed | Configure Java 21, Maven Wrapper, Spring Boot, Checkstyle, and PR CI. |

**Technical approach and trade-offs.** Use the checked-in Maven Wrapper and a real web startup test. The current build uses Spring Boot 4.1.3. CI is backend-only at this baseline.

**Acceptance and validation.** A fresh checkout builds with JDK 21 and Maven verification runs tests and Checkstyle.

**Evidence or first check.** PR #1 and subsequent merged build changes. Inspect backend/pom.xml and .github/workflows/ci.yml. Run WhiteboardApplicationTest in IntelliJ or the root README verification command.

<a id="p01-m02"></a>

## P01-M02 — PostgreSQL and migrations

Dependencies — P01-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P01-M02-T01 | completed | Provide local Compose PostgreSQL, Flyway migrations, health, and Testcontainers startup coverage. |

**Technical approach and trade-offs.** PostgreSQL 17 runs locally in Compose. Testcontainers gives each integration run a disposable real database. Application containers are later release work.

**Acceptance and validation.** A clean database starts, migrations apply, and health reports database connectivity. Schema tests establish per-board counters and event keys.

**Evidence or first check.** PR #2. PostgreSqlStartupTest covers startup and schema. Local instructions live in the root README.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Application deployment and browser CI. Product scope is maintained in PLAN.md, with the original kickoff preserved through migration.

## Decisions and next action

Proceed through the roadmap to the active P04 milestone. Foundation changes can reopen a specific task when evidence requires them.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P01 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
