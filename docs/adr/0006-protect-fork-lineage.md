# ADR 0006 — Protect fork lineage using parent membership

**Status** — Accepted by the owner on 8 December 2026 for P04-M03.

Board reads return the immediate parent UUID and inclusive source cutoff together when the authenticated child reader also has membership on the parent. The response returns `null` for both fields on root boards and for child-only readers. The existing board query checks both memberships and reads the board state in one statement. The child remains independently readable and editable according to its own membership.

Showing stored lineage to every child member would preserve more provenance but would disclose an identifier and source version to someone who cannot open that board. Requiring parent access applies the existing board boundary to lineage while retaining an independent child.

Verify a root read, a fork at version zero, a child-only viewer, and the same viewer after gaining parent access. [Browser fork milestone](../phases/04-browser-workspace.md#p04-m03)

[ADR 0010](0010-own-boards-and-redeem-invitations.md) grants the fork creator ownership of the child and retains this lineage rule.
