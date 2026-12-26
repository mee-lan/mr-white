import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { boardApi, type ActivityPage } from './board-api';

const descriptions: Record<string, string> = {
  StrokeAdded: 'Drew a stroke',
  ShapeCreated: 'Created a shape',
  ShapeMoved: 'Moved an object',
  ShapeDeleted: 'Deleted an object',
  ShapeFillChanged: 'Changed a shape fill',
  ShapeRotated: 'Rotated a shape',
  BoardCleared: 'Cleared the board',
  ActionUndone: 'Undid an action',
  ActionRedone: 'Redid an action',
};

export function BoardActivity({ boardId, sequence, onClose }: { boardId: string; sequence: number; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [before, setBefore] = useState<number>();
  const [attempt, setAttempt] = useState(0);
  const [page, setPage] = useState<ActivityPage>();
  const [failed, setFailed] = useState(false);

  useLayoutEffect(() => {
    if (!dialog.current?.open) dialog.current?.showModal();
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    void boardApi(boardId, controller.signal).activity(before)
      .then(({ value }) => {
        if (controller.signal.aborted) return;
        setPage(value);
        setFailed(false);
      })
      .catch(() => {
        if (controller.signal.aborted) return;
        setPage(undefined);
        setFailed(true);
      });
    return () => controller.abort();
  }, [boardId, sequence, before, attempt]);

  function goTo(cursor?: number) {
    setPage(undefined);
    setFailed(false);
    setBefore(cursor);
  }

  return <dialog className="board-dialog board-activity" ref={dialog} aria-labelledby="activity-title" onClose={onClose}>
    <h2 id="activity-title">Board activity</h2>
    {failed ? <p role="status">Could not load activity. <button className="text-button" type="button"
      onClick={() => { setFailed(false); setAttempt(value => value + 1); }}>Retry</button></p>
      : !page ? <p role="status">Loading activity…</p>
      : page.entries.length === 0 ? <p>No activity yet.</p>
      : <ol className="activity-entries">
        {page.entries.map(entry => <li key={entry.sequence}>
          <strong>{descriptions[entry.type] ?? entry.type}</strong>
          <span>Version {entry.sequence}{entry.targetSequence === null ? '' : ` · Action at version ${entry.targetSequence}`}</span>
          <span>{entry.inherited ? 'Inherited from source board' : (entry.actor ?? 'Unknown author')}
            {entry.recordedAt && <> · <time dateTime={entry.recordedAt}>{new Date(entry.recordedAt).toLocaleString()}</time></>}
          </span>
        </li>)}
      </ol>}
    <div className="board-dialog-actions">
      {before !== undefined && <button className="text-button" type="button" onClick={() => goTo()}>Latest activity</button>}
      {page?.nextBeforeSequence != null && <button className="text-button" type="button"
        onClick={() => goTo(page.nextBeforeSequence!)}>Older activity</button>}
      <button type="button" className="text-button" autoFocus onClick={() => dialog.current?.close()}>Close</button>
    </div>
  </dialog>;
}
