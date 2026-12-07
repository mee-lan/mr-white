import type Konva from 'konva';
import 'konva/lib/shapes/Circle';
import 'konva/lib/shapes/Line';
import { useLayoutEffect, useRef, useState, type PointerEvent } from 'react';
import { Circle, Group, Layer, Line, Stage } from 'react-konva/lib/ReactKonvaCore.js';
import type { Point, Stroke } from './board-api';

const boardWidth = 1440;
const boardHeight = 900;
const penColor = '#285fc8';
const penWidth = 8;

type Props = {
  strokes: Stroke[];
  pending?: Stroke;
  canDraw: boolean;
  emptyHint?: string;
  onStroke: (stroke: Stroke) => void;
};

type Draft = { pointerId: number; points: Point[] };

function DrawnStroke({ stroke, provisional = false }: { stroke: Stroke; provisional?: boolean }) {
  if (stroke.points.length === 1) {
    const [point] = stroke.points;
    return <Circle x={point.x} y={point.y} radius={stroke.width / 2} fill={stroke.color}
      opacity={provisional ? 0.65 : 1} />;
  }
  return <Line points={stroke.points.flatMap(({ x, y }) => [x, y])} stroke={stroke.color}
    strokeWidth={stroke.width} lineCap="round" lineJoin="round"
    dash={provisional ? [12, 8] : undefined} opacity={provisional ? 0.65 : 1} />;
}

export function BoardCanvas({ strokes, pending, canDraw, emptyHint, onStroke }: Props) {
  const surface = useRef<HTMLDivElement>(null);
  const preview = useRef<Konva.Line>(null);
  const draft = useRef<Draft | null>(null);
  const [drawing, setDrawing] = useState(false);
  const [size, setSize] = useState({ width: 0, height: 0 });

  useLayoutEffect(() => {
    const element = surface.current!;
    const measure = () => setSize({ width: element.clientWidth, height: element.clientHeight });
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  const scale = Math.min(size.width / boardWidth, size.height / boardHeight);
  const width = boardWidth * scale;
  const height = boardHeight * scale;
  const left = (size.width - width) / 2;
  const top = (size.height - height) / 2;

  function addPoint(event: PointerEvent<HTMLDivElement>, active: Draft) {
    const rect = event.currentTarget.getBoundingClientRect();
    const point = {
      x: Math.max(0, Math.min(boardWidth, (event.clientX - rect.left) / scale)),
      y: Math.max(0, Math.min(boardHeight, (event.clientY - rect.top) / scale)),
    };
    const previous = active.points.at(-1);
    if (previous?.x === point.x && previous.y === point.y) return;
    active.points.push(point);
    preview.current?.points(active.points.flatMap(({ x, y }) => [x, y]));
  }

  function begin(event: PointerEvent<HTMLDivElement>) {
    if (!canDraw || !scale || !event.isPrimary || event.button !== 0 || draft.current) return;
    event.currentTarget.setPointerCapture(event.pointerId);
    const active = { pointerId: event.pointerId, points: [] };
    draft.current = active;
    setDrawing(true);
    addPoint(event, active);
  }

  function move(event: PointerEvent<HTMLDivElement>) {
    const active = draft.current;
    if (active?.pointerId === event.pointerId) addPoint(event, active);
  }

  function finish(event: PointerEvent<HTMLDivElement>) {
    const active = draft.current;
    if (active?.pointerId !== event.pointerId) return;
    if (canDraw) addPoint(event, active);
    clearDraft();
    if (canDraw) onStroke({ points: active.points, color: penColor, width: penWidth });
  }

  function clearDraft() {
    draft.current = null;
    preview.current?.points([]);
    setDrawing(false);
  }

  function cancel(event: PointerEvent<HTMLDivElement>) {
    if (draft.current?.pointerId === event.pointerId) clearDraft();
  }

  return (
    <div ref={surface} className="drawing-surface" role="img"
      aria-label={`Whiteboard drawing, ${strokes.length} ${strokes.length === 1 ? 'stroke' : 'strokes'}`}>
      {scale > 0 && <>
        <Stage width={size.width} height={size.height} listening={false}>
          <Layer listening={false}>
            <Group x={left} y={top} scaleX={scale} scaleY={scale}
              clipX={0} clipY={0} clipWidth={boardWidth} clipHeight={boardHeight}>
              {strokes.map((stroke, index) => <DrawnStroke key={index} stroke={stroke} />)}
              {pending && <DrawnStroke stroke={pending} provisional />}
              <Line ref={preview} points={[]} stroke={penColor} strokeWidth={penWidth}
                lineCap="round" lineJoin="round" />
            </Group>
          </Layer>
        </Stage>
        <div className="canvas-input" data-enabled={canDraw} style={{ left, top, width, height }}
          onPointerDown={begin} onPointerMove={move} onPointerUp={finish}
          onPointerCancel={cancel} onLostPointerCapture={cancel} />
      </>}
      {emptyHint && !drawing && <p className="board-hint">{emptyHint}</p>}
    </div>
  );
}
