import { canEdit, type UndoDirection } from './board-api';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { BoardCanvas } from './BoardCanvas';
import { BoardActivity } from './BoardActivity';
import { ClearBoardDialog } from './ClearBoardDialog';
import { ForkBoardDialog, type ForkPhase } from './ForkBoardDialog';
import { HistoryPanel } from './HistoryPanel';
import { PresenceRoster } from './PresenceRoster';
import { WorkspaceIcon } from './WorkspaceIcon';
import { forkableSequence, initialBoardState, latestKnownVersion, startBoardSession } from './board-session';
import { startPresence, type PresenceState } from './board-presence';
import { activateOnTouchEnd } from './touch-activation';
import eyeDark from './assets/eye-dark.svg';
import eyeLight from './assets/eye-light.svg';
import historyCloseDark from './assets/history-close-dark.svg';
import historyCloseLight from './assets/history-close-light.svg';
import historyDark from './assets/history-dark.svg';
import historyLight from './assets/history-light.svg';
import moon from './assets/moon.svg';
import replayDark from './assets/replay-dark.svg';
import replayLight from './assets/replay-light.svg';
import replayNewerDark from './assets/replay-newer-dark.svg';
import replayNewerLight from './assets/replay-newer-light.svg';
import sun from './assets/sun.svg';

const workshopId = '11111111-1111-4111-8111-111111111111';
const slowSaveMs = 2000;

function boardTitle(boardId: string) {
  return boardId === workshopId ? 'Workshop board' : `Board ${boardId.slice(0, 8)}`;
}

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

export function Workspace({ boardId, accountActions, accountError }: {
  boardId: string; accountActions: ReactNode; accountError: string;
}) {
  const [theme, setTheme] = useState(() => localStorage.getItem('whiteboard-theme') === 'dark' ? 'dark' : 'light');
  const [state, setState] = useState(initialBoardState);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [activityOpen, setActivityOpen] = useState(false);
  const [clearOpen, setClearOpen] = useState(false);
  const [gestureActive, setGestureActive] = useState(false);
  const [fork, setFork] = useState<{ sequence: number; phase: ForkPhase } | null>(null);
  const [slowSave, setSlowSave] = useState(false);
  const [presence, setPresence] = useState<PresenceState>({ phase: 'connecting' });
  const session = useRef<ReturnType<typeof startBoardSession> | null>(null);
  const presenceSession = useRef<ReturnType<typeof startPresence> | null>(null);
  const historyToggle = useRef<HTMLButtonElement>(null);
  const clearToggle = useRef<HTMLButtonElement>(null);
  const forkToggle = useRef<HTMLButtonElement>(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const workspaceMenuToggle = useRef<HTMLButtonElement>(null);
  const restoreFocus = useRef(false);
  const dark = theme === 'dark';
  const { board, history, pending, connection, readError, editConflict } = state;
  const editor = canEdit(board?.role);
  const livePresence = board !== null && state.presenceEnabled && history === null;
  const remoteCursors = livePresence && presence.phase === 'ready' ? presence.members.flatMap(member =>
    member.tabs.flatMap(tab => tab.cursor && tab.cursorId !== presence.ownCursorId
      ? [{ id: tab.cursorId, name: member.username, point: tab.cursor }] : [])) : [];
  const saveProblem = pending.find(entry => entry.phase === 'failed' || entry.phase === 'unconfirmed');
  const clearPending = pending.some(entry => entry.kind === 'clear');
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
    if (!livePresence) {
      setPresence({ phase: 'connecting' });
      return;
    }
    const active = startPresence(boardId, setPresence);
    presenceSession.current = active;
    return () => {
      presenceSession.current = null;
      active.close();
    };
  }, [boardId, livePresence]);

  useEffect(() => {
    if (!state.history && restoreFocus.current) {
      historyToggle.current?.focus();
      restoreFocus.current = false;
    }
  }, [state.history]);

  const canCompensate = editor && !history && !clearOpen && !fork && !activityOpen && !gestureActive
    && !!board?.headSequence && pending.length === 0;

  function compensate(direction: UndoDirection) {
    if (canCompensate) session.current?.compensate(direction);
  }

  useEffect(() => {
    function onKeyDown(event: KeyboardEvent) {
      const target = event.target;
      if (event.defaultPrevented || !event.ctrlKey || event.altKey || event.metaKey || event.shiftKey
        || event.isComposing || !canCompensate
        || (target instanceof HTMLElement && (target.isContentEditable || target.closest('input, textarea, select, dialog, .board-text-editor')))) return;
      const key = event.key.toLowerCase();
      if (key !== 'z' && key !== 'y') return;
      event.preventDefault();
      if (!event.repeat) compensate(key === 'z' ? 'undo' : 'redo');
    }
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [canCompensate]);

  function closeHistory() {
    setHistoryOpen(false);
    historyToggle.current?.focus();
  }

  function changeTheme() {
    const next = dark ? 'light' : 'dark';
    localStorage.setItem('whiteboard-theme', next);
    setTheme(next);
  }

  const displayed = history?.displayed ?? board;
  const latest = latestKnownVersion(state);
  const newerVersion = !!history && latest > history.displayed.displayedSequence;
  const replayArt = newerVersion ? (dark ? replayNewerDark : replayNewerLight) : (dark ? replayDark : replayLight);
  const canClear = editor && !history && !!board?.shapes.length && !pending.length;
  const clearSequences = history && history.displayed.headSequence > (board?.displayedSequence ?? 0)
    ? history.displayed.clearSequences : board?.clearSequences;
  const unavailable = readError === 401 ? 'Sign in to open the board'
    : readError === 403 ? 'Access denied'
    : readError === 404 ? 'Board not found'
    : readError ? 'Board unavailable' : 'Loading board';
  const connectionLabel = history ? `Viewing version ${history.displayed.displayedSequence}, latest version ${latest}`
    : connection === 'live' ? `Live, version ${board?.displayedSequence}`
    : connection === 'reconnecting' ? 'Reconnecting' : 'Connecting';
  const actionName = saveProblem?.kind === 'clear' ? 'Clear' : saveProblem?.kind === 'shape' ? 'Edit'
    : saveProblem?.kind === 'compensation' ? (saveProblem.direction === 'undo' ? 'Undo' : 'Redo') : 'Save';
  const saveLabel = saveProblem?.phase === 'failed' ? `${actionName} failed`
    : saveProblem?.phase === 'unconfirmed' ? `${actionName} unconfirmed`
    : clearPending ? 'Clearing board…' : saving && slowSave ? 'Changes still saving' : null;
  const title = board?.name ?? boardTitle(boardId);
  const selectedForkVersion = forkableSequence(state);
  const lineage = board?.parentBoardId && board.forkedAtSequence != null
    ? `Forked from ${boardTitle(board.parentBoardId)}, version ${board.forkedAtSequence}` : null;
  const emptyHint = displayed?.shapes.length === 0 && !pending.length
    ? (history ? 'No strokes at this version' : editor && !board?.headSequence ? 'Draw your first stroke' : 'No strokes yet')
    : undefined;

  function openClear() { if (canClear) setClearOpen(true); }

  function closeClear() {
    setClearOpen(false);
    clearToggle.current?.focus();
  }

  function openFork() {
    if (selectedForkVersion !== undefined) setFork({ sequence: selectedForkVersion, phase: 'confirm' });
  }

  function closeFork() {
    setFork(null);
    (forkToggle.current ?? historyToggle.current)?.focus();
  }

  async function confirmFork() {
    const active = session.current;
    if (!active || !fork || fork.phase === 'submitting' || fork.phase === 'unconfirmed'
      || selectedForkVersion !== fork.sequence) return;
    setFork({ ...fork, phase: 'submitting' });
    const result = await active.fork(fork.sequence);
    if (session.current !== active) return;
    if (result.kind === 'created') {
      window.location.assign(`/workspace/${encodeURIComponent(result.boardId)}`);
    } else {
      setFork({ ...fork, phase: result.kind });
    }
  }

  return (
    <main className="workspace" data-theme={theme} data-replay={!!history} data-editor={editor} onKeyDown={event => {
      if (event.key === 'Escape' && historyOpen && !clearOpen && !fork) closeHistory();
    }}>
      <header className="workspace-header frost">
        <h1 title={boardId}>{title}</h1>
        <div className="workspace-status">
          {lineage && <Detail label={lineage} text={lineage}>
            <span className="icon-surface"><WorkspaceIcon name="fork" /></span>
          </Detail>}
          {board?.role === 'VIEWER' && (
            <Detail label="Viewer permissions" text="View only">
              <span className="icon-surface viewer-icon"><img src={dark ? eyeDark : eyeLight} alt="" /></span>
            </Detail>
          )}
          {board && (
            <Detail label={connectionLabel} text={connectionLabel}>
              {history ? <img src={replayArt} alt="" />
                : connection === 'live' ? <span className="live-version">v{board.displayedSequence}</span>
                : <span className="icon-surface connection-icon"><span aria-hidden="true">…</span></span>}
            </Detail>
          )}
          {livePresence && presence.phase === 'ready' && <PresenceRoster state={presence} />}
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
          {editor && !history && (['undo', 'redo'] as const).map(direction => {
            const label = direction === 'undo' ? 'Undo' : 'Redo';
            return <button key={direction} type="button" className="icon-target" aria-label={label} title={label}
              disabled={!canCompensate} onClick={() => compensate(direction)}>
              <span className="icon-surface"><WorkspaceIcon name={direction} /></span>
            </button>;
          })}
          {editor && !history && (
            <button ref={clearToggle} type="button" className="icon-target" aria-label="Clear board" title="Clear board"
              aria-haspopup="dialog" aria-disabled={!canClear} onClick={openClear}
              onTouchEnd={event => activateOnTouchEnd(event, openClear)}>
              <span className="icon-surface"><WorkspaceIcon name="clear" /></span>
            </button>
          )}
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
            onTouchEnd={event => activateOnTouchEnd(event, changeTheme)}
            aria-label={dark ? 'Switch to light theme' : 'Switch to dark theme'}>
            <span className="icon-surface"><img src={dark ? sun : moon} alt="" /></span>
          </button>
          <div className="workspace-menu" onBlur={event => {
            if (!event.currentTarget.contains(event.relatedTarget)) setMenuOpen(false);
          }} onKeyDown={event => {
            if (event.key === 'Escape' && menuOpen) {
              event.stopPropagation();
              setMenuOpen(false);
              workspaceMenuToggle.current?.focus();
            }
          }}>
            <button type="button" className="icon-target" ref={workspaceMenuToggle} aria-label="Menu" title="Menu"
              aria-expanded={menuOpen} aria-controls={menuOpen ? 'workspace-menu-links' : undefined}
              onClick={() => setMenuOpen(open => !open)}>
              <span className="icon-surface"><WorkspaceIcon name="more" /></span>
            </button>
            {menuOpen && <div className="workspace-menu-links" id="workspace-menu-links">
              <a className="text-button" href="/">My boards</a>
              {board?.role === 'OWNER' && <a className="text-button" href={`/workspace/${boardId}/manage`}>Manage access</a>}
              {board && <button className="text-button" type="button" aria-haspopup="dialog"
                onClick={() => {
                  setMenuOpen(false);
                  setActivityOpen(true);
                }}>Activity</button>}
              {accountActions}
            </div>}
          </div>
        </div>
      </header>
      {accountError && <p className="board-hint" role="alert">{accountError}</p>}
      {livePresence && presence.phase !== 'ready' && <PresenceRoster state={presence} />}

      {displayed && <BoardCanvas key={boardId} shapes={displayed.shapes}
        pending={history ? [] : pending.filter(entry => entry.kind === 'stroke' || entry.kind === 'shape')
          .filter(entry => !entry.hidePreview)}
        editable={editor && !history && !clearPending && !clearOpen} dark={dark} emptyHint={emptyHint}
        onStroke={stroke => session.current?.save(stroke)} onShapeEdit={edit => session.current?.editShape(edit)}
        remoteCursors={remoteCursors}
        onPresencePoint={livePresence ? point => presenceSession.current?.point(point) : undefined}
        onGestureChange={setGestureActive} />}

      {!board && <section className="board-hint entry-status" aria-live="polite">
        <p>{unavailable}</p>
        {readError && readError !== 403 && readError !== 404 && (
          <button type="button" className="text-button" onClick={() => session.current?.refresh()}>Retry</button>
        )}
      </section>}

      <div className="workspace-side">
      {board && (saveLabel || editConflict || connection === 'reconnecting' || readError
        || (history && history.phase !== 'ready')) && (
        <div className="feedback-stack">
          {(connection === 'reconnecting' || readError) && (
            <div className="feedback">
              <span role="status">{readError ? 'Board may be out of date' : 'Reconnecting'}</span>
              <button type="button" className="text-button"
                onClick={() => session.current?.refresh()}>Refresh board</button>
            </div>
          )}
          {editConflict && <div className="feedback" role="status">{editConflict}</div>}
          {saveLabel && (
            <div className="feedback">
              <span role="status" className={saveProblem ? 'save-warning' : undefined}>
                {saveProblem && <span className="warning-glyph" aria-hidden="true" />}{saveLabel}
              </span>
              {saveProblem && <button type="button" className="text-button"
                onClick={() => session.current?.retry()}
                onTouchEnd={event => activateOnTouchEnd(event, () => session.current?.retry())}>
                Retry {actionName.toLowerCase()}
              </button>}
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
      {board && historyOpen && <HistoryPanel latest={latest} clearSequences={clearSequences ?? []}
        viewing={history?.displayed.displayedSequence}
        loading={history?.phase === 'loading' ? history.requested : undefined} disabled={pending.length > 0}
        onSelect={sequence => session.current?.selectHistory(sequence)}>
        {editor && history && <button ref={forkToggle} type="button" className="text-button" aria-haspopup="dialog"
          disabled={selectedForkVersion === undefined} onClick={openFork}
          onTouchEnd={event => activateOnTouchEnd(event, openFork)}>Fork this version</button>}
      </HistoryPanel>}
      </div>
      {clearOpen && <ClearBoardDialog canConfirm={canClear} onDismiss={closeClear}
        onConfirm={() => session.current?.clear()} />}
      {fork && <ForkBoardDialog boardName={title} sequence={fork.sequence} phase={fork.phase}
        canConfirm={selectedForkVersion === fork.sequence} onDismiss={closeFork} onConfirm={confirmFork} />}
      {board && activityOpen && <BoardActivity boardId={boardId} sequence={board.displayedSequence}
        onClose={() => {
          setActivityOpen(false);
          workspaceMenuToggle.current?.focus();
        }} />}
    </main>
  );
}
