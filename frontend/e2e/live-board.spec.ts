import { execFileSync } from 'node:child_process';
import { expect, test, type Locator } from '@playwright/test';

const boardId = '11111111-1111-4111-8111-111111111111';
const touchBoardId = '22222222-2222-4222-8222-222222222222';
const historyBoardId = '33333333-3333-4333-8333-333333333333';
const queueBoardId = '44444444-4444-4444-8444-444444444444';

test.beforeAll(() => {
  const database = process.env.WHITEBOARD_E2E_DB;
  if (!database) throw new Error('Run this test with npm run test:e2e.');
  execFileSync('docker', ['exec', '-i', database, 'psql', '-v', 'ON_ERROR_STOP=1',
    '-U', 'whiteboard', '-d', 'whiteboard'], {
    input: `
      INSERT INTO whiteboard.boards (id) VALUES ('${boardId}'), ('${touchBoardId}'), ('${historyBoardId}'), ('${queueBoardId}')
      ON CONFLICT DO NOTHING;
      INSERT INTO whiteboard.board_memberships (board_id, username, role)
      VALUES ('${boardId}', 'maya', 'EDITOR'), ('${boardId}', 'lee', 'VIEWER'),
             ('${touchBoardId}', 'maya', 'EDITOR'), ('${historyBoardId}', 'maya', 'EDITOR'),
             ('${historyBoardId}', 'lee', 'VIEWER'), ('${queueBoardId}', 'maya', 'EDITOR') ON CONFLICT DO NOTHING;
    `,
  });
});

test('history stays pinned as live advances and Return to live restores the latest board', async ({ browser, baseURL }, testInfo) => {
  const editor = await browser.newContext({
    baseURL, viewport: { width: 1440, height: 900 },
    httpCredentials: { username: 'maya', password: process.env.WHITEBOARD_MAYA_PASSWORD! },
  });
  const viewer = await browser.newContext({
    baseURL, viewport: { width: 1440, height: 900 },
    httpCredentials: { username: 'lee', password: process.env.WHITEBOARD_LEE_PASSWORD! },
  });
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const path = `/workspace/${historyBoardId}`;
    await Promise.all([maya.goto(path), lee.goto(path)]);
    const drawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    for (const [index, x] of [500, 650].entries()) {
      await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
      await maya.mouse.move(x, 405);
      await maya.mouse.down();
      await maya.mouse.move(x, 490, { steps: 6 });
      await maya.mouse.up();
      await expect(drawing).toHaveAccessibleName(`Whiteboard drawing, ${index + 1} ${index === 0 ? 'stroke' : 'strokes'}`);
    }

    await lee.getByRole('button', { name: 'Open History' }).press('Enter');
    const history = lee.getByRole('region', { name: 'History' });
    const version = (sequence: number) => history.getByRole('button', { name: new RegExp(`^Version ${sequence},`) });
    await expect(version(2)).toBeFocused();
    await version(2).press('End');
    await expect(version(0)).toBeFocused();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 2 strokes');
    await version(0).press('Enter');
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
    await version(0).press('ArrowUp');
    await expect(version(1)).toBeFocused();
    await version(1).press('Enter');
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    expect(await inkAt(drawing, 650, 460)).toBe(0);

    const historyUrl = (sequence: number) => (url: URL) =>
      url.pathname === `/boards/${historyBoardId}` && url.searchParams.get('atSequence') === `${sequence}`;
    let releaseTwo!: () => void;
    let releaseZero!: () => void;
    const holdTwo = new Promise<void>(resolve => { releaseTwo = resolve; });
    const holdZero = new Promise<void>(resolve => { releaseZero = resolve; });
    await lee.route(historyUrl(2), async route => { await holdTwo; await route.continue(); }, { times: 1 });
    await lee.route(historyUrl(0), async route => { await holdZero; await route.continue(); }, { times: 1 });
    try {
      const requestTwo = lee.waitForRequest(request => historyUrl(2)(new URL(request.url())));
      await version(2).click();
      await requestTwo;
      await version(0).click();
      await expect(lee.getByText('Loading version 0…')).toBeVisible();
      const requestZero = lee.waitForRequest(request => historyUrl(0)(new URL(request.url())));
      releaseTwo();
      await requestZero;
      // Version 2 has finished, but only the newer version-0 selection may replace the canvas.
      await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    } finally {
      releaseTwo();
      releaseZero();
    }
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');

    await lee.route(historyUrl(2), route => route.fulfill({ status: 503 }), { times: 1 });
    await version(2).click();
    await expect(lee.getByText("Couldn't load version 2")).toBeVisible();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
    await lee.getByRole('button', { name: 'Retry', exact: true }).click();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 2 strokes');
    await version(1).click();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');

    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
    await maya.mouse.move(800, 405);
    await maya.mouse.down();
    await maya.mouse.move(800, 490, { steps: 6 });
    await maya.mouse.up();
    await expect(lee.getByRole('button', { name: 'Viewing version 1, latest version 3' })).toBeVisible();
    await expect(version(3)).toContainText('Live');
    await expect(version(1)).toContainText('Viewing');
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    expect(await inkAt(drawing, 800, 460)).toBe(0);
    await lee.screenshot({ path: testInfo.outputPath('desktop-history.png') });
    await lee.setViewportSize({ width: 390, height: 844 });
    await lee.getByRole('button', { name: 'Switch to dark theme' }).press('Enter');
    await expect(lee.getByRole('button', { name: 'Switch to light theme' })).toBeVisible();
    await expect(lee.locator('header')).toHaveCSS('height', '98px');
    await expect(history).toHaveCSS('width', '248px');
    await lee.screenshot({ path: testInfo.outputPath('narrow-history.png') });
    await lee.keyboard.press('Escape');
    await expect(history).toHaveCount(0);
    await expect(lee.getByRole('button', { name: 'Open History' })).toBeFocused();
    await lee.getByRole('button', { name: 'Return to live' }).click();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 3 strokes');
    await expect(lee.getByRole('button', { name: 'Live, version 3' })).toBeVisible();

    await maya.getByRole('button', { name: 'Open History' }).click();
    await maya.getByRole('button', { name: /^Version 3,/ }).click();
    await expect(maya.getByRole('button', { name: 'Viewing version 3, latest version 3' })).toBeVisible();
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toHaveCount(0);
    await maya.getByRole('button', { name: 'Return to live' }).click();
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

async function inkAt(surface: Locator, x: number, y: number) {
  return surface.locator('canvas').first().evaluate((canvas: HTMLCanvasElement, point) => {
    const rect = canvas.getBoundingClientRect();
    const pixelX = Math.round(point.x * canvas.width / rect.width);
    const pixelY = Math.round(point.y * canvas.height / rect.height);
    return canvas.getContext('2d')!.getImageData(pixelX, pixelY, 1, 1).data[3];
  }, { x, y });
}

test('one saved stroke reaches a read-only viewer and survives reload', async ({ browser, baseURL }, testInfo) => {
  const editor = await browser.newContext({
    baseURL, viewport: { width: 1440, height: 900 },
    httpCredentials: { username: 'maya', password: process.env.WHITEBOARD_MAYA_PASSWORD! },
  });
  const viewer = await browser.newContext({
    baseURL, viewport: { width: 1440, height: 900 },
    httpCredentials: { username: 'lee', password: process.env.WHITEBOARD_LEE_PASSWORD! },
  });

  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const workspace = `/workspace/${boardId}`;
    const responses = await Promise.all([maya.goto(workspace), lee.goto(workspace)]);
    expect(responses.map(response => response?.status())).toEqual([200, 200]);
    await expect(maya.getByRole('heading', { name: 'Workshop board' })).toBeVisible();
    await expect(lee.getByRole('button', { name: /Live, version 0/ })).toBeVisible();
    await expect(lee.getByRole('button', { name: 'Viewer permissions' })).toBeVisible();
    await expect(lee.getByRole('button', { name: 'Pen', exact: true })).toHaveCount(0);
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();

    const drawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
    expect(await inkAt(drawing, 620, 400)).toBe(0);
    let navigations = 0;
    lee.on('framenavigated', frame => { if (frame === lee.mainFrame()) navigations++; });

    await maya.mouse.move(560, 400);
    await maya.mouse.down();
    await maya.mouse.move(680, 400, { steps: 8 });
    await maya.mouse.move(680, 480, { steps: 6 });
    await maya.mouse.up();

    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect.poll(() => inkAt(drawing, 620, 400)).toBeGreaterThan(0);
    expect(navigations).toBe(0);
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
    await expect(maya.locator('header')).toHaveCSS('height', '52px');
    await maya.screenshot({ path: testInfo.outputPath('desktop-editor.png') });

    await lee.reload();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect.poll(() => inkAt(drawing, 620, 400)).toBeGreaterThan(0);
    await expect(lee.getByRole('button', { name: 'Live, version 1' })).toBeVisible();

    const boardURL = `/boards/${boardId}`;
    const firstRead = await viewer.request.get(boardURL);
    expect(firstRead.ok()).toBe(true);
    const csrf = firstRead.headers()['x-csrf-token'];
    expect(csrf).toBeTruthy();
    const saved = await firstRead.json();
    const denied = await viewer.request.post(`${boardURL}/strokes`, {
      headers: { 'X-CSRF-TOKEN': csrf },
      data: { points: [{ x: 10, y: 10 }], color: '#0000ff', width: 4 },
    });
    expect(denied.status()).toBe(403);
    expect(await (await viewer.request.get(boardURL)).json()).toEqual(saved);
    expect(saved).toMatchObject({ role: 'VIEWER', headSequence: 1, displayedSequence: 1 });
    expect(saved.strokes).toHaveLength(1);

    await lee.setViewportSize({ width: 390, height: 844 });
    const scale = 390 / 1440;
    const offsetY = (844 - 900 * scale) / 2;
    await expect.poll(() => inkAt(drawing, 620 * scale, offsetY + 400 * scale)).toBeGreaterThan(0);
    await expect.poll(() => inkAt(drawing, 680 * scale, offsetY + 450 * scale)).toBeGreaterThan(0);
    await expect(lee.locator('header')).toHaveCSS('height', '50px');
    await lee.getByRole('button', { name: 'Switch to dark theme' }).press('Enter');
    await expect(lee.getByRole('button', { name: 'Switch to light theme' })).toBeVisible();
    await lee.screenshot({ path: testInfo.outputPath('narrow-viewer.png') });
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('slow saves keep ink solid, allow drawing, and persist in order', async ({ browser, baseURL }) => {
  const editor = await browser.newContext({
    baseURL, viewport: { width: 1440, height: 900 },
    httpCredentials: { username: 'maya', password: process.env.WHITEBOARD_MAYA_PASSWORD! },
  });
  let release!: () => void;
  const hold = new Promise<void>(resolve => { release = resolve; });
  try {
    const maya = await editor.newPage();
    const boardURL = `/boards/${queueBoardId}`;
    const saves: { key: string; stroke: unknown }[] = [];
    const isSave = (url: URL) => url.pathname === `${boardURL}/strokes`;
    maya.on('request', request => {
      if (request.method() === 'POST' && isSave(new URL(request.url()))) {
        saves.push({ key: request.headers()['idempotency-key'], stroke: request.postDataJSON() });
      }
    });
    await maya.goto(`/workspace/${queueBoardId}`);
    await expect(maya.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await maya.route(isSave, async route => { await hold; await route.continue(); }, { times: 1 });
    const drawing = maya.getByRole('img', { name: /Whiteboard drawing/ });
    const draw = async (y: number) => {
      await maya.mouse.move(500, y);
      await maya.mouse.down();
      await maya.mouse.move(640, y, { steps: 8 });
      await maya.mouse.up();
    };

    await draw(400);
    await expect.poll(() => inkAt(drawing, 516, 400)).toBe(255);
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
    await expect(maya.getByText(/^(Saving…|Saved|Refreshing board…)$/)).toHaveCount(0);
    await draw(480);
    await expect.poll(() => inkAt(drawing, 516, 480)).toBe(255);
    await expect(maya.getByText('Changes still saving', { exact: true })).toBeVisible();
    expect(saves).toHaveLength(1);

    release();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 2 strokes');
    await expect(maya.getByText('Changes still saving', { exact: true })).toHaveCount(0);
    expect(saves).toHaveLength(2);
    expect(saves[0].key).toBeTruthy();
    expect(saves[1].key).toBeTruthy();
    expect(saves[1].key).not.toBe(saves[0].key);
    const saved = await (await editor.request.get(boardURL)).json();
    expect(saved.headSequence).toBe(2);
    expect(saved.strokes).toEqual(saves.map(({ stroke }) => stroke));
  } finally {
    release();
    await editor.close();
  }
});

test('retry after a lost touch save response preserves queued stroke order', async ({ browser, baseURL }, testInfo) => {
  const editor = await browser.newContext({
    baseURL, viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true,
    httpCredentials: { username: 'maya', password: process.env.WHITEBOARD_MAYA_PASSWORD! },
  });
  const saves: { key: string; body: string | null }[] = [];
  const boardURL = `/boards/${touchBoardId}`;

  try {
    const maya = await editor.newPage();
    maya.on('request', request => {
      if (request.method() === 'POST' && new URL(request.url()).pathname === `${boardURL}/strokes`) {
        saves.push({ key: request.headers()['idempotency-key'], body: request.postData() });
      }
    });
    await maya.goto(`/workspace/${touchBoardId}`);
    await expect(maya.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
    await maya.getByRole('button', { name: 'Switch to dark theme' }).tap();
    await expect(maya.getByRole('button', { name: 'Switch to light theme' })).toBeVisible();
    const input = await editor.newCDPSession(maya);
    const firstReply = new Promise<{ requestId: string; responseStatusCode?: number }>(
      resolve => input.once('Fetch.requestPaused', resolve),
    );
    await input.send('Fetch.enable', { patterns: [{ urlPattern: `*${boardURL}/strokes`, requestStage: 'Response' }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: 110, y: 395, id: 1 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: 148, y: 418, id: 1 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    const reply = await firstReply;
    expect(reply.responseStatusCode).toBe(201);
    // Drop Spring's successful response after the stroke has committed.
    await input.send('Fetch.failRequest', { requestId: reply.requestId, errorReason: 'Failed' });
    await input.send('Fetch.disable');

    await expect(maya.getByRole('status').getByText('Save unconfirmed')).toBeVisible();
    await maya.screenshot({ path: testInfo.outputPath('narrow-save-unconfirmed.png') });
    await input.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: 200, y: 400, id: 2 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: 240, y: 400, id: 2 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await expect.poll(() => inkAt(maya.getByRole('img', { name: /Whiteboard drawing/ }), 220, 400)).toBeGreaterThan(0);
    expect(saves).toHaveLength(1);
    const retry = await maya.getByRole('button', { name: 'Retry save' }).boundingBox();
    expect(retry).toBeTruthy();
    const tap = { x: retry!.x + retry!.width / 2, y: retry!.y + retry!.height / 2, id: 3 };
    await input.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [tap] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await expect.poll(() => saves.length).toBe(3);
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
    await expect(maya.getByRole('img', { name: 'Whiteboard drawing, 2 strokes' })).toBeVisible();
    expect(saves).toHaveLength(3);
    expect(saves[0].key).toBeTruthy();
    expect(saves[1]).toEqual(saves[0]);
    expect(saves[2].key).toBeTruthy();
    expect(saves[2].key).not.toBe(saves[0].key);

    const saved = await (await editor.request.get(boardURL)).json();
    expect(saved).toMatchObject({ headSequence: 2, displayedSequence: 2 });
    expect(saved.strokes).toEqual([JSON.parse(saves[0].body!), JSON.parse(saves[2].body!)]);
  } finally {
    await editor.close();
  }
});
