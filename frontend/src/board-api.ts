import { authenticatedFetch } from './account-api';

export type Point = { x: number; y: number };
export type Stroke = { points: Point[]; color: string; width: number };

export type BoardRole = 'OWNER' | 'EDITOR' | 'VIEWER';
export type UndoDirection = 'undo' | 'redo';

export type ActivityPage = {
  entries: { sequence: number; type: string; actor: string | null; recordedAt: string | null;
    inherited: boolean; targetSequence: number | null }[];
  nextBeforeSequence: number | null;
};

export function canEdit(role?: BoardRole) {
  return role === 'OWNER' || role === 'EDITOR';
}

export type GeometricKind = 'RECTANGLE' | 'ELLIPSE' | 'DIAMOND';

export type GeometricShape = { id: string; kind: GeometricKind; x: number; y: number;
  data: { width: number; height: number; color: string; filled?: boolean; rotation?: number; outlineWidth?: number } };

export type DrawingShape =
  | { id: string; kind: 'STROKE'; x: number; y: number; data: Stroke }
  | GeometricShape
  | { id: string; kind: 'TEXT'; x: number; y: number; data: { text: string; color: string } };

export type ShapeEdit =
  | { type: 'ShapeCreated'; id: string; kind: GeometricKind; x: number; y: number;
      width: number; height: number; color: string; filled?: boolean; outlineWidth?: number }
  | { type: 'ShapeCreated'; id: string; kind: 'TEXT'; x: number; y: number; text: string; color: string }
  | { type: 'ShapeMoved'; id: string; x: number; y: number }
  | { type: 'ShapeFillChanged'; id: string; filled: boolean }
  | { type: 'ShapeRotated'; id: string; rotation: number }
  | { type: 'ShapeDeleted'; id: string };

export type Board = {
  strokes: Stroke[];
  shapes: DrawingShape[];
  role: BoardRole;
  name?: string;
  headSequence: number;
  displayedSequence: number;
  clearSequences?: number[];
  parentBoardId?: string | null;
  forkedAtSequence?: number | null;
};

export type CatchUpPage = {
  headSequence: number;
  events: (
    | { sequence: number; type: 'StrokeAdded'; payload: Stroke }
    | { sequence: number; type: 'BoardCleared'; payload: Record<string, never> }
    | { sequence: number; schemaVersion: 2; type: 'ShapeCreated'; payload: Exclude<DrawingShape, { kind: 'STROKE' }> }
    | { sequence: number; schemaVersion: 2; type: 'ShapeMoved'; payload: { id: string; x: number; y: number } }
    | { sequence: number; schemaVersion: 2; type: 'ShapeFillChanged'; payload: { id: string; filled: boolean } }
    | { sequence: number; schemaVersion: 2; type: 'ShapeRotated'; payload: { id: string; rotation: number } }
    | { sequence: number; schemaVersion: 2; type: 'ShapeDeleted'; payload: { id: string } }
    | { sequence: number; schemaVersion: 3; type: 'ActionUndone' | 'ActionRedone';
      payload: { targetSequence: number; id: string; shape: DrawingShape | null; beforeId?: string } }
  )[];
};

export class BoardHttpError extends Error {
  constructor(readonly status: number) {
    super(`Board request returned HTTP ${status}`);
  }
}

export function boardApi(boardId: string, signal: AbortSignal) {
  const url = `/boards/${encodeURIComponent(boardId)}`;
  const csrfHeader = 'X-CSRF-TOKEN';

  async function request<T>(path = '', init: RequestInit = {}) {
    const response = await authenticatedFetch(url + path, { cache: 'no-store', credentials: 'same-origin', signal, ...init });
    if (!response.ok) throw new BoardHttpError(response.status);

    const value: T = await response.json();
    const role = response.headers.get('X-BOARD-ROLE');
    const currentRole: BoardRole | undefined = role === 'OWNER' || role === 'EDITOR' || role === 'VIEWER' ? role : undefined;
    return { value, csrf: response.headers.get(csrfHeader), role: currentRole,
      presenceEnabled: response.headers.get('X-BOARD-PRESENCE') === 'true' };
  }

  return {
    read: (sequence?: number) => request<Board>(sequence === undefined ? '' : `?atSequence=${sequence}`),
    catchUp: (afterSequence: number) => request<CatchUpPage>(`/catch-up?afterSequence=${afterSequence}`),
    activity: (before?: number) => request<ActivityPage>(before === undefined ? '/activity' : `/activity?beforeSequence=${before}`),
    subscribe: () => new EventSource(`${url}/events`),
    save: (stroke: Stroke, key: string, csrf: string) => request<{ sequence: number }>('/strokes', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key, [csrfHeader]: csrf },
      body: JSON.stringify(stroke),
    }),
    editShape: (edit: ShapeEdit, key: string, csrf: string) => request<{ sequence: number }>('/shape-edits', {
      method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key, [csrfHeader]: csrf },
      body: JSON.stringify(edit),
    }),
    clear: (key: string, csrf: string) => request<{ sequence: number }>('/clear', {
      method: 'POST', headers: { 'Idempotency-Key': key, [csrfHeader]: csrf },
    }),
    compensate: (direction: UndoDirection, key: string, csrf: string) => request<{ sequence: number }>(`/${direction}`, {
      method: 'POST', headers: { 'Idempotency-Key': key, [csrfHeader]: csrf },
    }),
    fork: (atSequence: number, csrf: string) => request<{ boardId: string }>('/forks', {
      method: 'POST', headers: { 'Content-Type': 'application/json', [csrfHeader]: csrf },
      body: JSON.stringify({ atSequence }),
    }),
  };
}
