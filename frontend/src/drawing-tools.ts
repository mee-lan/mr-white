import type { DrawingShape, GeometricShape, Point, ShapeEdit, Stroke } from './board-api';

export type Bounds = Point & { width: number; height: number };
export type Camera = { center: Point; zoom: number };
export type Viewport = { width: number; height: number };
export type DrawingPreview = { key: string } & ({ kind: 'stroke'; stroke: Stroke } | { kind: 'shape'; edit: ShapeEdit });

export const initialFrame = { width: 1440, height: 900 };
export const minZoom = 0.5;
export const maxZoom = 4;
const zoomStep = 1.25;

export const initialCamera: Camera = {
  center: { x: initialFrame.width / 2, y: initialFrame.height / 2 }, zoom: 1,
};

export function anchorZoom(camera: Camera, viewport: Viewport, fit: number, anchor: Point, direction: 1 | -1): Camera {
  const zoom = Math.min(maxZoom, Math.max(minZoom, camera.zoom * (direction > 0 ? zoomStep : 1 / zoomStep)));
  if (!fit || zoom === camera.zoom) return camera;
  const offset = { x: anchor.x - viewport.width / 2, y: anchor.y - viewport.height / 2 };
  const shift = 1 / (fit * camera.zoom) - 1 / (fit * zoom);
  return { zoom, center: { x: camera.center.x + offset.x * shift, y: camera.center.y + offset.y * shift } };
}

export function dragBounds(start: Point, end: Point): Bounds {
  return { x: Math.min(start.x, end.x), y: Math.min(start.y, end.y),
    width: Math.abs(end.x - start.x), height: Math.abs(end.y - start.y) };
}

export function fromCreation(edit: Extract<ShapeEdit, { type: 'ShapeCreated' }>): DrawingShape {
  const { id, x, y, color } = edit;
  if (edit.kind === 'TEXT') return { id, kind: edit.kind, x, y, data: { text: edit.text, color } };
  return { id, kind: edit.kind, x, y, data: { width: edit.width, height: edit.height, color, filled: edit.filled, outlineWidth: edit.outlineWidth } };
}

export function isGeometric(shape: DrawingShape | undefined): shape is GeometricShape {
  return shape?.kind === 'RECTANGLE' || shape?.kind === 'ELLIPSE' || shape?.kind === 'DIAMOND';
}

export function normalizeRotation(degrees: number) {
  return ((degrees % 360) + 360) % 360;
}

export function shapeCenter(shape: GeometricShape): Point {
  return { x: shape.x + shape.data.width / 2, y: shape.y + shape.data.height / 2 };
}

export function previewDrawing(committed: DrawingShape[], pending: DrawingPreview[]) {
  if (!pending.length) return committed;
  const drawing = new Map(committed.map(shape => [shape.id, shape]));
  for (const entry of pending) {
    if (entry.kind === 'stroke') {
      const { x, y } = entry.stroke.points[0];
      drawing.set(entry.key, { id: entry.key, kind: 'STROKE', x, y, data: entry.stroke });
      continue;
    }
    const { edit } = entry;
    switch (edit.type) {
      case 'ShapeCreated':
        if (!drawing.has(edit.id)) drawing.set(edit.id, fromCreation(edit));
        break;
      case 'ShapeMoved': {
        const shape = drawing.get(edit.id);
        if (shape) drawing.set(shape.id, { ...shape, x: edit.x, y: edit.y });
        break;
      }
      case 'ShapeDeleted':
        drawing.delete(edit.id);
        break;
      case 'ShapeFillChanged':
      case 'ShapeRotated': {
        const shape = drawing.get(edit.id);
        if (isGeometric(shape)) {
          const change = edit.type === 'ShapeFillChanged' ? { filled: edit.filled } : { rotation: edit.rotation };
          drawing.set(shape.id, { ...shape, data: { ...shape.data, ...change } });
        }
        break;
      }
    }
  }
  return [...drawing.values()];
}
