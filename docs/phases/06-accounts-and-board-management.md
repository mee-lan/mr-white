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
| P06-M01-T01 | completed | Approve identity migration, password policy, access/refresh token lifecycle, revocation, browser storage, CSRF, and SSE authentication design in an ADR. |
| P06-M01-T02 | completed | Implement persistence and registration/login/logout/refresh in small verified increments, including migration of existing memberships and idempotency identities. |

**Owner decision on 11 December 2026.** Use JWT access tokens and opaque rotating refresh tokens in HttpOnly cookies. Migrate the existing identities to account UUIDs, provision Maya and Lee through a trusted path, and reserve the remaining legacy names. [ADR 0009](../adr/0009-persist-accounts-and-rotate-browser-sessions.md) describes the approved design, including native EventSource and PostgreSQL-backed revocation.

**Acceptance and validation.** Registration and login work. Invalid, expired, revoked, and replayed refresh credentials behave as specified. Existing board access and retry identity survive migration. Secrets do not enter logs.

**Initial regression.** `AccountLifecycleTest.exposesCsrfBootstrapForSignedOutClients` expected HTTP 204 with a CSRF header and received 404 before the account routes were added.

**Verification paths.** `AccountLifecycleTest` covers registration, cookie attributes, invalid credentials and signatures, access expiry, refresh rotation, concurrent reuse, and logout. `BoardEventStoreTest.migratesLegacyMembershipsAndPreservesPreviouslyCommittedSaveKeys` upgrades a V7 fixture to V8 and verifies the original receipt. At integration, the cross-instance test verified immediate access revocation. The follow-up below verifies the approved expiry-based access behavior. Browser coverage exercises registration, refresh, sign-out, and direct workspace sign-in. Run the named classes or methods in IntelliJ with JDK 21 and Docker, or use `./backend/mvnw -f backend/pom.xml -B verify` and `npm --prefix frontend run test:e2e`.

**Local results on 11 December 2026.** Maven verify passed 51 tests with zero Checkstyle violations. The three opt-in Phase 05 measurement tests were skipped in the default run. The browser suite passed all 15 tests with `WHITEBOARD_E2E_BROWSER=chrome`, using installed Chrome because the Playwright-managed Chromium binary was unavailable locally. The tests used disposable PostgreSQL, and the two-instance backend suite also used Redis.

**Access validation follow-up.** The owner approved local JWT validation for ten-minute access tokens. PostgreSQL still revokes refresh on logout or reuse. `CrossInstanceBoardUpdatesTest.logoutOnARevokesRefreshOnBWhileTheCopiedJwtAndStreamLastUntilExpiry` verifies that B rejects refresh after logout on A, still accepts the copied JWT before expiry, and then rejects the expired JWT and closes the stream. The browser signing out drops its local workspace immediately. Local verification passed 54 Maven tests with zero Checkstyle violations and all 17 Chrome browser tests.

[Authentication API](../api.md#authentication-and-permissions)

<a id="p06-m02"></a>

## P06-M02 — Boards, ownership, and invitations

Dependencies — P06-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P06-M02-T01 | completed | Define owner powers, membership changes, fork ownership, invitation expiry/revocation, and share-link role restrictions. |
| P06-M02-T02 | completed | Deliver create/list/open boards, owner/editor/viewer roles, username invitations, and share-link acceptance with browser flows. |

**Owner decision on 11 December 2026.** Maya owns the known Workshop board. Other legacy boards and forks preserve existing access and receive an owner through explicit assignment. The person who creates a board or a fork owns it. Editors can invite people to forks they own. [ADR 0010](../adr/0010-own-boards-and-redeem-invitations.md) defines the role matrix and the username and share-link contracts.

**Acceptance and validation.** Each role has a tested permission matrix. Users see only authorized boards. Expired/revoked invitations fail, links cannot escalate roles, and membership changes affect reconnect/access behavior.

**Initial regression.** `BoardManagementTest.signedInAccountCanListItsBoards` expected HTTP 200 and received 404 before the board directory endpoint existed.

**Verification paths.** `BoardManagementTest` exercises per-board visibility, owner commands, recipient-only acceptance, editor fork sharing, concurrent share link redemption, expired and revoked links, and viewer denial. The V7-to-V9 PostgreSQL migration fixture verifies Maya's Workshop ownership, unchanged roles on other legacy boards and forks, and the original same-key save receipt. The browser journeys verify create/list/open, username acceptance and drawing, live demotion and removal, and share-link acceptance after sign-in. Use JDK 21 and Docker in IntelliJ or run Maven verify and the frontend end-to-end suite.

**Local results on 11 December 2026.** Maven verify passed 54 tests with zero Checkstyle violations and skipped the three opt-in Phase 05 measurements. All 17 browser tests passed with installed Chrome and disposable PostgreSQL. The diagnostic run verified that MVC debug output redacts sign-in credentials and share codes.

[Invitation API](../api.md#invite-someone-to-a-board)

## Phase completion and exclusions

**Completed on 11 December 2026.** [PR #20](https://github.com/mee-lan/mr-white/pull/20) integrated P06-M01 and P06-M02. The merge commit [`b20cea9`](https://github.com/mee-lan/mr-white/commit/b20cea92334c4bcf9b4e3a01febfafa91a228e8c) was verified on `main`. [PR CI](https://github.com/mee-lan/mr-white/actions/runs/48820150932) passed Maven verify and Chromium E2E.

Excluded — Enterprise SSO, payments, and a commercial service account-support commitment.

## Decisions and next action

Next is [P07-M01-T01](07-drawing-and-history-tools.md#p07-m01), the design review for shape identity, event compatibility, and conflict rules.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P06 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-11 | Approve JWT access cookies, refresh rotation, and identity migration. | [ADR 0009](../adr/0009-persist-accounts-and-rotate-browser-sessions.md) |
| 2026-12-11 | Verify account migration, session lifecycle, and browser entry locally. | [P06-M01 evidence](#p06-m01) |
| 2026-12-11 | Approve Workshop ownership, explicit legacy assignment, and shareable forks. | [ADR 0010](../adr/0010-own-boards-and-redeem-invitations.md) |
| 2026-12-11 | Verify ownership, invitation redemption, and live access changes. | [P06-M02 evidence](#p06-m02) |
| 2026-12-11 | Verify both milestone commits landed and close Phase 06. | [PR #20](https://github.com/mee-lan/mr-white/pull/20) merged at `b20cea9`. |
