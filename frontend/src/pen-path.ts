import type { Point } from './board-api';

// Keep the current endpoint in the preview. The next sample determines whether
// to keep that point as a corner or round the turn through it.
export class PenPath {
  readonly points: Point[] = [];
  private previous?: Point;
  private endpoint?: Point;

  add(point: Point) {
    const vertex = this.endpoint;
    const previous = this.previous;
    if (vertex?.x === point.x && vertex.y === point.y) return;

    if (previous && vertex) {
      const incoming = { x: vertex.x - previous.x, y: vertex.y - previous.y };
      const outgoing = { x: point.x - vertex.x, y: point.y - vertex.y };
      const before = Math.hypot(incoming.x, incoming.y);
      const after = Math.hypot(outgoing.x, outgoing.y);
      const dot = incoming.x * outgoing.x + incoming.y * outgoing.y;
      const cross = incoming.x * outgoing.y - incoming.y * outgoing.x;
      // Round bends under 60 degrees. Straight samples and deliberate corners
      // keep their original vertices, even when sampled sparsely.
      if (dot > 0.5 * before * after && Math.abs(cross) > 0.00001 * before * after) {
        const radius = Math.min(8, before * 0.4, after * 0.4);
        const enter = { x: vertex.x - incoming.x * radius / before, y: vertex.y - incoming.y * radius / before };
        const leave = { x: vertex.x + outgoing.x * radius / after, y: vertex.y + outgoing.y * radius / after };
        const midpoint = { x: (enter.x + 2 * vertex.x + leave.x) / 4, y: (enter.y + 2 * vertex.y + leave.y) / 4 };
        this.points.pop();
        this.points.push(enter, midpoint, leave);
      }
    }

    this.previous = vertex;
    this.endpoint = point;
    this.points.push(point);
  }
}
