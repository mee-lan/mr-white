import { expect, test } from '@playwright/test';
import { PenPath } from '../src/pen-path';

test('rounds a gently sampled bend while keeping a sharp corner and both endpoints', () => {
  const pen = new PenPath();
  const start = { x: 0, y: 0 };
  const bend = { x: 12, y: 0 };
  const corner = { x: 24, y: 6 };
  const end = { x: 24, y: -6 };

  pen.add(start);
  pen.add(start);
  expect(pen.points).toEqual([start]);
  pen.add(bend);
  pen.add(corner);
  expect(pen.points).toHaveLength(5);
  expect(pen.points).not.toContainEqual(bend);

  pen.add(end);
  expect(pen.points[0]).toEqual(start);
  expect(pen.points.at(-2)).toEqual(corner);
  expect(pen.points.at(-1)).toEqual(end);
});
