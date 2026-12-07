import { useEffect, useRef, useState, type ReactNode, type TouchEvent } from 'react';
import { BoardCanvas } from './BoardCanvas';
import { HistoryPanel } from './HistoryPanel';
import { initialBoardState, latestKnownVersion, startBoardSession } from './board-session';
import eyeDark from './assets/eye-dark.svg';
import eyeLight from './assets/eye-light.svg';
import historyCloseDark from './assets/history-close-dark.svg';
import historyCloseLight from './assets/history-close-light.svg';
import historyDark from './assets/history-dark.svg';
import historyLight from './assets/history-light.svg';
import liveDark from './assets/live-dark.svg';
import liveLight from './assets/live-light.svg';
import moon from './assets/moon.svg';
import penDark from './assets/pen-dark.svg';
import penLight from './assets/pen-light.svg';
import replayDark from './assets/replay-dark.svg';
import replayLight from './assets/replay-light.svg';
import replayNewerDark from './assets/replay-newer-dark.svg';
import replayNewerLight from './assets/replay-newer-light.svg';
import sun from './assets/sun.svg';

const workshopId = '11111111-1111-4111-8111-111111111111';
const slowSaveMs = 2000;

function Detail({ label, text, children }: { label: string; text: string; children: ReactNode }) {
  const [open, setOpen] = useState(false);
  return (
    <span className="detail" data-open={open}>
      <button type="button" className="icon-target" aria-label={label} aria-expanded={open}
        onClick={() => setOpen(value => !value)} onBlur={() => setOpen(false)}>
        {children}
      </button>
      <span className="detail-text" aria-hidden="true">{text}</span>
    </span>
  );
}

export function Workspace({ boardId }: { boardId: string }) {
  const [theme, setTheme] = useState(() => localStorage.getItem('whiteboard-theme') === 'dark' ? 'dark' : 'light');
  const [state, setState] = useState(initialBoardState);
  const [penSelected, setPenSelected] = useState(true);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [slowSave, setSlowSave] = useState(false);
  const session = useRef<ReturnType<typeof startBoardSession> | null>(null);
  const historyToggle = useRef<HTMLButtonElement>(null);
  const restoreFocus = useRef(false);
  const dark = theme === 'dark';
  const { board, history, pending, connection, readError } = state;
  const saveProblem = pending.find(entry => entry.phase === 'failed' || entry.phase === 'unconfirmed');
  const saving = !saveProblem && pending.some(entry => entry.phase === 'queued' || entry.phase === 'saving');

  useEffect(() => {
    if (!saving) {
      setSlowSave(false);
      return;
    }
    const timeout = window.setTimeout(() => setSlowSave(true), slowSaveMs);
    return () => window.clearTimeout(timeout);
  }, [saving]);

  useEffect(() => {
    const active = startBoardSession(boardId, setState);
    session.current = active;
    return () => {
      active.close();
      session.current = null;
    };
  }, [boardId]);

  useEffect(() => {
    if (!state.history && restoreFocus.current) {
      historyToggle.current?.focus();
      restoreFocus.current = false;
    }
  }, [state.history]);

  function closeHistory() {
    setHistoryOpen(false);
    historyToggle.current?.focus();
  }

  function changeTheme() {
    const next = dark ? 'light' : 'dark';
    localStorage.setItem('whiteboard-theme', next);
    setTheme(next);
  }

  function retryTouch(event: TouchEvent<HTMLButtonElement>) {
    const touch = event.changedTouches[0];
    const bounds = event.currentTarget.getBoundingClientRect();
    if (!touch || event.touches.length || touch.clientX < bounds.left || touch.clientX > bounds.right
      || touch.clientY < bounds.top || touch.clientY > bounds.bottom) return;
    // A tap immediately after drawing can finish without a synthesized click.
    event.preventDefault();
    session.current?.retry();
  }

  const displayed = history?.displayed ?? board;
  const latest = latestKnownVersion(state);
  const newerVersion = !!history && latest > history.displayed.displayedSequence;
  const replayArt = newerVersion ? (dark ? replayNewerDark : replayNewerLight) : (dark ? replayDark : replayLight);
  const editor = board?.role === 'EDITOR';
  const unavailable = readError === 401 ? 'Sign in to open the board'
    : readError === 403 ? 'Access denied'
    : readError === 404 ? 'Board not found'
    : readError ? 'Board unavailable' : 'Loading board';
  const connectionLabel = history ? `Viewing version ${history.displayed.displayedSequence}, latest version ${latest}`
    : connection === 'live' ? `Live, version ${board?.displayedSequence}`
    : connection === 'reconnecting' ? 'Reconnecting' : 'Connecting';
  const saveLabel = saveProblem?.phase === 'failed' ? 'Save failed'
    : saveProblem?.phase === 'unconfirmed' ? 'Save unconfirmed'
    : saving && slowSave ? 'Changes still saving' : null;
  const title = boardId === workshopId ? 'Workshop board' : `Board ${boardId.slice(0, 8)}`;
  const emptyHint = displayed?.strokes.length === 0 && !pending.length
    ? (history ? 'No strokes at this version' : editor
      ? (penSelected ? 'Draw your first stroke' : 'Select Pen to draw') : 'No strokes yet')
    : undefined;

  return (
    <main className="workspace" data-theme={theme} data-replay={!!history} onKeyDown={event => {
      if (event.key === 'Escape' && historyOpen) closeHistory();
    }}>
      {displayed && <BoardCanvas strokes={displayed.strokes} pending={pending}
        canDraw={editor && penSelected && !history} emptyHint={emptyHint}
        onStroke={stroke => session.current?.save(stroke)} />}

      <header className="workspace-header frost">
        <h1 title={boardId}>{title}</h1>
        <div className="workspace-status">
          {board?.role === 'VIEWER' && (
            <Detail label="Viewer permissions" text="View only">
              <span className="icon-surface viewer-icon"><img src={dark ? eyeDark : eyeLight} alt="" /></span>
            </Detail>
          )}
          {board && (
            <Detail label={connectionLabel} text={connectionLabel}>
              {history ? <img src={replayArt} alt="" />
                : connection === 'live' ? <img src={dark ? liveDark : liveLight} alt="" />
                : <span className="icon-surface connection-icon"><span aria-hidden="true">…</span></span>}
            </Detail>
          )}
        </div>
        {history && (
          <button className="return-live" type="button" disabled={history.phase === 'returning'}
            onClick={() => {
              restoreFocus.current = true;
              session.current?.returnToLive();
            }}>
            <span>Return to live</span>
          </button>
        )}
        <div className="workspace-actions">
          {board && <button type="button" ref={historyToggle} className="icon-target history-toggle"
            aria-label={historyOpen ? 'Close History' : 'Open History'} aria-expanded={historyOpen}
            aria-controls={historyOpen ? 'board-history' : undefined}
            onClick={() => { if (historyOpen) closeHistory(); else setHistoryOpen(true); }}>
            <span className="icon-surface">
              <img src={historyOpen ? (dark ? historyCloseDark : historyCloseLight)
                : (dark ? historyDark : historyLight)} alt="" />
            </span>
          </button>}
          <button type="button" className="icon-target" onClick={changeTheme}
            aria-label={dark ? 'Switch to light theme' : 'Switch to dark theme'}>
            <span className="icon-surface"><img src={dark ? sun : moon} alt="" /></span>
          </button>
        </div>
      </header>

      {!board && <section className="board-hint entry-status" aria-live="polite">
        <p>{unavailable}</p>
        {readError && readError !== 403 && readError !== 404 && (
          <button type="button" className="text-button" onClick={() => session.current?.refresh()}>Retry</button>
        )}
      </section>}

      <div className="workspace-side">
      {board && (saveLabel || connection === 'reconnecting' || readError
        || (history && history.phase !== 'ready')) && (
        <div className="feedback-stack">
          {(connection === 'reconnecting' || readError) && (
            <div className="feedback">
              <span role="status">{readError ? 'Board may be out of date' : 'Reconnecting'}</span>
              <button type="button" className="text-button"
                onClick={() => session.current?.refresh()}>Refresh board</button>
            </div>
          )}
          {saveLabel && (
            <div className="feedback">
              <span role="status" className={saveProblem ? 'save-warning' : undefined}>
                {saveProblem && <span className="warning-glyph" aria-hidden="true" />}{saveLabel}
              </span>
              {saveProblem && <button type="button" className="text-button"
                onClick={() => session.current?.retry()} onTouchEnd={retryTouch}>Retry save</button>}
            </div>
          )}
          {history && history.phase !== 'ready' && (
            <div className="feedback">
              <span role="status">{history.phase === 'error' ? `Couldn't load version ${history.requested}`
                : history.phase === 'returning' ? 'Loading latest version…' : `Loading version ${history.requested}…`}</span>
              {history.phase === 'error' && (
                <button type="button" className="text-button"
                  onClick={() => session.current?.selectHistory(history.requested)}>Retry</button>
              )}
            </div>
          )}
        </div>
      )}
      {board && historyOpen && <HistoryPanel latest={latest} viewing={history?.displayed.displayedSequence}
        loading={history?.phase === 'loading' ? history.requested : undefined} disabled={pending.length > 0}
        onSelect={sequence => session.current?.selectHistory(sequence)} />}
      </div>

      {editor && !history && (
        <div className="pen-tray frost">
          <button type="button" className="icon-target pen-button" aria-label="Pen" aria-pressed={penSelected}
            onClick={() => setPenSelected(value => !value)}>
            <span className="icon-surface"><img src={dark ? penDark : penLight} alt="" /></span>
          </button>
        </div>
      )}
    </main>
  );
}
