import type Konva from 'konva';
import 'konva/lib/shapes/Circle';
import 'konva/lib/shapes/Ellipse';
import 'konva/lib/shapes/Line';
import 'konva/lib/shapes/Rect';
import 'konva/lib/shapes/Text';
import { memo, useEffect, useLayoutEffect, useMemo, useRef, useState,
  type KeyboardEvent, type MouseEvent, type PointerEvent, type ReactNode } from 'react';
import { Circle, Ellipse, Group, Layer, Line, Rect, Stage, Text } from 'react-konva/lib/ReactKonvaCore.js';
import type { DrawingShape, GeometricKind, Point, ShapeEdit, Stroke } from './board-api';
import type { PresenceCursor } from './board-presence';
import { BoardTextEditor, boardTextFont, boardTextSize } from './BoardTextEditor';
import { anchorZoom, dragBounds, fromCreation, initialCamera, initialFrame, isGeometric, maxZoom, minZoom,
  normalizeRotation, previewDrawing, shapeCenter,
  type Bounds, type DrawingPreview } from './drawing-tools';
import { DrawingStyleControls, defaultOutlineWidth, drawingColors, outlineWidths, penWidths } from './DrawingStyleControls';
import { PenPath } from './pen-path';
import { activateOnTouchEnd } from './touch-activation';
import { WorkspaceIcon } from './WorkspaceIcon';
import penDark from './assets/pen-dark.svg';
import penLight from './assets/pen-light.svg';

const keyboardPanStep = 80;
const arrowDirections: Record<string, Point | undefined> = {
  ArrowLeft: { x: -1, y: 0 },
  ArrowRight: { x: 1, y: 0 },
  ArrowUp: { x: 0, y: -1 },
  ArrowDown: { x: 0, y: 1 },
};
const rotationHandleGap = 26;

type Props = {
  shapes: DrawingShape[];
  pending: DrawingPreview[];
  editable: boolean;
  dark: boolean;
  emptyHint?: string;
  remoteCursors: PresenceCursor[];
  onPresencePoint?: (point: Point | null) => void;
  onStroke: (stroke: Stroke) => void;
  onShapeEdit: (edit: ShapeEdit) => void;
  onGestureChange: (active: boolean) => void;
};

type Tool = 'pen' | 'rectangle' | 'ellipse' | 'diamond' | 'text' | 'select' | 'hand';
type Gesture = { pointerId: number } & (
  | { kind: 'draw'; path: PenPath; color: string; width: number }
  | { kind: 'pan'; previous: Point }
  | { kind: 'shape'; shapeKind: GeometricKind; start: Point; color: string; outlineWidth: number }
  | { kind: 'text'; start: Point; color: string }
  | { kind: 'move'; id: string; start: Point; position: Point }
  | { kind: 'rotate'; id: string; center: Point; startingAngle: number; rotation: number }
);
type DragPreview =
  | { kind: 'shape'; shape: DrawingShape }
  | { kind: 'move'; id: string; x: number; y: number }
  | { kind: 'rotate'; id: string; rotation: number };

const toolGlyphs: { tool: Exclude<Tool, 'pen' | 'select'>; label: string }[] = [
  { tool: 'rectangle', label: 'Rectangle' }, { tool: 'ellipse', label: 'Ellipse' },
  { tool: 'diamond', label: 'Diamond' },
  { tool: 'text', label: 'Text' }, { tool: 'hand', label: 'Hand' },
];

function Control({ label, action, children, pressed, disabled }: {
  label: string; action: () => void; children: ReactNode; pressed?: boolean; disabled?: boolean;
}) {
  return <button type="button" className="icon-target canvas-tool" aria-label={label} aria-pressed={pressed}
    title={label} disabled={disabled} onClick={action} onTouchEnd={event => activateOnTouchEnd(event, action)}>
    <span className="icon-surface">{children}</span>
  </button>;
}

const DrawnStroke = memo(function DrawnStroke({ stroke }: { stroke: Stroke }) {
  if (stroke.points.length === 1) {
    const [point] = stroke.points;
    return <Circle x={point.x} y={point.y} radius={stroke.width / 2} fill={stroke.color} />;
  }
  return <Line points={stroke.points.flatMap(({ x, y }) => [x, y])} stroke={stroke.color}
    strokeWidth={stroke.width} lineCap="round" lineJoin="round" />;
});

const DrawnObject = memo(function DrawnObject({ shape, listening, hitWidth }: {
  shape: DrawingShape; listening: boolean; hitWidth?: number;
}) {
  const { id, x, y } = shape;
  const appearance = isGeometric(shape) ? {
    fill: shape.data.color,
    // Konva also uses this flag when painting its hit canvas.
    fillEnabled: shape.data.filled !== false,
    stroke: shape.data.filled === undefined ? undefined : shape.data.color,
    strokeWidth: shape.data.outlineWidth ?? defaultOutlineWidth,
    hitStrokeWidth: hitWidth,
  } : undefined;
  return <Group x={x} y={y} id={id} name="drawing-object" listening={listening}>
    {shape.kind === 'STROKE' && <Group x={-shape.data.points[0].x} y={-shape.data.points[0].y}>
      <DrawnStroke stroke={shape.data} />
    </Group>}
    {isGeometric(shape) && <Group x={shape.data.width / 2} y={shape.data.height / 2} rotation={shape.data.rotation ?? 0}>
      {shape.kind === 'RECTANGLE' && <Rect x={-shape.data.width / 2} y={-shape.data.height / 2}
        width={shape.data.width} height={shape.data.height} {...appearance} />}
      {shape.kind === 'ELLIPSE' && <Ellipse radiusX={shape.data.width / 2}
        radiusY={shape.data.height / 2} {...appearance} />}
      {shape.kind === 'DIAMOND' && <Line closed points={[
        0, -shape.data.height / 2, shape.data.width / 2, 0,
        0, shape.data.height / 2, -shape.data.width / 2, 0,
      ]} {...appearance} />}
    </Group>}
    {shape.kind === 'TEXT' && <Text text={shape.data.text} fill={shape.data.color}
      fontFamily={boardTextFont} fontSize={boardTextSize} />}
  </Group>;
});

export function BoardCanvas({ shapes, pending, editable, dark, emptyHint, onStroke, onShapeEdit,
  onGestureChange, remoteCursors, onPresencePoint }: Props) {
  const surface = useRef<HTMLDivElement>(null);
  const stage = useRef<Konva.Stage>(null);
  const world = useRef<Konva.Group>(null);
  const penPreview = useRef<Konva.Line>(null);
  const penDot = useRef<Konva.Circle>(null);
  const shapeMenu = useRef<HTMLDivElement>(null);
  const gesture = useRef<Gesture | null>(null);
  const [gestureKind, setGestureKind] = useState<Gesture['kind'] | null>(null);
  const [dragPreview, setDragPreview] = useState<DragPreview | null>(null);
  const [tool, setTool] = useState<Tool>('select');
  const [color, setColor] = useState<string>(drawingColors[0].value);
  const [penWidth, setPenWidth] = useState(8);
  const [shapeWidth, setShapeWidth] = useState(defaultOutlineWidth);
  const penDraft = gesture.current?.kind === 'draw' ? gesture.current : null;
  const showStyle = editable && tool !== 'select' && tool !== 'hand';
  const [selectedId, setSelectedId] = useState<string>();
  const [outline, setOutline] = useState<Bounds | null>(null);
  const [textDraft, setTextDraft] = useState<{ position: Point; color: string } | null>(null);
  const [menuPosition, setMenuPosition] = useState<Point | null>(null);
  const [spaceHeld, setSpaceHeld] = useState(false);
  const [size, setSize] = useState({ width: 0, height: 0 });
  const [camera, setCamera] = useState(initialCamera);
  const fit = Math.min(size.width / initialFrame.width, size.height / initialFrame.height);
  const scale = fit * camera.zoom;
  const left = size.width / 2 - camera.center.x * scale;
  const top = size.height / 2 - camera.center.y * scale;
  const visible = useMemo(() => previewDrawing(shapes, pending), [shapes, pending]);
  const committedIds = useMemo(() => new Set(shapes.map(shape => shape.id)), [shapes]);
  const selected = editable && tool === 'select' && committedIds.has(selectedId ?? '')
    ? visible.find(shape => shape.id === selectedId) : undefined;
  const geometry = isGeometric(selected) ? selected : undefined;
  const rotation = geometry && (dragPreview?.kind === 'rotate' ? dragPreview.rotation : geometry.data.rotation ?? 0);
  const center = geometry && shapeCenter(geometry);

  useLayoutEffect(() => {
    const element = surface.current!;
    const measure = () => {
      const width = element.clientWidth;
      const height = element.clientHeight;
      setSize(current => current.width === width && current.height === height ? current : { width, height });
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  useLayoutEffect(() => {
    // A draft must use one input transform and permission level throughout its gesture.
    if (gesture.current && gesture.current.kind !== 'pan') clearGesture();
    if (!editable) {
      setTextDraft(null);
      setSelectedId(undefined);
      setMenuPosition(null);
    }
  }, [editable, size]);

  useLayoutEffect(() => {
    const active = gesture.current;
    if ((active?.kind === 'move' || active?.kind === 'rotate') && !committedIds.has(active.id)) clearGesture();
    if (selectedId && !committedIds.has(selectedId)) {
      setSelectedId(undefined);
      setMenuPosition(null);
    }
  }, [committedIds, selectedId]);

  useLayoutEffect(() => {
    const group = world.current;
    const node = selected && group?.findOne((node: Konva.Node) => node.hasName('drawing-object') && node.id() === selected.id);
    setOutline(node && group ? node.getClientRect({ relativeTo: group }) : null);
  }, [selected, dragPreview, scale]);

  useLayoutEffect(() => {
    const menu = shapeMenu.current;
    if (!menu || !menuPosition) return;
    menu.style.left = `${Math.max(8, Math.min(menuPosition.x, size.width - menu.offsetWidth - 8))}px`;
    menu.style.top = `${Math.max(8, Math.min(menuPosition.y, size.height - menu.offsetHeight - 8))}px`;
    menu.querySelector('button')?.focus({ preventScroll: true });
  }, [menuPosition, size]);

  useEffect(() => {
    const element = surface.current!;
    function wheel(event: WheelEvent) {
      event.preventDefault();
      if (!fit || gesture.current) return;
      if (!event.ctrlKey) {
        const line = event.deltaMode === WheelEvent.DOM_DELTA_LINE;
        const page = event.deltaMode === WheelEvent.DOM_DELTA_PAGE;
        const dx = event.deltaX * (line ? 16 : page ? size.width : 1);
        const dy = event.deltaY * (line ? 16 : page ? size.height : 1);
        if (dx || dy) {
          setMenuPosition(null);
          setCamera(current => ({
            ...current,
            center: { x: current.center.x + dx / (fit * current.zoom), y: current.center.y + dy / (fit * current.zoom) },
          }));
        }
        return;
      }
      if (event.deltaY === 0) return;
      setMenuPosition(null);
      const rect = element.getBoundingClientRect();
      const anchor = { x: event.clientX - rect.left, y: event.clientY - rect.top };
      setCamera(current => anchorZoom(current, size, fit, anchor, event.deltaY < 0 ? 1 : -1));
    }
    element.addEventListener('wheel', wheel, { passive: false });
    return () => element.removeEventListener('wheel', wheel);
  }, [fit, size]);

  useEffect(() => {
    function pressSpace(event: globalThis.KeyboardEvent) {
      if (event.code !== 'Space' || event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return;
      if (event.target !== document.body && event.target !== surface.current) return;
      event.preventDefault();
      setSpaceHeld(true);
    }
    function releaseSpace(event: globalThis.KeyboardEvent) {
      if (event.code === 'Space') setSpaceHeld(false);
    }
    function clearSpace() { setSpaceHeld(false); }
    window.addEventListener('keydown', pressSpace);
    window.addEventListener('keyup', releaseSpace);
    window.addEventListener('blur', clearSpace);
    return () => {
      window.removeEventListener('keydown', pressSpace);
      window.removeEventListener('keyup', releaseSpace);
      window.removeEventListener('blur', clearSpace);
    };
  }, []);

  function shiftView(x: number, y: number) {
    setCamera(current => ({ ...current, center: { x: current.center.x + x / scale, y: current.center.y + y / scale } }));
  }

  function removeSelection() {
    if (!selected || gesture.current) return;
    onShapeEdit({ type: 'ShapeDeleted', id: selected.id });
    setSelectedId(undefined);
    setMenuPosition(null);
  }

  function navigate(event: KeyboardEvent<HTMLDivElement>) {
    if (event.target !== event.currentTarget) return;
    if (event.key === 'Escape') {
      clearGesture();
      setSelectedId(undefined);
      setMenuPosition(null);
      return;
    }
    if (event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10')) {
      if (geometry) {
        event.preventDefault();
        openSelectedMenu();
      }
      return;
    }
    if (event.key === 'Delete' && selected && !event.altKey && !event.ctrlKey && !event.metaKey) {
      event.preventDefault();
      removeSelection();
      return;
    }
    const direction = arrowDirections[event.key];
    if (!direction || event.altKey || event.ctrlKey || event.metaKey || !scale) return;
    event.preventDefault();
    if (gesture.current) return;
    shiftView(direction.x * keyboardPanStep, direction.y * keyboardPanStep);
  }

  function pixel(event: { clientX: number; clientY: number }) {
    const rect = surface.current!.getBoundingClientRect();
    return { x: event.clientX - rect.left, y: event.clientY - rect.top };
  }

  function worldPoint(point: Point) {
    return { x: (point.x - left) / scale, y: (point.y - top) / scale };
  }

  function reportPointer(event: PointerEvent<HTMLDivElement>) {
    if (!onPresencePoint || !scale || !event.isPrimary) return;
    const point = pixel(event);
    const inside = point.x >= 0 && point.y >= 0 && point.x < size.width && point.y < size.height;
    onPresencePoint(inside ? worldPoint(point) : null);
  }

  function addPoint(point: Point, active: Extract<Gesture, { kind: 'draw' }>) {
    active.path.add(point);
    const points = active.path.points;
    penDot.current?.setAttrs({ ...points[0], visible: points.length === 1 });
    penPreview.current?.points(points.length > 1 ? points.flatMap(({ x, y }) => [x, y]) : []);
  }

  function objectAt(screen: Point) {
    const id = stage.current?.getIntersection(screen)?.findAncestor('.drawing-object')?.id();
    if (id && committedIds.has(id)) return visible.find(shape => shape.id === id);
  }

  function showShapeMenu(event: MouseEvent<HTMLDivElement>) {
    if (!editable || !scale || gesture.current || textDraft) return;
    const screen = pixel(event);
    const object = objectAt(screen);
    if (!isGeometric(object)) return;
    event.preventDefault();
    setTool('select');
    setSelectedId(object.id);
    setMenuPosition(screen);
  }

  function openSelectedMenu() {
    if (!center || gesture.current) return;
    setMenuPosition({ x: left + center.x * scale, y: top + center.y * scale });
  }

  function closeMenu() {
    setMenuPosition(null);
    surface.current?.focus({ preventScroll: true });
  }

  function angleAt(point: Point, pivot: Point) {
    return Math.atan2(point.y - pivot.y, point.x - pivot.x) * 180 / Math.PI;
  }

  function rotateTo(active: Extract<Gesture, { kind: 'rotate' }>, point: Point) {
    if (point.x === active.center.x && point.y === active.center.y) return active.rotation;
    const turn = angleAt(point, active.center) - active.startingAngle;
    return turn === 0 ? active.rotation : normalizeRotation(active.rotation + turn);
  }

  function beginRotation(event: PointerEvent<HTMLButtonElement>) {
    event.stopPropagation();
    if (!geometry || !center || !event.isPrimary || event.button !== 0 || gesture.current) return;
    setMenuPosition(null);
    const pointerId = event.pointerId;
    gesture.current = { kind: 'rotate', id: geometry.id, pointerId, center,
      startingAngle: angleAt(worldPoint(pixel(event)), center), rotation: geometry.data.rotation ?? 0 };
    surface.current?.setPointerCapture(pointerId);
    setGestureKind('rotate');
    onGestureChange(true);
  }

  function begin(event: PointerEvent<HTMLDivElement>) {
    reportPointer(event);
    if (event.button === 0) setMenuPosition(null);
    if (!scale || !event.isPrimary || event.button !== 0 || gesture.current || textDraft) return;
    event.currentTarget.focus({ preventScroll: true });
    const pointerId = event.pointerId;
    const screen = pixel(event);
    const start = worldPoint(screen);
    if (!editable || tool === 'hand' || (spaceHeld && event.pointerType === 'mouse')) {
      gesture.current = { kind: 'pan', pointerId, previous: { x: event.clientX, y: event.clientY } };
    } else if (tool === 'select') {
      const object = objectAt(screen);
      setSelectedId(object?.id);
      if (!object) return;
      gesture.current = { kind: 'move', pointerId, id: object.id, start, position: { x: object.x, y: object.y } };
    } else if (tool === 'pen') {
      gesture.current = { kind: 'draw', pointerId, path: new PenPath(), color, width: penWidth };
      addPoint(start, gesture.current);
    } else if (tool === 'text') {
      gesture.current = { kind: 'text', pointerId, start, color };
    } else {
      gesture.current = { kind: 'shape', pointerId, shapeKind: tool === 'rectangle' ? 'RECTANGLE' : tool === 'ellipse' ? 'ELLIPSE' : 'DIAMOND',
        start, color, outlineWidth: shapeWidth };
    }
    event.currentTarget.setPointerCapture(pointerId);
    setGestureKind(gesture.current.kind);
    onGestureChange(true);
  }

  function panTo(event: PointerEvent<HTMLDivElement>, active: Extract<Gesture, { kind: 'pan' }>) {
    const next = { x: event.clientX, y: event.clientY };
    if (scale && (next.x !== active.previous.x || next.y !== active.previous.y)) {
      shiftView(active.previous.x - next.x, active.previous.y - next.y);
    }
    active.previous = next;
  }

  function movedPosition(active: Extract<Gesture, { kind: 'move' }>, point: Point) {
    return { x: active.position.x + (point.x - active.start.x), y: active.position.y + (point.y - active.start.y) };
  }

  function move(event: PointerEvent<HTMLDivElement>) {
    reportPointer(event);
    const active = gesture.current;
    if (active?.pointerId !== event.pointerId) return;
    const point = worldPoint(pixel(event));
    switch (active.kind) {
      case 'pan':
        panTo(event, active);
        break;
      case 'draw':
        addPoint(point, active);
        break;
      case 'shape':
        setDragPreview({ kind: 'shape', shape: fromCreation({ type: 'ShapeCreated', id: 'draft', kind: active.shapeKind,
          color: active.color, outlineWidth: active.outlineWidth, filled: false, ...dragBounds(active.start, point) }) });
        break;
      case 'move':
        setDragPreview({ kind: 'move', id: active.id, ...movedPosition(active, point) });
        break;
      case 'rotate':
        setDragPreview({ kind: 'rotate', id: active.id, rotation: rotateTo(active, point) });
        break;
    }
  }

  function finish(event: PointerEvent<HTMLDivElement>) {
    if (event.isPrimary && event.pointerType === 'touch') onPresencePoint?.(null);
    else reportPointer(event);
    const active = gesture.current;
    if (active?.pointerId !== event.pointerId) return;
    const point = worldPoint(pixel(event));
    clearGesture();
    if (active.kind === 'pan') {
      panTo(event, active);
      return;
    }
    if (!editable) return;
    switch (active.kind) {
      case 'draw':
        active.path.add(point);
        onStroke({ points: active.path.points, color: active.color, width: active.width });
        break;
      case 'shape': {
        const bounds = dragBounds(active.start, point);
        if (bounds.width * scale >= 3 && bounds.height * scale >= 3) {
          onShapeEdit({ type: 'ShapeCreated', id: crypto.randomUUID(), kind: active.shapeKind,
            color: active.color, outlineWidth: active.outlineWidth, filled: false, ...bounds });
          setTool('select');
        }
        break;
      }
      case 'text':
        setTextDraft({ position: active.start, color: active.color });
        break;
      case 'move': {
        const position = movedPosition(active, point);
        if (committedIds.has(active.id) && (position.x !== active.position.x || position.y !== active.position.y)) {
          onShapeEdit({ type: 'ShapeMoved', id: active.id, ...position });
        }
        break;
      }
      case 'rotate': {
        const next = rotateTo(active, point);
        if (committedIds.has(active.id) && next !== active.rotation) {
          onShapeEdit({ type: 'ShapeRotated', id: active.id, rotation: next });
        }
        break;
      }
    }
  }

  function clearGesture() {
    gesture.current = null;
    penPreview.current?.points([]);
    penDot.current?.hide();
    setDragPreview(null);
    setGestureKind(null);
    onGestureChange(false);
  }

  function cancel(event: PointerEvent<HTMLDivElement>) {
    if (gesture.current?.pointerId === event.pointerId) clearGesture();
  }

  function chooseTool(next: Tool) {
    clearGesture();
    setSelectedId(undefined);
    setMenuPosition(null);
    setTool(next);
  }

  function buttonZoom(direction: 1 | -1) {
    clearGesture();
    setMenuPosition(null);
    setCamera(current => anchorZoom(current, size, fit, { x: size.width / 2, y: size.height / 2 }, direction));
  }

  function resetView() {
    clearGesture();
    setMenuPosition(null);
    setCamera(initialCamera);
  }

  function closeText() {
    setTextDraft(null);
    surface.current?.focus({ preventScroll: true });
  }

  const cursor = gestureKind === 'pan' ? 'grabbing' : gestureKind === 'move' ? 'move'
    : gestureKind === 'rotate' ? 'grabbing'
      : !editable || tool === 'hand' || spaceHeld ? 'grab' : tool === 'select' ? 'default' : 'crosshair';
  const handleAngle = (rotation ?? 0) * Math.PI / 180;
  const handleDistance = geometry && geometry.data.height * scale / 2 + rotationHandleGap;
  const hint = emptyHint && editable && (tool === 'hand' || tool === 'select') ? 'Select Pen to draw' : emptyHint;
  const strokeCount = shapes.filter(shape => shape.kind === 'STROKE').length;
  const shapeCount = shapes.length - strokeCount;
  const drawingLabel = `Whiteboard drawing, ${strokeCount} ${strokeCount === 1 ? 'stroke' : 'strokes'}`
    + (shapeCount ? `, ${shapeCount} ${shapeCount === 1 ? 'shape' : 'shapes'}` : '');

  return (
    <>
      <div ref={surface} className="drawing-surface" role="region" aria-label="Whiteboard canvas"
        aria-description={editable ? 'Scroll or use arrow keys to pan. Use Ctrl plus wheel to zoom and Delete to remove a selected object.'
          : 'Scroll, drag, or use arrow keys to pan. Use Ctrl plus wheel to zoom.'}
        tabIndex={0} onKeyDown={navigate} onPointerDown={begin} onPointerMove={move} onPointerUp={finish}
        onContextMenu={showShapeMenu}
        onPointerLeave={event => { if (event.isPrimary) onPresencePoint?.(null); }}
        onPointerCancel={event => {
          if (event.isPrimary) onPresencePoint?.(null);
          cancel(event);
        }} onLostPointerCapture={cancel}
        style={{ cursor, backgroundPosition: `${left}px ${top}px`,
          backgroundSize: scale ? `${initialFrame.width * scale}px ${initialFrame.height * scale}px` : undefined }}>
        <div className="canvas-ink" role="img" aria-label={drawingLabel}>
          {scale > 0 && <Stage ref={stage} width={size.width} height={size.height}>
            <Layer>
              <Group ref={world} x={left} y={top} scaleX={scale} scaleY={scale}>
                {visible.map(shape => {
                  let display = shape;
                  if (dragPreview?.kind === 'move' && shape.id === dragPreview.id) {
                    display = { ...shape, x: dragPreview.x, y: dragPreview.y };
                  } else if (dragPreview?.kind === 'rotate' && shape.id === dragPreview.id && isGeometric(shape)) {
                    display = { ...shape, data: { ...shape.data, rotation: dragPreview.rotation } };
                  }
                  return <DrawnObject key={shape.id} listening={editable && committedIds.has(shape.id)} shape={display}
                    hitWidth={isGeometric(shape) && shape.data.filled === false ? Math.max(shape.data.outlineWidth ?? defaultOutlineWidth, 12 / scale) : undefined} />;
                })}
                {dragPreview?.kind === 'shape' && <DrawnObject shape={dragPreview.shape} listening={false} />}
                {selected && outline && <Rect listening={false} {...outline} stroke={dark ? '#93c5fd' : '#1d4ed8'}
                  strokeScaleEnabled={false} strokeWidth={1.5} dash={[4, 3]} />}
                {/* The gesture writes and clears the preview points directly. */}
                <Line ref={penPreview} listening={false} stroke={penDraft?.color ?? color} strokeWidth={penDraft?.width ?? penWidth}
                  lineCap="round" lineJoin="round" />
                <Circle ref={penDot} listening={false} visible={false} radius={(penDraft?.width ?? penWidth) / 2}
                  fill={penDraft?.color ?? color} />
              </Group>
            </Layer>
          </Stage>}
        </div>
        {scale > 0 && remoteCursors.length > 0 && <div className="presence-overlay" aria-hidden="true">
          {remoteCursors.map(({ id, name, point }) => (
            <div key={id} className="presence-cursor" data-testid="presence-cursor"
              style={{ left: left + point.x * scale, top: top + point.y * scale }}>
              <svg width="17" height="22" viewBox="0 0 17 22" aria-hidden="true">
                <path d="M1 1 16 12 10 13 7 20Z" />
              </svg>
              <span>{name}</span>
            </div>
          ))}
        </div>}
        {center && handleDistance !== undefined && !textDraft && !spaceHeld && gestureKind !== 'move' &&
          <div className="rotation-control" style={{
            left: left + center.x * scale + Math.sin(handleAngle) * handleDistance,
            top: top + center.y * scale - Math.cos(handleAngle) * handleDistance,
          }}>
            <button type="button" className="rotation-handle" aria-label="Rotate shape" title="Drag to rotate"
              onPointerDown={beginRotation} onClick={event => { if (event.detail === 0) openSelectedMenu(); }}>
              <WorkspaceIcon name="rotate" />
            </button>
            {gestureKind === 'rotate' && <span className="rotation-angle">{Math.round(rotation || 0) % 360}°</span>}
          </div>}
        {geometry && menuPosition && <div ref={shapeMenu} className="shape-menu" role="group" aria-label="Shape options"
          onPointerDown={event => event.stopPropagation()}
          onContextMenu={event => { event.preventDefault(); event.stopPropagation(); }}
          onBlur={event => {
            if (!event.currentTarget.contains(event.relatedTarget)) setMenuPosition(null);
          }}
          onKeyDown={event => { if (event.key === 'Escape') { event.preventDefault(); closeMenu(); } }}>
          <button type="button" className="text-button" onClick={() => {
            onShapeEdit({ type: 'ShapeFillChanged', id: geometry.id, filled: geometry.data.filled === false });
            closeMenu();
          }}>{geometry.data.filled === false ? 'Fill shape' : 'Remove fill'}</button>
          {([-90, 90] as const).map(turn => <button key={turn} type="button" className="text-button" onClick={() => {
            onShapeEdit({ type: 'ShapeRotated', id: geometry.id,
              rotation: normalizeRotation((geometry.data.rotation ?? 0) + turn) });
            closeMenu();
          }}>{turn < 0 ? 'Rotate left 90°' : 'Rotate right 90°'}</button>)}
        </div>}
        {editable && textDraft && <BoardTextEditor position={{
          x: left + textDraft.position.x * scale, y: top + textDraft.position.y * scale,
        }} viewport={size} color={textDraft.color} scale={scale} onCancel={closeText} onSave={text => {
          onShapeEdit({ type: 'ShapeCreated', id: crypto.randomUUID(), kind: 'TEXT', text, color: textDraft.color, ...textDraft.position });
          closeText();
        }} />}
        {hint && !gestureKind && !textDraft && <p className="board-hint">{hint}</p>}
      </div>
      <div className="canvas-controls frost" role="group" aria-label="Canvas controls">
        {showStyle && <DrawingStyleControls color={color} onColor={setColor}
          width={tool === 'text' ? undefined : tool === 'pen'
            ? { levels: penWidths, value: penWidth, change: setPenWidth }
            : { levels: outlineWidths, value: shapeWidth, change: setShapeWidth }} />}
        {editable && <div className="canvas-control-group">
          <Control label="Select" pressed={tool === 'select'} action={() => chooseTool('select')}>
            <WorkspaceIcon name="select" />
          </Control>
          <Control label="Pen" pressed={tool === 'pen'} action={() => chooseTool('pen')}>
            <img src={dark ? penDark : penLight} alt="" />
          </Control>
          {toolGlyphs.map(({ tool: key, label }) => <Control key={key} label={label} pressed={tool === key}
            action={() => chooseTool(key)}><WorkspaceIcon name={key} /></Control>)}
          {tool === 'select' && <Control label="Delete selection" disabled={!selected} action={removeSelection}>
            <WorkspaceIcon name="clear" />
          </Control>}
          {geometry && <Control label="Shape options" action={openSelectedMenu}>
            <WorkspaceIcon name="more" />
          </Control>}
        </div>}
        <div className="canvas-control-group">
          <Control label="Zoom out" disabled={!fit || camera.zoom <= minZoom} action={() => buttonZoom(-1)}>
            <WorkspaceIcon name="zoomOut" />
          </Control>
          <Control label="Zoom in" disabled={!fit || camera.zoom >= maxZoom} action={() => buttonZoom(1)}>
            <WorkspaceIcon name="zoomIn" />
          </Control>
          <Control label="Reset view" action={resetView}><WorkspaceIcon name="reset" /></Control>
        </div>
      </div>
    </>
  );
}
