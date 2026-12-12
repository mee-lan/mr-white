# Per-user undo on a shared board

P07-M03 adds Undo and Redo to the editor's canvas controls and Activity to the board menu. The first two-editor HTTP check expected 409 after Lee moved the same object Maya wanted to undo. It got 404 before Undo existed. The implemented check returns 409 and leaves Lee's position and the board sequence in place. [Milestone and test commands](../phases/07-drawing-and-history-tools.md#p07-m03)

An accepted Undo appends an event with the resulting object state. Live viewers, snapshots, and History apply that event directly. The server checks the retry key before resolving the caller's next action, so an uncertain response can be retried without rolling back a second edit. The server rebuilds each caller's undo history on demand, with cost that grows with the events since the latest clear. [ADR 0013](../adr/0013-compensate-board-actions-per-user.md) · [Learning README](../learning/p07-m03-activity-and-undo/README.md)

To demonstrate the result, draw as an editor, Undo, reload, then Redo. In another account open Activity and inspect those entries, then select the undo version in History. Sharing decision is Devlog only. The work is local for review.
