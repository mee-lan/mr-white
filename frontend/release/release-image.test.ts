import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { expect, test, type APIRequestContext, type APIResponse, type Page } from '@playwright/test';

const root = fileURLToPath(new URL('../..', import.meta.url));
const profile = process.env.WHITEBOARD_SMOKE_PROFILE!;
const stroke = { points: [{ x: 10, y: 10 }, { x: 10, y: 30 }], color: '#0000ff', width: 4 };
const upstreamHeader = 'x-whiteboard-demo-upstream';

function servingUpstream(attempts: string | null | undefined) {
  return attempts?.split(',').at(-1)?.trim();
}

function compose(...args: string[]) {
  return execFileSync('docker', ['compose', '-f', 'compose.demo.yaml', '-p', process.env.WHITEBOARD_SMOKE_PROJECT!,
    '--profile', profile, ...args], { cwd: root, encoding: 'utf8', timeout: 65_000 }).trim();
}

async function register(page: Page, username: string) {
  const result = await page.goto('/register');
  expect(result?.status()).toBe(200);
  await page.getByLabel('Username').fill(username);
  await page.getByLabel('Password').fill(randomUUID());
  await page.getByRole('button', { name: 'Create account', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'My boards' })).toBeVisible();
}

async function post(api: APIRequestContext, path: string, data: object, key?: string) {
  const csrf = await api.get('/auth/csrf');
  expect(csrf.status()).toBe(204);
  const token = csrf.headers()['x-csrf-token'];
  expect(Boolean(token), 'CSRF bootstrap returned a token header').toBe(true);
  return api.post(path, { data, headers: {
    'X-CSRF-TOKEN': token,
    ...(key ? { 'Idempotency-Key': key } : {}),
  } });
}

function expectStatus(response: APIResponse, status: number, operation: string) {
  const upstream = response.headers()[upstreamHeader] ?? 'direct';
  expect(response.status(), `${operation} (upstream ${upstream})`).toBe(status);
}

async function openStream(page: Page, path: string, baseURL: string, signal: AbortSignal) {
  const cookies = await page.context().cookies(baseURL);
  const response = await fetch(new URL(path, baseURL), {
    headers: { Cookie: cookies.map(cookie => `${cookie.name}=${cookie.value}`).join('; ') },
    signal: AbortSignal.any([signal, AbortSignal.timeout(12_000)]),
  });
  expect(response.status).toBe(200);
  expect(response.headers.get('content-type')).toContain('text/event-stream');
  const reader = response.body!.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = '';
  return {
    upstream: servingUpstream(response.headers.get(upstreamHeader)),
    async readUntil(pattern: RegExp) {
      while (!pattern.test(buffer)) {
        const chunk = await reader.read();
        if (chunk.done) throw new Error(`Stream ended before ${pattern}`);
        buffer += chunk.value;
      }
    },
  };
}

function address(service: string) {
  return execFileSync('docker', ['inspect', '--format',
    '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}', compose('ps', '-q', service)],
  { encoding: 'utf8' }).trim() + ':8080';
}

test('serves the packaged workspace and persists authenticated drawing', async ({ page: owner, browser, playwright, baseURL }) => {
  const viewer = await browser.newPage({ baseURL });
  const streams = new AbortController();
  let ownerWrites: APIRequestContext | undefined;
  let viewerWrites: APIRequestContext | undefined;
  try {
    await owner.goto('/');
    await expect(owner.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    const css = await owner.locator('link[rel="stylesheet"]').getAttribute('href');
    expect(css).toMatch(/^\/assets\/.*\.css$/);
    const sheet = await owner.request.get(css!);
    expect(sheet.status()).toBe(200);
    expect(sheet.headers()['content-type']).toContain('text/css');
    await owner.goto('/login');
    await expect(owner.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    await register(owner, 'release_owner');
    await owner.getByLabel('Board name').fill('Release smoke');
    await owner.getByRole('button', { name: 'Create board' }).click();
    await expect(owner).toHaveURL(/\/workspace\/[a-f0-9-]+$/);
    const workspace = new URL(owner.url()).pathname;
    const board = workspace.replace('/workspace/', '/boards/');
    expect((await viewer.request.get(board)).status()).toBe(401);
    await register(viewer, 'release_viewer');

    const invite = await post(owner.request, `${board}/invitations`, { kind: 'LINK', role: 'VIEWER' });
    expect(invite.status()).toBe(201);
    expect((await post(viewer.request, '/boards/invitations/redeem', { code: (await invite.json()).code })).status()).toBe(200);
    await viewer.goto(workspace);
    await expect(viewer.getByRole('region', { name: 'Live collaborators' }).getByRole('button', { name: 'release_viewer', exact: true })).toHaveText('re');
    await expect(owner.getByRole('region', { name: 'Live collaborators' }).getByRole('button', { name: 'release_viewer', exact: true })).toHaveText('re');
    // Snapshot each signed-in session so browser requests cannot change its cookies
    // during a scripted write. Use fresh connections across app replacement.
    const writeClientOptions = { baseURL, extraHTTPHeaders: { Connection: 'close' } };
    ownerWrites = await playwright.request.newContext({
      ...writeClientOptions, storageState: await owner.context().storageState(),
    });
    viewerWrites = await playwright.request.newContext({
      ...writeClientOptions, storageState: await viewer.context().storageState(),
    });
    expectStatus(await post(viewerWrites, `${board}/strokes`, stroke), 403, 'viewer save before restart');

    const first = await openStream(viewer, `${board}/events`, baseURL!, streams.signal);
    await first.readUntil(/event:ready/);
    const balanced = profile === 'balanced';
    let second;
    if (balanced) {
      // Background browser requests can be balanced between these subscriptions.
      for (let attempt = 0; attempt < 6; attempt++) {
        const stream = await openStream(viewer, `${board}/events`, baseURL!, streams.signal);
        await stream.readUntil(/event:ready/);
        if (stream.upstream !== first.upstream) {
          second = stream;
          break;
        }
      }
      expect(second, 'a stream on the other app').toBeDefined();
    }

    const key = randomUUID();
    const saved = await post(ownerWrites, `${board}/strokes`, stroke, key);
    expectStatus(saved, 201, 'owner save before restart');
    expect(await saved.json()).toEqual({ sequence: 1 });
    await first.readUntil(/id:1\r?\nevent:StrokeAdded/);
    await second?.readUntil(/id:1\r?\nevent:StrokeAdded/);
    streams.abort();

    if (balanced) {
      const appA = address('app-a');
      const appB = address('app-b');
      expect([first.upstream, second!.upstream].sort()).toEqual([appA, appB].sort());
      const writer = servingUpstream(saved.headers()[upstreamHeader]);
      expect([appA, appB]).toContain(writer);
      const other = writer === appA ? appB : appA;
      console.log(`Sequence 1 written via ${writer} and delivered via ${other}`);

      // Observe the browser's live stream so the stopped service is its actual upstream.
      const connection = viewer.waitForResponse(response => response.url().endsWith(`${board}/events`)
        && response.status() === 200);
      await viewer.reload();
      const connected = servingUpstream((await (await connection).allHeaders())[upstreamHeader]);
      expect([appA, appB]).toContain(connected);
      const survivor = connected === appA ? appB : appA;
      const reconnected = viewer.waitForResponse(async response => response.url().endsWith(`${board}/events`)
        && response.status() === 200 && servingUpstream((await response.allHeaders())[upstreamHeader]) === survivor);
      compose('stop', '-t', '1', connected === appA ? 'app-a' : 'app-b');
      await reconnected;
      console.log(`Browser SSE reconnected via ${survivor} after stopping ${connected}`);
    } else {
      // Keep the browser origin when Docker replaces the app and its port binding.
      process.env.WHITEBOARD_DEMO_PORT = new URL(baseURL!).port;
      const candidate = process.env.WHITEBOARD_SMOKE_CANDIDATE;
      if (candidate) process.env.WHITEBOARD_IMAGE = candidate;
      compose('stop', '-t', '1', 'app');
      compose('up', '-d', '--no-deps', '--wait', '--wait-timeout', '60', 'app');
      if (candidate) console.log('Replaced the Phase 9 image while retaining the PostgreSQL volume');
    }

    const ownerRead = await ownerWrites.get(board);
    expectStatus(ownerRead, 200, 'owner board read after restart');
    expect(await ownerRead.json()).toMatchObject({ role: 'OWNER', headSequence: 1 });
    const retry = await post(ownerWrites, `${board}/strokes`, stroke, key);
    expectStatus(retry, 201, 'owner retry after restart');
    expect(await retry.json()).toEqual({ sequence: 1 });
    const read = await viewerWrites.get(board);
    expect(read.status()).toBe(200);
    expect(await read.json()).toMatchObject({ role: 'VIEWER', headSequence: 1, strokes: [stroke] });
    const next = await post(ownerWrites, `${board}/strokes`, stroke, randomUUID());
    expectStatus(next, 201, 'owner fresh save after restart');
    expect(await next.json()).toEqual({ sequence: 2 });
    const denied = await post(viewerWrites, `${board}/strokes`, stroke, randomUUID());
    expectStatus(denied, 403, 'viewer save after restart');
    expect(await denied.json()).toMatchObject({ message: 'Owner or editor role required' });
    const afterDenied = await viewerWrites.get(board);
    expectStatus(afterDenied, 200, 'viewer board read after denied save');
    expect(await afterDenied.json()).toMatchObject({
      role: 'VIEWER', headSequence: 2, strokes: [stroke, stroke],
    });
    await viewer.reload();
    await expect(viewer.getByRole('region', { name: 'Live collaborators' }).getByRole('button', { name: 'release_viewer', exact: true })).toHaveText('re');
    await expect(viewer.getByRole('img', { name: 'Whiteboard drawing, 2 strokes' })).toBeVisible();
  } finally {
    streams.abort();
    await Promise.all([ownerWrites?.dispose(), viewerWrites?.dispose(), viewer.close()]);
  }
});
