import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { performance } from 'node:perf_hooks';
import { chromium } from '../../frontend/node_modules/playwright/index.mjs';

const fixture = JSON.parse(readFileSync(process.argv[2], 'utf8'));
const password = process.env.WHITEBOARD_BENCH_PASSWORD;
const browser = await chromium.launch({ headless: true });
const samples = [];
const contexts = [];
async function signedIn(username) {
  const context = await browser.newContext({ baseURL: fixture.proxy, viewport: { width: 1440, height: 900 } });
  contexts.push(context);
  let csrf = await context.request.get('/auth/csrf');
  const login = await context.request.post('/auth/login', {
    headers: { 'X-CSRF-TOKEN': csrf.headers()['x-csrf-token'] }, data: { username, password },
  });
  if (login.status() !== 204) throw new Error(`Probe login returned ${login.status()}`);
  return context;
}
async function post(context, path, body, key) {
  const token = await context.request.get('/auth/csrf');
  return context.request.post(path, {
    headers: { 'X-CSRF-TOKEN': token.headers()['x-csrf-token'], ...(key ? { 'Idempotency-Key': key } : {}) },
    ...(body ? { data: body } : {}),
  });
}
try {
  const owner = await signedIn('bench000');
  const viewer = await signedIn('lee');
  const created = await post(owner, '/boards', { name: 'Capacity browser probe' });
  if (created.status() !== 201) throw new Error(`Probe create returned ${created.status()}`);
  const board = (await created.json()).boardId;
  const invitation = await post(owner, `/boards/${board}/invitations`, { kind: 'USERNAME', username: 'lee', role: 'VIEWER' });
  if (invitation.status() !== 201) throw new Error('Probe invitation failed');
  const accepted = await post(viewer, `/boards/invitations/${(await invitation.json()).invitationId}/accept`);
  if (accepted.status() !== 200) throw new Error('Probe invitation acceptance failed');
  const denied = await post(viewer, `/boards/${board}/strokes`, { points: [{ x: 1, y: 1 }], color: '#123456', width: 2 }, randomUUID());
  if (denied.status() !== 403) throw new Error('Viewer mutation was not denied');
  const page = await viewer.newPage();
  await page.goto(`/workspace/${board}`);
  await page.getByRole('img', { name: 'Whiteboard drawing, 0 strokes', exact: true }).waitFor();
  for (let sample = 0; sample < 22; sample++) {
    const rgb = { r: 40 + sample, g: 90 + sample, b: 160 + sample };
    const color = '#' + Object.values(rgb).map(n => n.toString(16).padStart(2, '0')).join('');
    const token = await owner.request.get(`/boards/${board}`);
    const epochMs = Date.now();
    const start = performance.now();
    const saved = await owner.request.post(`/boards/${board}/strokes`, {
      headers: { 'X-CSRF-TOKEN': token.headers()['x-csrf-token'], 'Idempotency-Key': randomUUID() },
      data: { points: [{ x: 450, y: 300 + sample * 15 }, { x: 800, y: 300 + sample * 15 }], color, width: 8 },
    });
    if (saved.status() !== 201) throw new Error(`Probe save returned ${saved.status()}`);
    await page.waitForFunction(({ r, g, b, count }) => {
      const ink = document.querySelector('.canvas-ink');
      const label = `Whiteboard drawing, ${count} ${count === 1 ? 'stroke' : 'strokes'}`;
      if (ink?.getAttribute('aria-label') !== label) return false;
      for (const canvas of ink.querySelectorAll('canvas')) {
        const context = canvas.getContext('2d');
        if (!context) continue;
        const pixels = context.getImageData(0, 0, canvas.width, canvas.height).data;
        for (let i = 0; i < pixels.length; i += 4) {
          if (pixels[i] === r && pixels[i+1] === g && pixels[i+2] === b && pixels[i+3] > 200) return true;
        }
      }
      return false;
    }, { ...rgb, count: sample + 1 }, { polling: 'raf', timeout: 20_000 });
    if (sample >= 2) samples.push({ started_epoch_ms: epochMs, request_to_verified_canvas_ms: performance.now() - start });
  }
  const forked = await post(owner, `/boards/${board}/forks`, { atSequence: 10 });
  if (forked.status() !== 201) throw new Error('Historical fork failed');
  const child = (await forked.json()).boardId;
  const childRead = await owner.request.get(`/boards/${child}`);
  const childBody = await childRead.json();
  if (childBody.headSequence !== 10 || childBody.shapes.length !== 10) throw new Error('Fork prefix differs');
  const childSaved = await owner.request.post(`/boards/${child}/strokes`, {
    headers: { 'X-CSRF-TOKEN': childRead.headers()['x-csrf-token'], 'Idempotency-Key': randomUUID() },
    data: { points: [{ x: 1, y: 2 }], color: '#123456', width: 2 },
  });
  if (childSaved.status() !== 201) throw new Error('Independent fork edit failed');
  const parent = await (await owner.request.get(`/boards/${board}`)).json();
  if (parent.headSequence !== 22 || parent.shapes.length !== 22) throw new Error('Fork edit altered parent');
  const historical = await (await owner.request.get(`/boards/${board}?atSequence=10`)).json();
  if (historical.displayedSequence !== 10 || historical.shapes.length !== 10) throw new Error('Historical prefix differs');
  const sorted = samples.map(s => s.request_to_verified_canvas_ms).sort((a, b) => a-b);
  const result = { samples, warmup: 2, count: samples.length, browser: browser.version(), p50_ms: sorted[9], p95_ms: sorted[18],
    p99_ms: sorted[19], verified: true, boundary: 'API dispatch through Nginx to viewer DOM count and exact canvas pixel color; includes Playwright/RAF polling',
    account_invitation_viewer_permissions_history_and_fork_verified: true };
  writeFileSync(join(dirname(fixture.report), 'browser.json'), JSON.stringify(result, null, 2));
} finally {
  for (const context of contexts) await context.close();
  await browser.close();
}
