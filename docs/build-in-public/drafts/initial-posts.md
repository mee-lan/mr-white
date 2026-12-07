# Initial X drafts

These are first-person drafts for owner review. The suggested assets are descriptions for future capture or illustration. Review the [retrospective](../../devlog/backend-milestone-retrospective.md) for verification details.

## 1. Project announcement

> I’m building Time-Travel Whiteboard as a final-year computer engineering student. The API stores strokes as ordered events in PostgreSQL. Replaying up to a sequence number rebuilds an earlier board, which you can fork and edit. I’ll share what I learn as I build.

**Visual** — [Concept diagram of a fork at stroke 1](announcement-board-fork.png).

**Alt text** — A blue L is the shared first stroke. The original board adds a red line, while the fork adds a green loop.

**Evidence** — The [project brief](../../../PLAN.md) describes the goal. The retrospective records the merged save, replay, and fork APIs.

## 2. Milestone · Save and reload a stroke

> My first Time-Travel Whiteboard milestone was one stroke. I saved a blue L as an event in PostgreSQL, then loaded the board from a fresh HTTP client. The integration test checks that the original points, color, and width come back exactly once.

**Visual** — Two terminal panels showing a successful save and the fresh read with one stroke. Use a synthetic board ID and omit credentials and headers from the capture.

**Evidence** — [PR #3](https://github.com/mee-lan/mr-white/pull/3) and `StrokeSaveReloadTest#reloadsOneStrokeWithItsOriginalPointsColorAndThickness`.

## 3. Technical learning · Rollback and sequence allocation

> A failed stroke insert once left a gap in my board history. The counter had already moved. Now the counter update and event insert share a transaction. The rollback test forces an insert failure and checks that the next valid stroke still gets sequence 1.

**Visual** — A small two-lane diagram showing the counter before and after a failed insert with separate commits and with a shared transaction.

**Evidence** — `BoardEventStoreTest#reusesTheSequenceAfterAnAppendRollsBack` and [the transaction lesson](../../learning-notes.md#assign-a-sequence-and-save-in-one-transaction).

## 4. Milestone · Read an earlier board

> I added historical reads to the whiteboard API. With two saved strokes, `?atSequence=1` returns the board with just the first stroke. A regular read still returns both. The test also covers version 0, when the board was empty.

**Visual** — Three panels with synthetic API responses for version 0, version 1, and latest. Highlight the stroke count in each.

**Evidence** — [PR #6](https://github.com/mee-lan/mr-white/pull/6) and `StrokeSaveReloadTest#loadsHistoricalStrokesThroughTheRequestedSequence`.

## 5. Technical learning · Notify only after commit

> A stroke can be written inside a transaction and still roll back. I made the whiteboard’s live stream wait for PostgreSQL to commit. The integration test rolls back a red stroke, then saves a blue one. The same-instance stream receives the blue stroke.

**Visual** — Sequence diagram with a rollback path that ends without an SSE message and a commit path that sends `StrokeAdded`. Label it as delivery within one app instance.

**Evidence** — [PR #5](https://github.com/mee-lan/mr-white/pull/5) and `StrokeSaveReloadTest#deliversTheSavedStrokeToAnEditorOnTheSameBoard`.

## 6. Milestone · Fork an earlier board

> The whiteboard API can now fork an earlier version. In the test, the parent has a blue L and a red line. I fork at sequence 1 and add a green loop. The fork shows the blue L and green loop, and the parent still shows the blue L and red line.

**Visual** — Split-screen terminal recording of the fork creation and the two board reads. Label the parent and fork and show where their stroke lists diverge.

**Evidence** — [PR #7](https://github.com/mee-lan/mr-white/pull/7) and `StrokeSaveReloadTest#forksAnEarlierBoardAndKeepsSubsequentEditsIndependent`.

## 7. Technical learning · Prove concurrent saves overlap

> Two test threads can still save one after the other. To prove my test hits real contention, I hold one editor’s transaction open and use `pg_blocking_pids` to check that the other editor is waiting. After the first commit, I verify that the saves got sequences 1 and 2.

**Visual** — Two-transaction timeline that marks the PostgreSQL wait, first commit, and second sequence assignment. Include the `pg_blocking_pids` snippet if it remains readable.

**Evidence** — [PR #8](https://github.com/mee-lan/mr-white/pull/8) and `BoardEventStoreTest#allocatesConsecutiveSequencesWhileAnotherEditorWaitsForTheBoardLock`.
