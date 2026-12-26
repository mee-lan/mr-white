# Persistent accounts and revocable JWT sessions

On 11 December 2026, P06-M01 moved from demo Basic authentication to PostgreSQL accounts and landed on `main` at `b20cea9`. The owner chose JWT access cookies and rotating opaque refresh cookies. Migrating the saved keys and memberships to account UUIDs let a stroke committed before the upgrade return its original receipt afterward. [ADR 0009](../adr/0009-persist-accounts-and-rotate-browser-sessions.md) · [PR #20](https://github.com/mee-lan/mr-white/pull/20)

The initial account check got 404 from `/auth/csrf`. It now gets a CSRF cookie and header before login. The refresh test races two requests with the same token and checks that reuse revokes the replacement. The two-instance test logs out on A and verifies that the old JWT fails on B and the open stream closes before the next stroke. [Test entry points](../phases/06-accounts-and-board-management.md#p06-m01)

At merge, session checks enforced immediate access revocation. The later [ADR update](../adr/0009-persist-accounts-and-rotate-browser-sessions.md#logout-and-live-access) moves the access decision to JWT expiry and keeps refresh revocation in PostgreSQL. The JWT signature proves who issued the claims. The access token expires on its own. PostgreSQL records whether the login can renew it. The [Phase 06 ledger](../phases/06-accounts-and-board-management.md#p06-m01) records the verification for both checks.

Sharing decision is Devlog only.
