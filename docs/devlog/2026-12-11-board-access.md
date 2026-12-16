# Board ownership and collaborative invitations

On 11 December 2026, P06-M02 added board creation, a membership-filtered board list, and owner controls on `feature/p06-accounts`, based on `dbebb88`. The first directory check returned 404. The owner contract gives Maya the legacy Workshop board and lets editors share the new boards they own by forking. [ADR 0010](../adr/0010-own-boards-and-redeem-invitations.md)

The board row lock lets membership changes, writes, and link acceptance recheck their preconditions in order. The concurrent HTTP test sent one link from two different accounts. One joined, and the other received 404. The browser journey let Lee draw after accepting an editor invitation, then verified that demotion hid the pen and removal hid the board. [Verification and IntelliJ entry points](../phases/06-accounts-and-board-management.md#p06-m02)

Sharing decision is Devlog only. The [ownership decision](../adr/0010-own-boards-and-redeem-invitations.md) explains why a link changes access to one board and how a fork retains independent ownership.
