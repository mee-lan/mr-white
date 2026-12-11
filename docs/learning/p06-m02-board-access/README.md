# P06-M02 — How boards, roles, and invitations work

Imagine Maya owns **Workshop board** and wants Lee to draw on it. Signing in tells the server that a request comes from Lee. Lee's membership tells the server what he can do **on that board**. On another board the same account may have a different role, or no access at all.

| Capability | Owner | Editor | Viewer |
| --- | --- | --- | --- |
| Read the board, History, and live updates | Yes | Yes | Yes |
| Save strokes, clear the drawing, and fork | Yes | Yes | |
| Invite people and change or remove memberships | Yes | | |

## Where ownership comes from

When Maya creates a board, one transaction creates both the board and Maya's owner membership. A partial unique index allows only one owner row per board.

```sql
CREATE UNIQUE INDEX one_owner_per_board
    ON whiteboard.board_memberships (board_id) WHERE role = 'OWNER';
```

A partial index applies only to rows that match its predicate. Here, it restricts owner rows and allows as many editor and viewer memberships as a board needs. The API keeps the owner role in place when the owner edits or removes a member. Older boards and forks had no creator ID. The migration uses the known Workshop assignment and preserves other legacy memberships for explicit assignment. [Schema migration](../../../backend/src/main/resources/db/migration/V9__define_board_ownership_and_invitations.sql) · [Board creation and membership changes](../../../backend/src/main/java/dev/whiteboard/board/BoardDirectory.java)

If Lee is an editor and forks version 3, he owns the copy and can invite someone to it. The copy contains the event prefix through version 3. Its memberships begin with Lee, and its later events have an independent sequence. A guest can read that copy while the original board's access and lineage remain private. [Fork transaction](../../../backend/src/main/java/dev/whiteboard/board/BoardForkStore.java)

## A username invite and a link use different identities

A username invite resolves Lee to a stable account UUID. Only that UUID can see it in the inbox or accept it. A share link represents possession of a random secret. A signed-in person who has the link can explicitly redeem it once. The server stores the digest and returns the raw secret only at creation. The link carries the code in the browser fragment, and the page sends the code in the redemption request body after the user clicks **Accept invitation**.

In both cases Maya selects an editor or viewer grant up front. The accept request carries the invitation identity or secret. The membership comes from the stored grant. If Lee already belongs to the board, accepting leaves his role alone. An existing member opening a valid link leaves it available for a new member. [Invite creation and redemption](../../../backend/src/main/java/dev/whiteboard/board/BoardInvitations.java)

## Why redemption is a transaction

Two people can click the same link almost at once. The application resolves the invitation, locks its board row, and then checks that the invitation is still unused and valid. The second request waits for the first to release the lock. When it checks again, the invitation is already spent.

```mermaid
sequenceDiagram
    participant Lee
    participant API
    participant DB as PostgreSQL
    Lee->>API: Accept invite while signed in
    API->>DB: Lock board row and recheck invitation
    DB-->>API: Active invitation with viewer role
    API->>DB: Insert membership and mark invitation accepted
    API->>DB: Commit
    API-->>Lee: Open the board
```

The membership insert also protects existing roles.

```sql
INSERT INTO whiteboard.board_memberships (board_id, account_id, role) VALUES (?, ?, ?)
ON CONFLICT (board_id, account_id) DO NOTHING
```

If Lee is already a viewer and Maya wants him to draw, she changes his membership through **Manage access**. Revoking a pending invitation invalidates the invitation. Removing a member ends their current access. If Maya has shared other valid links, she can revoke those separately. [Transaction and grant](../../../backend/src/main/java/dev/whiteboard/board/BoardInvitations.java) · [Member controls](../../../frontend/src/ManageBoard.tsx)

## How a live board learns that access changed

Writes and membership edits use the same board row lock. The next save after a demotion checks the new role before it reserves a sequence. The browser also learns the current role from the `X-BOARD-ROLE` header on catch-up, even when the event page is empty. If Maya removes Lee, his next read is denied and his open stream stops delivering notices when its authorization is checked. [Save authorization](../../../backend/src/main/java/dev/whiteboard/board/BoardEventStore.java) · [Catch-up role](../../../frontend/src/board-session.ts) · [SSE authorization](../../../backend/src/main/java/dev/whiteboard/board/BoardUpdatesController.java)

## Try explaining it

- Why does owning a fork give Lee control over the copy without granting new access to the original?
- What would happen if checking whether a link was unused and marking it accepted ran in separate transactions?
