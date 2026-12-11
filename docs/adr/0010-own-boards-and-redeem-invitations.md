# ADR 0010 — Own boards and redeem invitations

**Status** — Accepted by the owner on 11 December 2026 for P06-M02.

New boards have one owner. New forks copy the requested event prefix and give their creator ownership of the child. Editors can share forks they own. Parent memberships stay separate, and [ADR 0006](0006-protect-fork-lineage.md) governs lineage visibility.

The earlier schema stored board memberships and fork lineage without a creator ID. Assign the known Workshop board to Maya. Preserve other legacy memberships until a trusted operator explicitly chooses an owner. Owner privileges include editor abilities, invitations, and editor/viewer membership management. The owner cannot remove or demote themselves. Ownership transfer is outside this increment. Server-side checks apply to every management operation.

A username invite targets an existing account ID and is shown in that account's invitation inbox for up to seven days. A share link contains a random redeemable secret, stored in PostgreSQL as a digest, and expires after 24 hours. Both grant the editor or viewer role selected at creation and require explicit acceptance by a signed-in account. Owners can revoke pending invites. Acceptance, redemption and membership creation use one PostgreSQL transaction. Existing members keep their role. A current member can open the board from a valid share link without consuming it.

Mutations serialize with membership changes on the board row. Once access is removed, the former member's subsequent reads, writes, and live deliveries are denied. A later catch-up response brings the current editor or viewer role into the browser. Reconnecting still uses the board cursor and the authenticated session.

[Phase 06 plan](../phases/06-accounts-and-board-management.md#p06-m02) · [Learning README](../learning/p06-m02-board-access/README.md)
