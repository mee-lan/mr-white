import { boardApi, BoardHttpError, canEdit, type Board, type CatchUpPage, type DrawingShape, type ShapeEdit, type Stroke,
  type UndoDirection } from './board-api';
import { isGeometric } from './drawing-tools';

type BoardAction = { kind: 'stroke'; stroke: Stroke } | { kind: 'clear' } | { kind: 'shape'; edit: ShapeEdit }
  | { kind: 'compensation'; direction: UndoDirection };

type PendingAction = BoardAction & { key: string; hidePreview?: boolean } & (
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
  presenceEnabled: boolean;
  history: HistoryView | null;
  connection: 'connecting' | 'live' | 'reconnecting';
  readError: number | null;
  editConflict: string | null;
  pending: PendingAction[];
};

export const initialBoardState: BoardSessionState = {
  board: null, presenceEnabled: false, history: null, connection: 'connecting',
  readError: null, editConflict: null, pending: [],
};

export function latestKnownVersion(state: BoardSessionState) {
  return Math.max(state.board?.headSequence ?? 0, state.history?.displayed.headSequence ?? 0);
}

export function forkableSequence(state: BoardSessionState) {
  if (state.board && canEdit(state.board.role) && !state.pending.length && state.history?.phase === 'ready') {
    return state.history.displayed.displayedSequence;
  }
}

function reconcile(pending: PendingAction[], cursor: number) {
  return pending.filter(entry => entry.phase !== 'accepted' || entry.sequence > cursor);
}

function applyPage(board: Board, page: CatchUpPage, target: number): Board {
  const start = board.displayedSequence;
  if (!Number.isSafeInteger(page.headSequence) || page.headSequence < target
    || target < start || !Array.isArray(page.events)) {
    throw new Error('Invalid catch-up page');
  }
  let cursor = start;
  if (page.events.length === 0) {
    if (start < target) throw new Error('Empty catch-up page before head');
    return board;
  }
  let shapes = new Map(board.shapes.map(shape => [shape.id, shape]));
  let newClears: number[] | undefined;
  for (const event of page.events) {
    if (!Number.isSafeInteger(event.sequence) || event.sequence !== cursor + 1
      || event.sequence > page.headSequence) {
      throw new Error('Noncontiguous catch-up page');
    }
    if (event.sequence > target) break;

    switch (event.type) {
      case 'StrokeAdded': {
        const stroke = event.payload;
        if (!stroke || !Array.isArray(stroke.points) || !stroke.points.length
          || !stroke.points.every(point => point && Number.isFinite(point.x) && Number.isFinite(point.y))
          || typeof stroke.color !== 'string' || !Number.isFinite(stroke.width) || stroke.width <= 0) {
          throw new Error('Invalid stroke in catch-up page');
        }
        const id = `legacy-${event.sequence}`;
        const { x, y } = stroke.points[0];
        shapes.set(id, { id, kind: 'STROKE', x, y, data: stroke });
        break;
      }
      case 'BoardCleared':
        shapes.clear();
        (newClears ??= [...(board.clearSequences ?? [])]).push(event.sequence);
        break;
      case 'ShapeCreated': {
        const shape = event.payload;
        if (event.schemaVersion !== 2 || !shape || shapes.has(shape.id)
          || typeof shape.id !== 'string' || !Number.isFinite(shape.x) || !Number.isFinite(shape.y)
          || !(shape.kind === 'TEXT' || isGeometric(shape)) || typeof shape.data?.color !== 'string') {
          throw new Error('Invalid shape creation');
        }
        if (shape.kind === 'TEXT' ? typeof shape.data.text !== 'string'
          : !Number.isFinite(shape.data.width) || !Number.isFinite(shape.data.height)
            || shape.data.width <= 0 || shape.data.height <= 0
            || (shape.data.filled !== undefined && typeof shape.data.filled !== 'boolean')
            || (shape.data.outlineWidth !== undefined
              && (!Number.isFinite(shape.data.outlineWidth) || shape.data.outlineWidth <= 0))) {
          throw new Error('Invalid shape geometry');
        }
        shapes.set(shape.id, shape);
        break;
      }
      case 'ShapeMoved': {
        const shape = shapes.get(event.payload?.id);
        if (event.schemaVersion !== 2 || !shape || !Number.isFinite(event.payload.x) || !Number.isFinite(event.payload.y)) {
          throw new Error('Invalid shape move');
        }
        shapes.set(shape.id, { ...shape, x: event.payload.x, y: event.payload.y });
        break;
      }
      case 'ShapeDeleted':
        if (event.schemaVersion !== 2 || !shapes.delete(event.payload?.id)) {
          throw new Error('Invalid shape deletion');
        }
        break;
      case 'ShapeFillChanged':
      case 'ShapeRotated': {
        const shape = shapes.get(event.payload?.id);
        const change = event.type === 'ShapeFillChanged'
          ? { filled: event.payload?.filled } : { rotation: event.payload?.rotation };
        if (event.schemaVersion !== 2 || !isGeometric(shape)
          || ('filled' in change ? typeof change.filled !== 'boolean'
            : !Number.isFinite(change.rotation) || change.rotation < 0 || change.rotation >= 360)) {
          throw new Error('Invalid shape appearance edit');
        }
        shapes.set(shape.id, { ...shape, data: { ...shape.data, ...change } });
        break;
      }
      case 'ActionUndone':
      case 'ActionRedone': {
        const { id, shape, beforeId } = event.payload;
        if (event.schemaVersion !== 3 || typeof id !== 'string' || (shape !== null && shape?.id !== id)) {
          throw new Error('Invalid compensation');
        }
        if (shape === null) {
          if (!shapes.delete(id)) throw new Error('Missing object for compensation');
        } else if (shapes.has(id) || !beforeId) {
          shapes.set(id, shape);
        } else {
          if (!shapes.has(beforeId)) throw new Error('Missing layer anchor for compensation');
          const ordered = new Map<string, DrawingShape>();
          for (const [key, current] of shapes) {
            if (key === beforeId) ordered.set(id, shape);
            ordered.set(key, current);
          }
          shapes = ordered;
        }
        break;
      }
      default:
        throw new Error('Unknown event in catch-up page');
    }
    cursor = event.sequence;
  }
  if (cursor === start && cursor < target) throw new Error('Empty catch-up page before head');
  if (cursor === start && page.headSequence <= board.headSequence) return board;
  const drawing = [...shapes.values()];
  const strokes = drawing.flatMap(shape => shape.kind === 'STROKE' ? [positionedStroke(shape)] : []);
  return { ...board, shapes: drawing, strokes, clearSequences: newClears ?? board.clearSequences, displayedSequence: cursor,
    headSequence: Math.max(board.headSequence, page.headSequence) };
}

function positionedStroke(shape: Extract<DrawingShape, { kind: 'STROKE' }>): Stroke {
  const origin = shape.data.points[0];
  const dx = shape.x - origin.x;
  const dy = shape.y - origin.y;
  if (!dx && !dy) return shape.data;
  return { ...shape.data, points: shape.data.points.map(point => ({ x: point.x + dx, y: point.y + dy })) };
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
    subscription.addEventListener('ShapeCreated', refresh);
    subscription.addEventListener('ShapeMoved', refresh);
    subscription.addEventListener('ShapeDeleted', refresh);
    subscription.addEventListener('ShapeFillChanged', refresh);
    subscription.addEventListener('ShapeRotated', refresh);
    subscription.addEventListener('ActionUndone', refresh);
    subscription.addEventListener('ActionRedone', refresh);
    subscription.onerror = () => {
      streamReady = false;
      update({ connection: 'reconnecting' });
    };
  }

  function applyLiveBoard(board: Board, presenceEnabled = state.presenceEnabled) {
    if (board === state.board && presenceEnabled === state.presenceEnabled) return;
    update({ board, presenceEnabled, pending: canEdit(board.role) ? reconcile(state.pending, board.displayedSequence) : [] });
  }

  async function readBoard() {
    const response = await api.read();
    if (controller.signal.aborted) return;
    csrf = response.csrf;
    applyLiveBoard(response.value, response.presenceEnabled);
    connect();
  }

  async function catchUp(board: Board) {
    let target: number | undefined;
    do {
      const { value: page, csrf: token, role } = await api.catchUp(board.displayedSequence);
      if (controller.signal.aborted) return;
      csrf = token;
      // Finish the observed prefix even if more events arrive while paging.
      target ??= page.headSequence;
      board = applyPage(board, page, target);
      if (role && role !== board.role) board = { ...board, role };
      applyLiveBoard(board);
    } while (board.displayedSequence < target);
    connect();
  }

  function loseAccess(status: number) {
    stream?.close();
    stream = null;
    streamReady = false;
    csrf = null;
    wantsRead = false;
    historyToRead = null;
    update({ board: null, presenceEnabled: false, history: null, pending: [], editConflict: null, readError: status,
      connection: 'reconnecting' });
  }

  async function readHistory(selection: HistoryView) {
    try {
      const response = await api.read(selection.requested);
      // Keep token updates in request order. Only the current selection may replace the canvas.
      csrf = response.csrf;
      if (selection !== state.history) return;
      update({ history: { ...selection, phase: 'ready', displayed: response.value } });
      if (response.value.headSequence > (state.board?.displayedSequence ?? 0)) wantsRead = true;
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
      const returning = state.history?.phase === 'returning' ? state.history : null;
      try {
        if (state.board) {
          await catchUp(state.board);
        } else {
          await readBoard();
        }
        const history = returning && returning === state.history ? null : state.history;
        const connection = streamReady && !wantsRead ? 'live' : state.connection;
        if (state.readError !== null || history !== state.history || connection !== state.connection) {
          update({ readError: null, history, connection });
        }
      } catch (error) {
        if (controller.signal.aborted) return;
        csrf = null;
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
    const pending = state.pending.map(item => item.key === entry.key ? entry : item);
    update({ pending: reconcile(pending, state.board?.displayedSequence ?? 0) });
  }

  async function submit(action: PendingAction, isRetry: boolean) {
    updatePending({ ...action, phase: 'saving' });
    let sent = false;
    try {
      if (isRetry || !csrf) await readBoard();
      if (!csrf || !canEdit(state.board?.role)) throw new Error('The board cannot accept this action.');
      sent = true;
      const receipt = action.kind === 'clear' ? await api.clear(action.key, csrf)
        : action.kind === 'shape' ? await api.editShape(action.edit, action.key, csrf)
        : action.kind === 'compensation' ? await api.compensate(action.direction, action.key, csrf)
        : await api.save(action.stroke, action.key, csrf);
      csrf = receipt.csrf;
      updatePending({ ...action, phase: 'accepted', sequence: receipt.value.sequence, hidePreview: false });
      wantsRead = true;
      return true;
    } catch (error) {
      if ((action.kind === 'shape' || action.kind === 'compensation') && error instanceof BoardHttpError && error.status === 409) {
        const message = action.kind === 'shape' ? 'Edit could not be applied.'
          : action.direction === 'undo' ? 'Undo is unavailable for your latest action.' : 'Redo is unavailable.';
        update({ pending: state.pending.filter(entry => entry.key !== action.key), editConflict: message });
        wantsRead = true;
        return true;
      }
      const rejected = error instanceof BoardHttpError && error.status >= 400 && error.status < 500;
      const phase = !sent || rejected ? 'failed' : 'unconfirmed';
      updatePending({ ...action, phase, hidePreview: action.hidePreview || phase === 'unconfirmed' });
      return false;
    }
  }

  function enqueue(action: BoardAction) {
    update({ editConflict: null, pending: [...state.pending, { ...action, key: crypto.randomUUID(), phase: 'queued' }] });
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
      if (!csrf) await readBoard();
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
  const periodic = window.setInterval(() => {
    if (state.board) refresh();
  }, 2000);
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
      if (state.board && canEdit(state.board.role) && !state.history && !state.pending.some(action => action.kind === 'clear')) {
        enqueue({ kind: 'stroke', stroke });
      }
    },
    editShape(edit: ShapeEdit) {
      if (state.board && canEdit(state.board.role) && !state.history && !state.pending.some(action => action.kind === 'clear')) {
        enqueue({ kind: 'shape', edit });
      }
    },
    clear() {
      if (state.board && canEdit(state.board.role) && state.board.shapes.length && !state.history && !state.pending.length) {
        enqueue({ kind: 'clear' });
      }
    },
    compensate(direction: UndoDirection) {
      if (canEdit(state.board?.role) && !state.history && !state.pending.length) {
        enqueue({ kind: 'compensation', direction });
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
      window.clearInterval(periodic);
      stream?.close();
    },
  };
}
