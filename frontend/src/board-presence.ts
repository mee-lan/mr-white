import type { Point } from './board-api';

export type PresenceMember = {
  accountId: string;
  username: string;
  tabs: { cursorId: string; cursor: Point | null }[];
};

export type PresenceCursor = { id: string; name: string; point: Point };
export type PresenceState =
  | { phase: 'connecting' | 'unavailable' | 'capacity' }
  | { phase: 'ready'; ownCursorId: string; members: PresenceMember[] };

const heartbeatMs = 10_000;
const snapshotDeadlineMs = 12_000;

function record(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}

function members(value: unknown): value is PresenceMember[] {
  return Array.isArray(value) && value.every(member => record(member) && typeof member.accountId === 'string'
    && typeof member.username === 'string' && Array.isArray(member.tabs) && member.tabs.every(tab => record(tab)
      && typeof tab.cursorId === 'string' && (tab.cursor === null || (record(tab.cursor)
        && typeof tab.cursor.x === 'number' && Number.isFinite(tab.cursor.x)
        && typeof tab.cursor.y === 'number' && Number.isFinite(tab.cursor.y)))));
}

export function startPresence(boardId: string, publish: (state: PresenceState) => void) {
  const url = new URL(`/boards/${encodeURIComponent(boardId)}/presence`, window.location.href);
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
  let stopped = false;
  let socket: WebSocket | undefined;
  let leaseId: string | undefined;
  let cursorId: string | undefined;
  let counter = 0;
  let cursorHz = 20;
  let pending: Point | null | undefined;
  let lastSent = -Infinity;
  let attempts = 0;
  let retry: number | undefined;
  let deadline: number | undefined;
  let heartbeat: number | undefined;
  let flushTimer: number | undefined;

  function flushCursor() {
    if (flushTimer !== undefined || pending === undefined || !cursorId || socket?.readyState !== WebSocket.OPEN) return;
    const interval = 1000 / cursorHz;
    flushTimer = window.setTimeout(() => {
      flushTimer = undefined;
      if (pending === undefined || !cursorId || socket?.readyState !== WebSocket.OPEN) return;
      if (socket.bufferedAmount === 0) {
        socket.send(JSON.stringify({ type: 'cursor', counter: ++counter, position: pending }));
        pending = undefined;
      }
      lastSent = performance.now();
      flushCursor();
    }, Math.max(0, lastSent + interval - performance.now()));
  }

  function sendHeartbeat() {
    if (cursorId && socket?.readyState === WebSocket.OPEN && socket.bufferedAmount === 0) {
      socket.send('{"type":"heartbeat"}');
    }
  }

  function clearConnectionTimers() {
    window.clearTimeout(deadline);
    window.clearInterval(heartbeat);
    window.clearTimeout(flushTimer);
    flushTimer = undefined;
  }

  function recover(active: WebSocket, capacity: boolean) {
    if (stopped || socket !== active) return;
    socket = undefined;
    clearConnectionTimers();
    cursorId = undefined;
    pending = undefined;
    publish({ phase: capacity ? 'capacity' : 'unavailable' });
    active.close();
    const delay = Math.min(5000, 300 * 2 ** Math.min(attempts++, 5));
    retry = window.setTimeout(connect, delay * (0.8 + Math.random() * 0.2));
  }

  function expectSnapshot(active: WebSocket) {
    window.clearTimeout(deadline);
    deadline = window.setTimeout(() => recover(active, false), snapshotDeadlineMs);
  }

  function connect() {
    const active = new WebSocket(url);
    socket = active;
    let capacity = false;
    expectSnapshot(active);
    active.onopen = () => {
      if (stopped || socket !== active) return;
      active.send(JSON.stringify({ type: 'join', leaseId }));
    };
    active.onmessage = event => {
      if (stopped || socket !== active || typeof event.data !== 'string') return;
      let message: unknown;
      try {
        message = JSON.parse(event.data);
      } catch {
        return;
      }
      if (!record(message)) return;
      if (message.type === 'joined' && !cursorId && typeof message.leaseId === 'string' && typeof message.cursorId === 'string') {
        if (leaseId !== message.leaseId) counter = 0;
        leaseId = message.leaseId;
        cursorId = message.cursorId;
        heartbeat = window.setInterval(sendHeartbeat, heartbeatMs);
        flushCursor();
      } else if (message.type === 'snapshot' && cursorId && members(message.members)
        && (message.cursorHz === 10 || message.cursorHz === 20)) {
        expectSnapshot(active);
        attempts = 0;
        cursorHz = message.cursorHz;
        publish({ phase: 'ready', ownCursorId: cursorId, members: message.members });
      } else if (message.type === 'error') {
        capacity = message.code === 'capacity';
        if (message.code === 'lease-unavailable') leaseId = undefined;
      }
    };
    active.onclose = () => recover(active, capacity);
  }

  function onVisibility() {
    if (document.visibilityState === 'visible') sendHeartbeat();
  }

  publish({ phase: 'connecting' });
  connect();
  document.addEventListener('visibilitychange', onVisibility);

  return {
    point(position: Point | null) {
      pending = position;
      flushCursor();
    },
    close() {
      stopped = true;
      window.clearTimeout(retry);
      clearConnectionTimers();
      document.removeEventListener('visibilitychange', onVisibility);
      if (socket?.readyState === WebSocket.OPEN && cursorId) {
        socket.send('{"type":"leave"}');
      }
      socket?.close();
    },
  };
}
