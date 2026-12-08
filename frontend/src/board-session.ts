import { boardApi, BoardHttpError, type Board, type Stroke } from './board-api';

type BoardAction = { kind: 'stroke'; stroke: Stroke } | { kind: 'clear' };

type PendingAction = BoardAction & { key: string } & (
  | { phase: 'queued' | 'saving' | 'failed' | 'unconfirmed' }
  | { phase: 'accepted'; sequence: number }
);

type HistoryView = {
  displayed: Board;
  requested: number;
  phase: 'loading' | 'ready' | 'error' | 'returning';
};

type ForkResult = { kind: 'created'; boardId: string } | { kind: 'rejected' | 'unconfirmed' };

export type BoardSessionState = {
  board: Board | null;
  history: HistoryView | null;
  connection: 'connecting' | 'live' | 'reconnecting';
  readError: number | null;
  pending: PendingAction[];
};

export const initialBoardState: BoardSessionState = {
  board: null, history: null, connection: 'connecting', readError: null, pending: [],
};

export function latestKnownVersion(state: BoardSessionState) {
  return Math.max(state.board?.headSequence ?? 0, state.history?.displayed.headSequence ?? 0);
}

export function forkableSequence(state: BoardSessionState) {
  if (state.board?.role === 'EDITOR' && !state.pending.length && state.history?.phase === 'ready') {
    return state.history.displayed.displayedSequence;
  }
}

export function startBoardSession(boardId: string, publish: (state: BoardSessionState) => void) {
  const controller = new AbortController();
  const api = boardApi(boardId, controller.signal);
  let state = initialBoardState;
  let csrf: string | null = null;
  let stream: EventSource | null = null;
  let streamReady = false;
  let wantsRead = false;
  let historyToRead: HistoryView | null = null;
  let reading: Promise<void> | null = null;
  let writing = false;

  function update(changes: Partial<BoardSessionState>) {
    if (controller.signal.aborted) return;
    state = { ...state, ...changes };
    publish(state);
  }

  function connect() {
    if (stream && stream.readyState !== EventSource.CLOSED) return;
    const subscription = api.subscribe();
    stream = subscription;
    subscription.addEventListener('ready', () => {
      streamReady = true;
      refresh();
    });
    subscription.addEventListener('StrokeAdded', refresh);
    subscription.addEventListener('BoardCleared', refresh);
    subscription.onerror = () => {
      streamReady = false;
      update({ connection: 'reconnecting' });
    };
  }

  async function read() {
    const returning = state.history?.phase === 'returning' ? state.history : null;
    const response = await api.read();
    if (controller.signal.aborted) return;
    csrf = response.csrf;
    const pending = state.pending.filter(entry =>
      entry.phase !== 'accepted' || entry.sequence > response.value.headSequence);
    update({
      board: response.value, readError: null, pending,
      history: returning && returning === state.history ? null : state.history,
    });
    connect();
  }

  function loseAccess(status: number) {
    stream?.close();
    stream = null;
    streamReady = false;
    csrf = null;
    historyToRead = null;
    update({ board: null, history: null, pending: [], readError: status, connection: 'reconnecting' });
  }

  async function readHistory(selection: HistoryView) {
    try {
      const response = await api.read(selection.requested);
      // Keep token updates in request order. Only the current selection may replace the canvas.
      csrf = response.csrf;
      if (selection !== state.history) return;
      update({ history: { ...selection, phase: 'ready', displayed: response.value } });
      if (response.value.headSequence > (state.board?.headSequence ?? 0)) wantsRead = true;
    } catch (error) {
      if (selection !== state.history || controller.signal.aborted) return;
      if (error instanceof BoardHttpError && (error.status === 401 || error.status === 403)) {
        loseAccess(error.status);
      } else {
        update({ history: { ...selection, phase: 'error' } });
      }
    }
  }

  async function drainReads() {
    while ((wantsRead || historyToRead) && !writing && !controller.signal.aborted) {
      if (historyToRead) {
        const selection = historyToRead;
        historyToRead = null;
        await readHistory(selection);
        continue;
      }
      wantsRead = false;
      try {
        await read();
        if (streamReady && !wantsRead) update({ connection: 'live' });
      } catch (error) {
        if (controller.signal.aborted) return;
        const status = error instanceof BoardHttpError ? error.status : 503;
        if (status === 401 || status === 403 || status === 404) {
          loseAccess(status);
        } else {
          const history = state.history?.phase === 'returning'
            ? { ...state.history, phase: 'ready' as const } : state.history;
          update({ readError: status, connection: 'reconnecting', history });
        }
      }
    }
  }

  function refresh() {
    wantsRead = true;
    scheduleReads();
  }

  function scheduleReads() {
    if (reading || writing || controller.signal.aborted) return;
    // A notice during a read leaves one follow-up read queued.
    reading = drainReads().finally(() => {
      reading = null;
      if (wantsRead || historyToRead) scheduleReads();
    });
  }

  function nextWrite() {
    return state.pending.find(entry => entry.phase !== 'accepted');
  }

  function updatePending(entry: PendingAction) {
    update({ pending: state.pending.map(item => item.key === entry.key ? entry : item) });
  }

  async function submit(action: PendingAction, isRetry: boolean) {
    updatePending({ ...action, phase: 'saving' });
    let sent = false;
    try {
      if (isRetry || !csrf) await read();
      if (!csrf || state.board?.role !== 'EDITOR') throw new Error('The board cannot accept this action.');
      sent = true;
      const receipt = action.kind === 'clear' ? await api.clear(action.key, csrf) : await api.save(action.stroke, action.key, csrf);
      csrf = receipt.csrf;
      updatePending({ ...action, phase: 'accepted', sequence: receipt.value.sequence });
      wantsRead = true;
      return true;
    } catch (error) {
      const rejected = error instanceof BoardHttpError && error.status >= 400 && error.status < 500;
      updatePending({ ...action, phase: !sent || rejected ? 'failed' : 'unconfirmed' });
      return false;
    }
  }

  function enqueue(action: BoardAction) {
    update({ pending: [...state.pending, { ...action, key: crypto.randomUUID(), phase: 'queued' }] });
    void drainWrites();
  }

  async function drainWrites(retry = false) {
    const first = nextWrite();
    if (writing || controller.signal.aborted || !first || (first.phase !== 'queued' && !retry)) return;
    writing = true;
    try {
      // Reads and writes share one order so a refresh cannot replace the CSRF token mid-save.
      await reading;
      let entry = nextWrite();
      while (entry && !controller.signal.aborted) {
        // A failed head stays ahead of later strokes, even if its result is unknown.
        if (!await submit(entry, retry)) return;
        retry = false;
        entry = nextWrite();
      }
    } finally {
      writing = false;
      if (wantsRead || historyToRead) scheduleReads();
    }
  }

  async function fork(sequence: number): Promise<ForkResult> {
    if (writing || controller.signal.aborted || forkableSequence(state) !== sequence) return { kind: 'rejected' };
    writing = true;
    let sent = false;
    try {
      await reading;
      if (!csrf) await read();
      if (!csrf || forkableSequence(state) !== sequence) return { kind: 'rejected' };
      sent = true;
      const created = await api.fork(sequence, csrf);
      csrf = created.csrf;
      return { kind: 'created', boardId: created.value.boardId };
    } catch (error) {
      // A later, intentional fork should obtain a fresh token after an unsuccessful write.
      csrf = null;
      const rejected = error instanceof BoardHttpError && error.status >= 400 && error.status < 500;
      return { kind: !sent || rejected ? 'rejected' : 'unconfirmed' };
    } finally {
      writing = false;
      if (wantsRead || historyToRead) scheduleReads();
    }
  }

  refresh();
  return {
    refresh,
    fork,
    selectHistory(sequence: number) {
      const displayed = state.history?.displayed ?? state.board;
      if (!displayed || state.pending.length || !Number.isSafeInteger(sequence)
        || sequence < 0 || sequence > latestKnownVersion(state)) return;
      const selection: HistoryView = { displayed, requested: sequence, phase: 'loading' };
      historyToRead = selection;
      update({ history: selection });
      scheduleReads();
    },
    returnToLive() {
      if (!state.history || state.history.phase === 'returning') return;
      historyToRead = null;
      update({ history: { ...state.history, phase: 'returning' } });
      refresh();
    },
    save(stroke: Stroke) {
      if (state.board?.role === 'EDITOR' && !state.history && !state.pending.some(action => action.kind === 'clear')) {
        enqueue({ kind: 'stroke', stroke });
      }
    },
    clear() {
      if (state.board?.role === 'EDITOR' && state.board.strokes.length && !state.history && !state.pending.length) {
        enqueue({ kind: 'clear' });
      }
    },
    retry() {
      const pending = nextWrite();
      if (pending?.phase === 'failed' || pending?.phase === 'unconfirmed') {
        void drainWrites(true);
      }
    },
    close() {
      controller.abort();
      stream?.close();
    },
  };
}
