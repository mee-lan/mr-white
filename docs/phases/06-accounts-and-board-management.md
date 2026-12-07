# Phase 06 — Accounts and board management

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Replace preconfigured demo identities with a complete account and board access workflow.

Prerequisites — P04 browser entry, existing board authorization, and compatibility with P05 recovery.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p06-m01"></a>

## P06-M01 — Persistent identity and token lifecycle

Dependencies — P04-M04.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P06-M01-T01 | backlog | Approve identity migration, password policy, access/refresh token lifecycle, revocation, browser storage, CSRF, and SSE authentication design in an ADR. |
| P06-M01-T02 | backlog | Implement persistence and registration/login/logout/refresh in small verified increments, including migration of existing memberships and idempotency identities. |

**Technical approach and trade-offs.** FR1 retains the original token-based account goal. Choose the concrete design at refinement with current primary security documentation. Native EventSource authentication and existing username-scoped retry keys require explicit compatibility decisions.

**Acceptance and validation.** Registration and login work. Invalid, expired, revoked, and replayed refresh credentials behave as specified. Existing board access and retry identity survive migration. Secrets do not enter logs.

**Evidence or first check.** Start with migration fixtures for existing demo boards, memberships, and accepted save keys, plus account/token lifecycle tests.

<a id="p06-m02"></a>

## P06-M02 — Boards, ownership, and invitations

Dependencies — P06-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P06-M02-T01 | backlog | Define owner powers, membership changes, fork ownership, invitation expiry/revocation, and share-link role restrictions. |
| P06-M02-T02 | backlog | Deliver create/list/open boards, owner/editor/viewer roles, username invitations, and share-link acceptance with browser flows. |

**Technical approach and trade-offs.** Authorize every operation server-side. The current fork grants creator EDITOR access, so OWNER semantics require an explicit migration and updated fork contract.

**Acceptance and validation.** Each role has a tested permission matrix. Users see only authorized boards. Expired/revoked invitations fail, links cannot escalate roles, and membership changes affect reconnect/access behavior.

**Evidence or first check.** Add unauthorized direct API cases and browser journeys for owner invitation, editor collaboration, and viewer denial.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Enterprise SSO, payments, and a commercial service account-support commitment.

## Decisions and next action

P06-M01-T01 resolves token and migration decisions. P06-M02-T01 resolves ownership and invitation semantics. Implementation tasks remain backlog until those contracts are ready.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P06 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
