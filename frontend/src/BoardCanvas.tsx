import type Konva from 'konva';
import 'konva/lib/shapes/Circle';
import 'konva/lib/shapes/Line';
import { memo, useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react';
import { Circle, Group, Layer, Line, Stage } from 'react-konva/lib/ReactKonvaCore.js';
import type { Point, Stroke } from './board-api';
import { activateOnTouchEnd } from './touch-activation';
import { WorkspaceIcon } from './WorkspaceIcon';
import penDark from './assets/pen-dark.svg';
import penLight from './assets/pen-light.svg';

const initialFrame = { width: 1440, height: 900 };
const initialCenter = { x: initialFrame.width / 2, y: initialFrame.height / 2 };
const keyboardPanStep = 80;
const arrowDirections: Record<string, Point | undefined> = {
  ArrowLeft: { x: -1, y: 0 },
  ArrowRight: { x: 1, y: 0 },
  ArrowUp: { x: 0, y: -1 },
  ArrowDown: { x: 0, y: 1 },
};
const penColor = '#285fc8';
const penWidth = 8;

type Props = {
  strokes: Stroke[];
  pending: { key: string; stroke: Stroke }[];
  editable: boolean;
  dark: boolean;
  emptyHint?: string;
  onStroke: (stroke: Stroke) => void;
};

type Draft = { kind: 'draw'; pointerId: number; points: Point[] };
type Pan = { kind: 'pan'; pointerId: number; previous: Point };

const DrawnStroke = memo(function DrawnStroke({ stroke }: { stroke: Stroke }) {
  if (stroke.points.length === 1) {
    const [point] = stroke.points;
    return <Circle x={point.x} y={point.y} radius={stroke.width / 2} fill={stroke.color} />;
  }
  return <Line points={stroke.points.flatMap(({ x, y }) => [x, y])} stroke={stroke.color}
    strokeWidth={stroke.width} lineCap="round" lineJoin="round" />;
});

export function BoardCanvas({ strokes, pending, editable, dark, emptyHint, onStroke }: Props) {
  const surface = useRef<HTMLDivElement>(null);
  const preview = useRef<Konva.Line>(null);
  const gesture = useRef<Draft | Pan | null>(null);
  const [gestureKind, setGestureKind] = useState<'draw' | 'pan' | null>(null);
  const [tool, setTool] = useState<'pen' | 'hand'>('pen');
  const [spaceHeld, setSpaceHeld] = useState(false);
  const [size, setSize] = useState({ width: 0, height: 0 });
  const [center, setCenter] = useState(initialCenter);
  const canDraw = editable && tool === 'pen';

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
    // A draft must use one input transform throughout its gesture.
    if (gesture.current?.kind === 'draw') clearGesture();
  }, [canDraw, size]);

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

  const scale = Math.min(size.width / initialFrame.width, size.height / initialFrame.height);
  const left = size.width / 2 - center.x * scale;
  const top = size.height / 2 - center.y * scale;

  function shiftView(x: number, y: number) {
    setCenter(current => ({ x: current.x + x / scale, y: current.y + y / scale }));
  }

  function navigate(event: KeyboardEvent<HTMLDivElement>) {
    const direction = arrowDirections[event.key];
    if (!direction || event.altKey || event.ctrlKey || event.metaKey || !scale) return;
    event.preventDefault();
    if (gesture.current) return;
    shiftView(direction.x * keyboardPanStep, direction.y * keyboardPanStep);
  }

  function addPoint(event: PointerEvent<HTMLDivElement>, active: Draft) {
    const rect = event.currentTarget.getBoundingClientRect();
    const point = {
      x: (event.clientX - rect.left - left) / scale,
      y: (event.clientY - rect.top - top) / scale,
    };
    const previous = active.points.at(-1);
    if (previous?.x === point.x && previous.y === point.y) return;
    active.points.push(point);
    preview.current?.points(active.points.flatMap(({ x, y }) => [x, y]));
  }

  function begin(event: PointerEvent<HTMLDivElement>) {
    if (!scale || !event.isPrimary || event.button !== 0 || gesture.current) return;
    event.currentTarget.focus({ preventScroll: true });
    event.currentTarget.setPointerCapture(event.pointerId);
    if (!canDraw || (spaceHeld && event.pointerType === 'mouse')) {
      gesture.current = { kind: 'pan', pointerId: event.pointerId, previous: { x: event.clientX, y: event.clientY } };
      setGestureKind('pan');
      return;
    }
    const active: Draft = { kind: 'draw', pointerId: event.pointerId, points: [] };
    gesture.current = active;
    setGestureKind('draw');
    addPoint(event, active);
  }

  function panTo(event: PointerEvent<HTMLDivElement>, active: Pan) {
    const next = { x: event.clientX, y: event.clientY };
    if (scale && (next.x !== active.previous.x || next.y !== active.previous.y)) {
      shiftView(active.previous.x - next.x, active.previous.y - next.y);
    }
    active.previous = next;
  }

  function move(event: PointerEvent<HTMLDivElement>) {
    const active = gesture.current;
    if (active?.pointerId !== event.pointerId) return;
    if (active.kind === 'pan') panTo(event, active);
    else addPoint(event, active);
  }

  function finish(event: PointerEvent<HTMLDivElement>) {
    const active = gesture.current;
    if (active?.pointerId !== event.pointerId) return;
    if (active.kind === 'pan') panTo(event, active);
    else if (canDraw) addPoint(event, active);
    clearGesture();
    if (active.kind === 'draw' && canDraw) onStroke({ points: active.points, color: penColor, width: penWidth });
  }

  function clearGesture() {
    gesture.current = null;
    preview.current?.points([]);
    setGestureKind(null);
  }

  function cancel(event: PointerEvent<HTMLDivElement>) {
    if (gesture.current?.pointerId === event.pointerId) clearGesture();
  }

  function resetView() {
    clearGesture();
    setCenter(initialCenter);
  }

  const cursor = gestureKind === 'pan' ? 'grabbing' : (gestureKind === 'draw' || (canDraw && !spaceHeld))
    ? 'crosshair' : 'grab';
  const hint = emptyHint && editable && tool === 'hand' ? 'Select Pen to draw' : emptyHint;

  return (
    <>
      <div ref={surface} className="drawing-surface" role="region" aria-label="Whiteboard canvas"
        aria-description={editable ? 'Use arrow keys to pan. Hold Space and drag with the mouse to pan.' : 'Drag or use arrow keys to pan.'}
        tabIndex={0} onKeyDown={navigate} onPointerDown={begin} onPointerMove={move} onPointerUp={finish}
        onPointerCancel={cancel} onLostPointerCapture={cancel}
        style={{ cursor, backgroundPosition: `${(initialCenter.x - center.x) * scale}px ${(initialCenter.y - center.y) * scale}px` }}>
        <div className="canvas-ink" role="img"
          aria-label={`Whiteboard drawing, ${strokes.length} ${strokes.length === 1 ? 'stroke' : 'strokes'}`}>
          {scale > 0 && <Stage width={size.width} height={size.height} listening={false}>
            <Layer listening={false}>
              <Group x={left} y={top} scaleX={scale} scaleY={scale}>
                {strokes.map((stroke, index) => <DrawnStroke key={index} stroke={stroke} />)}
                {pending.map(({ key, stroke }) => <DrawnStroke key={key} stroke={stroke} />)}
                <Line ref={preview} points={[]} stroke={penColor} strokeWidth={penWidth}
                  lineCap="round" lineJoin="round" />
              </Group>
            </Layer>
          </Stage>}
        </div>
        {hint && gestureKind !== 'draw' && <p className="board-hint">{hint}</p>}
      </div>
      <div className="canvas-controls frost" role="group" aria-label="Canvas controls">
        {editable && <>
          <button type="button" className="icon-target canvas-tool" aria-label="Pen" aria-pressed={tool === 'pen'}
            title="Pen" onClick={() => setTool('pen')} onTouchEnd={event => activateOnTouchEnd(event, () => setTool('pen'))}>
            <span className="icon-surface"><img src={dark ? penDark : penLight} alt="" /></span>
          </button>
          <button type="button" className="icon-target canvas-tool" aria-label="Hand" title="Hand" aria-pressed={tool === 'hand'}
            onClick={() => setTool('hand')} onTouchEnd={event => activateOnTouchEnd(event, () => setTool('hand'))}>
            <span className="icon-surface"><WorkspaceIcon name="hand" /></span>
          </button>
        </>}
        <button type="button" className="icon-target" aria-label="Reset view" title="Reset view" onClick={resetView}
          onTouchEnd={event => activateOnTouchEnd(event, resetView)}>
          <span className="icon-surface"><WorkspaceIcon name="reset" /></span>
        </button>
      </div>
    </>
  );
}
