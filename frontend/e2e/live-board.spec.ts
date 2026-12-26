import { execFileSync } from 'node:child_process';
import { expect, test, type Browser, type BrowserContextOptions, type Locator, type Page } from '@playwright/test';
import type { Stroke } from '../src/board-api';
import { interruptibleStream } from './recovery-stream';

const boardId = '11111111-1111-4111-8111-111111111111';
const touchBoardId = '22222222-2222-4222-8222-222222222222';
const historyBoardId = '33333333-3333-4333-8333-333333333333';
const queueBoardId = '44444444-4444-4444-8444-444444444444';
const edgeBoardId = '55555555-5555-4555-8555-555555555555';
const panBoardId = '66666666-6666-4666-8666-666666666666';
const touchPanBoardId = '77777777-7777-4777-8777-777777777777';
const clearBoardId = '88888888-8888-4888-8888-888888888888';
const forkBoardId = '99999999-9999-4999-8999-999999999999';
const sharedBoardId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
const recoveryBoardId = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb';
const reconnectBoardId = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc';
const accessBoardId = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd';
const shapeReplayBoardId = 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee';
const toolEditBoardId = 'ffffffff-ffff-4fff-8fff-ffffffffffff';
const zoomBoardId = '01234567-89ab-4cde-8fab-0123456789ab';
const undoBoardId = '11234567-89ab-4cde-8fab-0123456789ab';
const presenceBoardId = '21234567-89ab-4cde-8fab-0123456789ab';
const presenceTabsBoardId = '31234567-89ab-4cde-8fab-0123456789ab';
const presenceOutageBoardId = '41234567-89ab-4cde-8fab-0123456789ab';
const penPreviewBoardId = '71234567-89ab-4cde-8fab-0123456789ab';
const styleBoardId = '61234567-89ab-4cde-8fab-0123456789ab';
const appearanceBoardId = '51234567-89ab-4cde-8fab-0123456789ab';

function runFixtureSql(sql: string) {
  const database = process.env.WHITEBOARD_E2E_DB;
  if (!database) throw new Error('Run this test with npm run test:e2e.');
  execFileSync('docker', ['exec', '-i', database, 'psql', '-v', 'ON_ERROR_STOP=1',
    '-U', 'whiteboard', '-d', 'whiteboard'], { input: sql });
}

async function accountContext(browser: Browser, username: string, options: BrowserContextOptions) {
  const context = await browser.newContext(options);
  try {
    const token = await context.request.get('/auth/csrf');
    expect(token.status()).toBe(204);
    const login = await context.request.post('/auth/login', {
      headers: { 'X-CSRF-TOKEN': token.headers()['x-csrf-token'] },
      data: { username, password: process.env[`WHITEBOARD_${username.toUpperCase()}_PASSWORD`]! },
    });
    expect(login.status()).toBe(204);
    return context;
  } catch (error) {
    await context.close();
    throw error;
  }
}

test.beforeAll(() => {
  runFixtureSql(`
      INSERT INTO whiteboard.boards (id) VALUES ('${boardId}'), ('${touchBoardId}'), ('${historyBoardId}'),
        ('${queueBoardId}'), ('${edgeBoardId}'), ('${panBoardId}'), ('${touchPanBoardId}'), ('${clearBoardId}'),
        ('${forkBoardId}'), ('${sharedBoardId}'), ('${recoveryBoardId}'), ('${reconnectBoardId}'), ('${accessBoardId}'),
        ('${shapeReplayBoardId}'), ('${toolEditBoardId}'), ('${zoomBoardId}'), ('${undoBoardId}'),
        ('${presenceBoardId}'), ('${presenceTabsBoardId}'), ('${presenceOutageBoardId}'), ('${appearanceBoardId}'), ('${styleBoardId}'), ('${penPreviewBoardId}')
      ON CONFLICT DO NOTHING;
      UPDATE whiteboard.boards SET name = 'Workshop board' WHERE id = '${boardId}';
      INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
      SELECT fixture.board_id::uuid, account.id, fixture.role
      FROM (VALUES ('${boardId}', 'maya', 'OWNER'), ('${boardId}', 'lee', 'VIEWER'),
             ('${touchBoardId}', 'maya', 'EDITOR'), ('${historyBoardId}', 'maya', 'EDITOR'),
             ('${historyBoardId}', 'lee', 'VIEWER'), ('${queueBoardId}', 'maya', 'EDITOR'),
             ('${edgeBoardId}', 'maya', 'EDITOR'), ('${panBoardId}', 'maya', 'EDITOR'),
             ('${panBoardId}', 'lee', 'VIEWER'), ('${touchPanBoardId}', 'maya', 'EDITOR'),
             ('${clearBoardId}', 'maya', 'EDITOR'), ('${clearBoardId}', 'lee', 'VIEWER'),
             ('${forkBoardId}', 'maya', 'EDITOR'), ('${forkBoardId}', 'lee', 'VIEWER'),
             ('${sharedBoardId}', 'maya', 'EDITOR'), ('${sharedBoardId}', 'lee', 'EDITOR'),
             ('${recoveryBoardId}', 'maya', 'EDITOR'), ('${recoveryBoardId}', 'lee', 'VIEWER'),
             ('${reconnectBoardId}', 'lee', 'VIEWER'), ('${accessBoardId}', 'lee', 'VIEWER'),
             ('${shapeReplayBoardId}', 'maya', 'EDITOR'), ('${shapeReplayBoardId}', 'lee', 'VIEWER'),
             ('${toolEditBoardId}', 'maya', 'EDITOR'), ('${toolEditBoardId}', 'lee', 'EDITOR'),
             ('${zoomBoardId}', 'maya', 'EDITOR'), ('${zoomBoardId}', 'lee', 'VIEWER'),
             ('${undoBoardId}', 'maya', 'EDITOR'), ('${undoBoardId}', 'lee', 'VIEWER'),
             ('${presenceBoardId}', 'maya', 'EDITOR'), ('${presenceBoardId}', 'lee', 'VIEWER'),
             ('${presenceTabsBoardId}', 'maya', 'EDITOR'), ('${presenceTabsBoardId}', 'lee', 'VIEWER'),
             ('${presenceOutageBoardId}', 'maya', 'EDITOR'), ('${presenceOutageBoardId}', 'lee', 'VIEWER'),
             ('${appearanceBoardId}', 'maya', 'EDITOR'), ('${appearanceBoardId}', 'lee', 'VIEWER'),
             ('${styleBoardId}', 'maya', 'EDITOR'),
             ('${penPreviewBoardId}', 'maya', 'EDITOR'), ('${penPreviewBoardId}', 'lee', 'VIEWER'))
      AS fixture(board_id, username, role)
      JOIN whiteboard.accounts account ON account.username = fixture.username ON CONFLICT DO NOTHING;
  `);
});

async function expectCollaborator(roster: Locator, username: string) {
  await expect(roster).toBeVisible();
  await expect.poll(async () => {
    const badge = roster.getByRole('button', { name: username, exact: true });
    const overflow = roster.locator('.presence-overflow li').filter({ hasText: new RegExp(`^${username}$`) });
    return await badge.count() + await overflow.count();
  }, { timeout: 8000 }).toBe(1);
}

test('hides the live roster and cursors in History and restores them on return to live', async ({ browser, baseURL }) => {
  test.skip(!process.env.WHITEBOARD_E2E_REDIS, 'Presence requires Redis');
  const editor = await accountContext(browser, 'maya', { baseURL, viewport: { width: 1440, height: 900 } });
  const viewer = await accountContext(browser, 'lee', { baseURL, viewport: { width: 390, height: 844 } });
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const path = `/workspace/${presenceBoardId}`;
    await Promise.all([maya.goto(path), lee.goto(path)]);
    const mayaRoster = maya.getByRole('region', { name: 'Live collaborators' });
    const leeRoster = lee.getByRole('region', { name: 'Live collaborators' });
    const mayaCursor = lee.getByTestId('presence-cursor').filter({ hasText: 'maya' });
    await expectCollaborator(leeRoster, 'maya');
    await expectCollaborator(mayaRoster, 'lee');

    await dragStroke(maya, [500, 370], [560, 370]);
    await expect(lee.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    await lee.getByRole('button', { name: 'Zoom in', exact: true }).click();
    await maya.mouse.move(540, 405);
    await expect(mayaCursor).toBeVisible();
    await expect(mayaCursor.locator('svg')).toBeVisible();
    await expect.poll(() => mayaCursor.evaluate(element => parseFloat(element.style.left))).toBeCloseTo(134.0625, 1);
    await expect.poll(() => mayaCursor.evaluate(element => parseFloat(element.style.top))).toBeCloseTo(406.765625, 1);
    const canvas = lee.getByRole('region', { name: 'Whiteboard canvas' });
    await canvas.press('ArrowRight');
    await expect.poll(() => mayaCursor.evaluate(element => parseFloat(element.style.left))).toBeCloseTo(54.0625, 1);
    await canvas.press('ArrowLeft');

    await lee.getByRole('button', { name: 'Open History' }).click();
    await lee.getByRole('button', { name: /^Version 0,/ }).click();
    await expect(lee.getByRole('img', { name: 'Whiteboard drawing, 0 strokes' })).toBeVisible();
    await expect(leeRoster).toHaveCount(0);
    await expect(mayaCursor).toHaveCount(0);
    await expect(mayaRoster.getByRole('button', { name: 'lee', exact: true })).toHaveCount(0);
    await dragStroke(maya, [600, 390], [660, 390]);
    await expect(maya.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await expect(lee.getByRole('img', { name: 'Whiteboard drawing, 0 strokes' })).toBeVisible();
    await expect(mayaCursor).toHaveCount(0);

    await lee.getByRole('button', { name: /Return to live/i }).click();
    await expect(lee.getByRole('img', { name: 'Whiteboard drawing, 2 strokes' })).toBeVisible();
    await expectCollaborator(leeRoster, 'maya');
    await expectCollaborator(mayaRoster, 'lee');
    await maya.mouse.move(550, 410);
    await expect.poll(() => mayaCursor.evaluate(element => parseFloat(element.style.left))).toBeCloseTo(137.4479, 1);
    const saved = await viewer.request.get(`/boards/${presenceBoardId}`);
    expect(saved.headers()['x-board-presence']).toBe('true');
    expect((await saved.json()).headSequence).toBe(2);
    const activity = await (await viewer.request.get(`/boards/${presenceBoardId}/activity`)).json();
    expect(activity.entries.map((entry: { type: string }) => entry.type)).toEqual(['StrokeAdded', 'StrokeAdded']);

    await maya.getByRole('button', { name: 'Open History' }).click();
    await maya.getByRole('button', { name: /^Version 1,/ }).click();
    await maya.getByRole('button', { name: 'Fork this version' }).click();
    await Promise.all([
      maya.waitForURL(url => url.pathname.startsWith('/workspace/') && url.pathname !== path),
      maya.getByRole('dialog', { name: 'Fork this version?' }).getByRole('button', { name: 'Create fork' }).click(),
    ]);
    await expect(mayaRoster.getByRole('button', { name: 'maya', exact: true })).toHaveText('ma');
    await expect(leeRoster.getByRole('button', { name: 'lee', exact: true })).toHaveText('le');
    await expect(mayaCursor).toHaveCount(0);
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('groups tabs by account and a viewer touch cursor clears on release', async ({ browser, baseURL }) => {
  test.skip(!process.env.WHITEBOARD_E2E_REDIS, 'Presence requires Redis');
  const editor = await accountContext(browser, 'maya', { baseURL, viewport: { width: 1440, height: 900 } });
  const viewer = await accountContext(browser, 'lee', { baseURL, viewport: { width: 390, height: 844 }, hasTouch: true });
  try {
    const maya = await editor.newPage();
    const second = await editor.newPage();
    const lee = await viewer.newPage();
    const path = `/workspace/${presenceTabsBoardId}`;
    await Promise.all([maya.goto(path), second.goto(path), lee.goto(path)]);
    const roster = lee.getByRole('region', { name: 'Live collaborators' });
    await expect(roster.getByRole('button', { name: '1 more collaborator' })).toBeVisible();
    await expectCollaborator(roster, 'maya');
    await expectCollaborator(second.getByRole('region', { name: 'Live collaborators' }), 'lee');

    await maya.mouse.move(500, 380);
    await second.mouse.move(650, 480);
    const mayaCursors = lee.getByTestId('presence-cursor').filter({ hasText: 'maya' });
    await expect(mayaCursors).toHaveCount(2);
    await expect(maya.getByTestId('presence-cursor').filter({ hasText: 'maya' })).toHaveCount(1);
    // Moving onto the floating header leaves the canvas and clears only that tab's cursor.
    await second.mouse.move(400, 45);
    await expect(mayaCursors).toHaveCount(1);
    await expectCollaborator(roster, 'maya');

    const touch = await viewer.newCDPSession(lee);
    const leeCursor = maya.getByTestId('presence-cursor').filter({ hasText: 'lee' });
    await touch.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: 200, y: 435 }] });
    await expect(leeCursor).toBeVisible();
    await touch.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await expect(leeCursor).toHaveCount(0);
    expect((await (await viewer.request.get(`/boards/${presenceTabsBoardId}`)).json()).headSequence).toBe(0);
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('clears presence during a Redis state outage and rejoins after recovery', async ({ browser, baseURL }) => {
  test.skip(!process.env.WHITEBOARD_E2E_REDIS, 'Presence requires Redis');
  const editor = await accountContext(browser, 'maya', { baseURL, viewport: { width: 1440, height: 900 } });
  const viewer = await accountContext(browser, 'lee', { baseURL, viewport: { width: 1440, height: 900 } });
  const redis = process.env.WHITEBOARD_E2E_REDIS;
  if (!redis) throw new Error('Run this test with the disposable services from npm run test:e2e.');
  const permissions = (permission: '+' | '-') => {
    return execFileSync('docker', ['exec', redis, 'redis-cli', 'ACL', 'SETUSER', 'default',
      `${permission}eval`, `${permission}evalsha`, `${permission}publish`], { encoding: 'utf8' }).trim();
  };
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const path = `/workspace/${presenceOutageBoardId}`;
    await Promise.all([maya.goto(path), lee.goto(path)]);
    const roster = lee.getByRole('region', { name: 'Live collaborators' });
    await expectCollaborator(roster, 'maya');
    await maya.mouse.move(480, 370);
    const cursor = lee.getByTestId('presence-cursor').filter({ hasText: 'maya' });
    await expect(cursor).toBeVisible();

    expect(permissions('-')).toBe('OK');
    await expect(roster.getByRole('status')).toHaveText('Presence temporarily unavailable.', { timeout: 8000 });
    await expect(cursor).toHaveCount(0);
    await expect(roster.getByRole('button', { name: 'maya', exact: true })).toHaveCount(0);
    await dragStroke(maya, [640, 440], [700, 440]);
    await expect(lee.getByRole('img', { name: 'Whiteboard drawing, 1 stroke' })).toBeVisible();

    expect(permissions('+')).toBe('OK');
    await expectCollaborator(roster, 'maya');
    await expectCollaborator(maya.getByRole('region', { name: 'Live collaborators' }), 'lee');
    await maya.mouse.move(500, 380);
    await expect(cursor).toBeVisible();
  } finally {
    permissions('+');
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('places collaborator badges in the header and discloses overflow on touch', async ({ browser, baseURL }) => {
  test.skip(!process.env.WHITEBOARD_E2E_REDIS, 'Presence requires Redis');
  const desktop = await accountContext(browser, 'maya', { baseURL });
  const narrow = await accountContext(browser, 'lee', { baseURL, viewport: { width: 390, height: 844 }, hasTouch: true });
  try {
    const maya = await desktop.newPage();
    const lee = await narrow.newPage();
    const path = `/workspace/${presenceTabsBoardId}`;
    await Promise.all([maya.goto(path), lee.goto(path)]);
    const header = maya.locator('header');
    const badge = header.getByRole('button', { name: 'lee', exact: true });
    await expect(badge).toHaveText('le');
    await badge.hover();
    await expect(header.getByText('lee', { exact: true })).toBeVisible();
    await badge.focus();
    await maya.mouse.move(700, 240);
    await expect(header.getByText('lee', { exact: true })).toBeVisible();
    await expect(header.getByRole('button', { name: 'Undo', exact: true })).toBeVisible();
    await expect(lee.getByRole('button', { name: 'Undo', exact: true })).toHaveCount(0);
    const overflow = lee.getByRole('button', { name: '1 more collaborator' });
    await overflow.tap();
    await expect(overflow).toHaveAttribute('aria-expanded', 'true');
    await expect(lee.getByRole('region', { name: 'Live collaborators' }).getByRole('listitem')).toHaveText(/maya|lee/);
  } finally {
    await Promise.all([desktop.close(), narrow.close()]);
  }
});

test('keeps the held pen preview visible during collaborator updates', async ({ browser, baseURL }) => {
  test.skip(!process.env.WHITEBOARD_E2E_REDIS, 'Presence requires Redis');
  const editor = await accountContext(browser, 'maya', { baseURL });
  const viewer = await accountContext(browser, 'lee', { baseURL });
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const url = `/workspace/${penPreviewBoardId}`;
    await Promise.all([maya.goto(url), lee.goto(url)]);
    await expectCollaborator(maya.getByRole('region', { name: 'Live collaborators' }), 'lee');
    await maya.getByRole('button', { name: 'Pen', exact: true }).click();
    const drawing = maya.getByRole('img', { name: /Whiteboard drawing/ });
    const cursor = maya.getByTestId('presence-cursor').filter({ hasText: 'lee' });
    const moveCollaborator = async (x: number, y: number) => {
      await lee.mouse.move(x, y);
      await expect(cursor).toHaveCSS('left', `${x}px`);
      // Let Konva paint after React applies the new collaborator position.
      await maya.evaluate(() => new Promise<void>(resolve => {
        requestAnimationFrame(() => requestAnimationFrame(() => resolve()));
      }));
    };

    await maya.mouse.move(500, 410);
    await maya.mouse.down();
    await expect.poll(() => inkAt(drawing, 500, 410)).toBeGreaterThan(0);
    await moveCollaborator(670, 440);
    expect(await inkAt(drawing, 500, 410)).toBeGreaterThan(0);

    await maya.mouse.move(560, 410);
    await moveCollaborator(710, 460);
    expect(await inkAt(drawing, 530, 410)).toBeGreaterThan(0);
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');

    await maya.mouse.up();
    const saved = lee.getByRole('img', { name: 'Whiteboard drawing, 1 stroke' });
    await expect.poll(() => inkAt(saved, 530, 410)).toBeGreaterThan(0);
    await expect(maya.getByRole('button', { name: 'Live, version 1' })).toBeVisible();

    await maya.mouse.move(500, 500);
    await maya.mouse.down();
    await maya.mouse.move(560, 500);
    await expect.poll(() => inkAt(drawing, 530, 500)).toBeGreaterThan(0);
    await maya.keyboard.press('Escape');
    await maya.mouse.up();
    await expect.poll(() => inkAt(drawing, 530, 500)).toBe(0);
    await expect(maya.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('keeps presence disabled in PostgreSQL-only mode while drawing works', async ({ browser, baseURL }) => {
  test.skip(!!process.env.WHITEBOARD_E2E_REDIS, 'Run with WHITEBOARD_E2E_PRESENCE=0');
  const editor = await accountContext(browser, 'maya', { baseURL });
  try {
    const page = await editor.newPage();
    const sockets: string[] = [];
    page.on('websocket', socket => sockets.push(socket.url()));
    await page.goto(`/workspace/${presenceBoardId}`);
    const response = await editor.request.get(`/boards/${presenceBoardId}`);
    expect(response.headers()['x-board-presence']).toBe('false');
    await dragStroke(page, [500, 360], [560, 360]);
    await expect(page.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Live collaborators' })).toHaveCount(0);
    expect(sockets).toEqual([]);
  } finally {
    await editor.close();
  }
});

test('history stays pinned as live advances and Return to live restores the latest board', async ({ browser, baseURL }, testInfo) => {
  const editor = await accountContext(browser, 'maya', {
    baseURL, viewport: { width: 1440, height: 900 },
  });
  const viewer = await accountContext(browser, 'lee', {
    baseURL, viewport: { width: 1440, height: 900 },
  });
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const path = `/workspace/${historyBoardId}`;
    await Promise.all([maya.goto(path), lee.goto(path)]);
    const drawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    await maya.getByRole('button', { name: 'Pen', exact: true }).click();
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

async function drag(page: Page, from: [number, number], to: [number, number]) {
  await page.mouse.move(...from);
  await page.mouse.down();
  await page.mouse.move(...to, { steps: 5 });
  await page.mouse.up();
}

async function dragStroke(page: Page, from: [number, number], to: [number, number]) {
  const pen = page.getByRole('button', { name: 'Pen', exact: true });
  if (await pen.getAttribute('aria-pressed') !== 'true') await pen.click();
  await drag(page, from, to);
}

test('periodic catch-up recovers a missed final stroke on the same browser stream', async ({ browser, baseURL }) => {
  const editor = await accountContext(browser, 'maya', { baseURL,
  });
  const viewer = await accountContext(browser, 'lee', { baseURL,
  });
  const boardURL = `/boards/${recoveryBoardId}`;
  const workspace = `/workspace/${recoveryBoardId}`;
  type ObservedStream = {
    source: EventSource | null;
    subscriptions: number;
    ready: number;
    errors: number;
    suppressed: string[];
  };
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    await lee.addInitScript(eventsPath => {
      const observed: ObservedStream = { source: null, subscriptions: 0, ready: 0, errors: 0, suppressed: [] };
      Object.assign(window, { recoveryStream: observed });
      window.EventSource = class extends EventSource {
        constructor(url: string | URL, init?: EventSourceInit) {
          super(url, init);
          if (new URL(this.url).pathname !== eventsPath) return;
          observed.source = this;
          observed.subscriptions++;
          this.addEventListener('ready', () => { observed.ready++; });
          this.addEventListener('error', () => { observed.errors++; });
          this.addEventListener('StrokeAdded', event => {
            const sequence = (event as MessageEvent).lastEventId;
            if (sequence !== '1') return;
            // Drop this notice before the app sees it while leaving the native stream open.
            observed.suppressed.push(sequence);
            event.stopImmediatePropagation();
          });
        }
      };
    }, `${boardURL}/events`);
    await freezeBrowserClock(lee);
    await Promise.all([maya.goto(workspace), lee.goto(workspace)]);
    await expect(maya.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await expect(lee.getByRole('button', { name: 'Live, version 0' })).toBeVisible();

    const streamState = () => lee.evaluate(() => {
      const { source, ...observed } = (window as typeof window & { recoveryStream: ObservedStream }).recoveryStream;
      return { ...observed, open: source?.readyState === EventSource.OPEN };
    });
    const catchUpCursors: string[] = [];
    lee.on('response', response => {
      const url = new URL(response.url());
      if (url.pathname === `${boardURL}/catch-up` && response.ok()) {
        catchUpCursors.push(url.searchParams.get('afterSequence') ?? '');
      }
    });

    const save = maya.waitForResponse(response =>
      response.request().method() === 'POST' && new URL(response.url()).pathname === `${boardURL}/strokes`);
    await dragStroke(maya, [500, 405], [500, 490]);
    const receipt = await save;
    expect(receipt.status()).toBe(201);
    expect(await receipt.json()).toEqual({ sequence: 1 });
    const committed = await editor.request.get(boardURL);
    expect(committed.ok()).toBe(true);
    expect(await committed.json()).toMatchObject({ headSequence: 1, strokes: [receipt.request().postDataJSON()] });

    const connection = { subscriptions: 1, ready: 1, errors: 0, suppressed: ['1'], open: true };
    await expect.poll(streamState).toEqual(connection);
    const drawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
    expect(catchUpCursors).toEqual([]);

    await lee.clock.runFor(2000);
    await expect(lee.getByRole('button', { name: 'Live, version 1' }),
      'the first periodic check applies the stroke whose SSE notice was dropped').toBeVisible();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    expect(catchUpCursors).toEqual(['0']);

    await lee.clock.runFor(2000);
    await expect.poll(() => catchUpCursors).toEqual(['0', '1']);
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    expect(await streamState()).toEqual(connection);
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('reopening SSE recovers two committed pages and leaves History pinned', async ({ browser, baseURL }) => {
  const boardURL = `/boards/${reconnectBoardId}`;
  const fixtureStroke = { points: [{ x: 410, y: 350 }, { x: 410, y: 460 }], color: '#0000ff', width: 4 };
  runFixtureSql(`
    BEGIN;
    INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
      VALUES ('${reconnectBoardId}', 1, 'StrokeAdded', '${JSON.stringify(fixtureStroke)}'::jsonb);
    UPDATE whiteboard.boards SET last_sequence = 1 WHERE id = '${reconnectBoardId}';
    COMMIT;
  `);
  const proxy = await interruptibleStream(baseURL!, `${boardURL}/events`);
  const viewer = await accountContext(browser, 'lee', { baseURL: proxy.url,
  });
  try {
    const lee = await viewer.newPage();
    await freezeBrowserClock(lee);
    await lee.goto(`/workspace/${reconnectBoardId}`);
    await expect(lee.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    await lee.getByRole('button', { name: 'Open History' }).press('Enter');
    await lee.getByRole('button', { name: /^Version 1,/ }).press('Enter');
    await expect(lee.getByRole('button', { name: 'Viewing version 1, latest version 1' })).toBeVisible();
    const drawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');

    const cursors: string[] = [];
    lee.on('response', response => {
      const url = new URL(response.url());
      const cursor = url.searchParams.get('afterSequence');
      if (response.ok() && url.pathname === `${boardURL}/catch-up` && cursor !== null) cursors.push(cursor);
    });
    proxy.disconnect();
    await expect(lee.getByRole('status').getByText('Reconnecting', { exact: true })).toBeVisible();
    // Populate the real event log atomically while the viewer is disconnected.
    runFixtureSql(`
      BEGIN;
      INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
      SELECT '${reconnectBoardId}', seq, CASE WHEN seq = 103 THEN 'BoardCleared' ELSE 'StrokeAdded' END,
        CASE WHEN seq = 103 THEN '{}'::jsonb
          ELSE jsonb_build_object(
            'points', jsonb_build_array(jsonb_build_object('x', 10 * seq - 430, 'y', 410),
                                        jsonb_build_object('x', 10 * seq - 430, 'y', 480)),
            'color', '#990000', 'width', 4)
        END
      FROM generate_series(2, 105) AS seq;
      UPDATE whiteboard.boards SET last_sequence = 105 WHERE id = '${reconnectBoardId}';
      COMMIT;
    `);
    expect(cursors).toEqual([]);
    proxy.resume();
    await expect.poll(() => cursors, { timeout: 10000 }).toEqual(['1', '101']);
    expect(proxy.streamCount()).toBe(2);
    await expect(lee.getByRole('button', { name: 'Viewing version 1, latest version 105' })).toBeVisible();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect(lee.getByRole('button', { name: /^Version 103, Board cleared/ })).toBeVisible();

    const fresh = await viewer.request.get(boardURL);
    expect(fresh.ok()).toBe(true);
    expect(await fresh.json()).toMatchObject({ headSequence: 105, displayedSequence: 105,
      strokes: [610, 620].map(x => ({ points: [{ x, y: 410 }, { x, y: 480 }], color: '#990000', width: 4 })),
    });
    await lee.getByRole('button', { name: 'Return to live' }).press('Enter');
    await expect(lee.getByRole('button', { name: 'Live, version 105' })).toBeVisible();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 2 strokes');
    await lee.clock.runFor(50);
    for (const x of [610, 620]) {
      await expect.poll(() => inkAt(drawing, x, 450)).toBeGreaterThan(0);
    }
    expect(await inkAt(drawing, 410, 425)).toBe(0);
  } finally {
    proxy.resume();
    await viewer.close();
    await proxy.close();
  }
});

async function freezeBrowserClock(page: Page) {
  await page.clock.install({ time: new Date('2026-01-01T00:00:00Z') });
  await page.clock.pauseAt(new Date('2026-01-01T00:01:00Z'));
}

test('a failed catch-up keeps the cursor and lost access clears the pinned board', async ({ browser, baseURL }) => {
  const viewer = await accountContext(browser, 'lee', { baseURL,
  });
  const boardURL = `/boards/${accessBoardId}`;
  try {
    const lee = await viewer.newPage();
    await freezeBrowserClock(lee);
    await lee.goto(`/workspace/${accessBoardId}`);
    await expect(lee.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    const drawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    const tickAndExpect = async (cursor: string, status: number) => {
      const reply = lee.waitForResponse(response => {
        const url = new URL(response.url());
        return url.pathname === `${boardURL}/catch-up` && url.searchParams.get('afterSequence') === cursor;
      });
      await lee.clock.runFor(2000);
      expect((await reply).status()).toBe(status);
    };
    runFixtureSql(`
      BEGIN;
      INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
        VALUES ('${accessBoardId}', 1, 'StrokeAdded', '{"points":[{"x":500,"y":420}],"color":"#0000ff","width":4}');
      UPDATE whiteboard.boards SET last_sequence = 1 WHERE id = '${accessBoardId}';
      COMMIT;
    `);

    await lee.route(url => url.pathname === `${boardURL}/catch-up`,
      route => route.fulfill({ status: 503 }), { times: 1 });
    await tickAndExpect('0', 503);
    await expect(lee.getByText('Board may be out of date')).toBeVisible();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
    await tickAndExpect('0', 200);
    await expect(lee.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');

    await lee.getByRole('button', { name: 'Open History' }).press('Enter');
    const historyReply = lee.waitForResponse(response => {
      const url = new URL(response.url());
      return url.pathname === boardURL && url.searchParams.get('atSequence') === '1';
    });
    await lee.getByRole('button', { name: /^Version 1,/ }).press('Enter');
    expect((await historyReply).status()).toBe(200);
    await expect(lee.getByRole('button', { name: 'Viewing version 1, latest version 1' })).toBeVisible();
    await expect(lee.getByText('Loading version 1…', { exact: true })).toHaveCount(0);
    runFixtureSql(`DELETE FROM whiteboard.board_memberships WHERE board_id = '${accessBoardId}' AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = 'lee');`);
    await tickAndExpect('1', 403);
    await expect(lee.getByText('Access denied', { exact: true })).toBeVisible();
    await expect(drawing).toHaveCount(0);
    await expect(lee.getByRole('region', { name: 'History' })).toHaveCount(0);
  } finally {
    await viewer.close();
  }
});

test('two editors converge on both strokes after overlapping saves', async ({ browser, baseURL }) => {
  const editors = await Promise.all(['maya', 'lee'].map(username => accountContext(browser, username, { baseURL, viewport: { width: 1440, height: 900 } })));
  let release!: () => void;
  const hold = new Promise<void>(resolve => { release = resolve; });

  try {
    const pages = await Promise.all(editors.map(context => context.newPage()));
    const boardURL = `/boards/${sharedBoardId}`;
    const isSave = (url: URL) => url.pathname === `${boardURL}/strokes`;
    const submitted = new Map<Page, Stroke>();
    const lines = [{ from: 200, to: 260, y: 300 }, { from: 340, to: 400, y: 420 }];
    const drawings = pages.map(page => page.getByRole('img', { name: /Whiteboard drawing/ }));

    await Promise.all(pages.map(async page => {
      await page.goto(`/workspace/${sharedBoardId}`);
      await expect(page.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
      await page.route(isSave, async route => {
        submitted.set(page, route.request().postDataJSON());
        await hold;
        await route.continue();
      }, { times: 1 });
    }));

    // Hold both client requests at the same point so a fast first save cannot finish before the second starts.
    await Promise.all(pages.map((page, index) => {
      const { from, to, y } = lines[index];
      return dragStroke(page, [from, y], [to, y]);
    }));
    await expect.poll(() => submitted.size).toBe(2);
    for (const [index, drawing] of drawings.entries()) {
      const { from, to, y } = lines[index];
      const other = lines[1 - index];
      await expect.poll(() => inkAt(drawing, (from + to) / 2, y)).toBeGreaterThan(0);
      expect(await inkAt(drawing, (other.from + other.to) / 2, other.y)).toBe(0);
    }

    const replies = Promise.all(pages.map(page => page.waitForResponse(response =>
      isSave(new URL(response.url())) && response.request().method() === 'POST')));
    release();
    const savedSequences = await Promise.all((await replies).map(async reply => {
      expect(reply.status()).toBe(201);
      const { sequence } = await reply.json();
      return sequence;
    }));
    expect([...savedSequences].sort()).toEqual([1, 2]);

    for (const [index, page] of pages.entries()) {
      await expect(page.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
      await expect(drawings[index]).toHaveAccessibleName('Whiteboard drawing, 2 strokes');
      for (const { from, to, y } of lines) {
        await expect.poll(() => inkAt(drawings[index], (from + to) / 2, y)).toBeGreaterThan(0);
      }
    }

    const response = await editors[0].request.get(boardURL);
    expect(response.ok()).toBe(true);
    const saved = await response.json();
    expect(saved).toMatchObject({ role: 'EDITOR', headSequence: 2, displayedSequence: 2 });
    expect(saved.strokes).toHaveLength(2);
    for (const [index, sequence] of savedSequences.entries()) {
      expect(saved.strokes[sequence - 1]).toEqual(submitted.get(pages[index]));
    }
  } finally {
    release();
    await Promise.all(editors.map(context => context.close()));
  }
});

test('forks a selected version with independent ink and handles an uncertain response', async ({ browser, baseURL }, testInfo) => {
  const editor = await accountContext(browser, 'maya', { baseURL, viewport: { width: 1440, height: 900 },
  });
  const viewer = await accountContext(browser, 'lee', { baseURL,
  });
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const path = `/workspace/${forkBoardId}`;
    await Promise.all([maya.goto(path), lee.goto(path)]);
    await expect(maya.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    for (const [index, y] of [300, 360, 420].entries()) {
      await dragStroke(maya, [200, y], [260, y]);
      await expect(maya.getByRole('button', { name: `Live, version ${index + 1}` })).toBeVisible();
    }
    await lee.getByRole('button', { name: 'Open History' }).click();
    await lee.getByRole('button', { name: /^Version 1,/ }).click();
    await expect(lee.getByRole('button', { name: 'Viewing version 1, latest version 3' })).toBeVisible();
    await expect(lee.getByRole('button', { name: 'Fork this version' })).toHaveCount(0);

    await maya.getByRole('button', { name: 'Open History' }).click();
    const fork = maya.getByRole('button', { name: 'Fork this version' });
    const dialog = maya.getByRole('dialog', { name: 'Fork this version?' });
    await maya.getByRole('button', { name: /^Version 3,/ }).click();
    await expect(fork).toBeEnabled();
    await fork.press('Enter');
    await expect(dialog.getByRole('button', { name: 'Cancel' })).toBeFocused();
    await maya.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    await expect(fork).toBeFocused();

    const forkURL = `/boards/${forkBoardId}/forks`;
    const requests: number[] = [];
    maya.on('request', request => {
      if (request.method() === 'POST' && new URL(request.url()).pathname === forkURL) {
        requests.push(request.postDataJSON().atSequence);
      }
    });
    await maya.route(url => url.pathname === forkURL, route => route.fulfill({ status: 403 }), { times: 1 });
    await fork.click();
    await dialog.getByRole('button', { name: 'Create fork' }).click();
    await expect(dialog.getByRole('status')).toContainText('could not be created');
    await maya.route(url => url.pathname === forkURL, async route => {
      const response = await route.fetch({ maxRetries: 0 });
      expect(response.status()).toBe(201);
      await route.abort();
    }, { times: 1 });
    await dialog.getByRole('button', { name: 'Try again' }).click();
    await expect(dialog.getByRole('status')).toContainText('may have been created');
    await expect(dialog.getByRole('button', { name: 'Create fork' })).toHaveCount(0);
    await dialog.getByRole('button', { name: 'Back to history' }).click();
    await expect(fork).toBeFocused();
    await expect(maya.getByRole('button', { name: 'Viewing version 3, latest version 3' })).toBeVisible();
    expect(requests).toEqual([3, 3]);

    await maya.getByRole('button', { name: /^Version 0,/ }).click();
    await expect(maya.getByRole('img', { name: 'Whiteboard drawing, 0 strokes' })).toBeVisible();
    await fork.click();
    await dialog.getByRole('button', { name: 'Create fork' }).click();
    await expect(maya.getByRole('button', { name: 'Forked from Board 99999999, version 0' })).toBeVisible();
    await expect(maya.getByRole('img', { name: 'Whiteboard drawing, 0 strokes' })).toBeVisible();

    await maya.goto(path);
    await maya.getByRole('button', { name: 'Open History' }).click();
    await maya.getByRole('button', { name: /^Version 1,/ }).click();
    await expect(maya.getByRole('img', { name: 'Whiteboard drawing, 1 stroke' })).toBeVisible();
    await fork.click();
    await maya.setViewportSize({ width: 390, height: 844 });
    await maya.screenshot({ path: testInfo.outputPath('narrow-fork-confirmation.png') });
    await dialog.getByRole('button', { name: 'Create fork' }).click();
    const lineage = maya.getByRole('button', { name: 'Forked from Board 99999999, version 1' });
    await expect(lineage).toBeVisible();
    await expect(maya.getByRole('img', { name: 'Whiteboard drawing, 1 stroke' })).toBeVisible();
    await maya.reload();
    await expect(lineage).toBeVisible();
    await dragStroke(maya, [200, 480], [260, 480]);
    await expect(maya.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await lee.getByRole('button', { name: 'Return to live' }).click();
    await expect(lee.getByRole('button', { name: 'Live, version 3' })).toBeVisible();
    await expect(lee.getByRole('img', { name: 'Whiteboard drawing, 3 strokes' })).toBeVisible();
    expect(requests).toEqual([3, 3, 0, 1]);
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('clear requires confirmation and empties the shared board while preserving History', async ({ browser, baseURL }, testInfo) => {
  const editor = await accountContext(browser, 'maya', { baseURL,
  });
  const viewer = await accountContext(browser, 'lee', { baseURL,
  });
  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    const workspace = `/workspace/${clearBoardId}`;
    await Promise.all([maya.goto(workspace), lee.goto(workspace)]);
    await expect(maya.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await dragStroke(maya, [200, 300], [260, 300]);
    const viewerDrawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(viewerDrawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect(lee.getByRole('button', { name: 'Clear board' })).toHaveCount(0);

    const clear = maya.locator('header').getByRole('button', { name: 'Clear board' });
    await expect(clear.locator('svg')).toBeVisible();
    const dialog = maya.getByRole('dialog', { name: 'Clear board?' });
    await clear.press('Enter');
    await expect(dialog.getByRole('button', { name: 'Cancel' })).toBeFocused();
    await maya.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    await expect(clear).toBeFocused();
    await expect(viewerDrawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');

    await clear.click();
    await maya.setViewportSize({ width: 390, height: 844 });
    await maya.screenshot({ path: testInfo.outputPath('narrow-clear-confirmation.png') });
    await dialog.getByRole('button', { name: 'Clear board' }).click();
    await expect(maya.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await expect(viewerDrawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
    await lee.reload();
    await expect(viewerDrawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');

    await lee.getByRole('button', { name: 'Open History' }).click();
    await expect(lee.getByRole('button', { name: 'Version 2, Board cleared, Live' })).toBeVisible();
    await lee.getByRole('button', { name: /^Version 1, Board edited/ }).click();
    await expect(viewerDrawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect.poll(() => inkAt(viewerDrawing, 230, 300)).toBeGreaterThan(0);
    await lee.getByRole('button', { name: 'Return to live' }).click();
    await expect(viewerDrawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('draws outside the original frame and reloads the saved world points', async ({ browser, baseURL }) => {
  const editor = await accountContext(browser, 'maya', {
    baseURL, viewport: { width: 390, height: 844 },
  });
  try {
    const page = await editor.newPage();
    await page.goto(`/workspace/${edgeBoardId}`);
    await expect(page.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await dragStroke(page, [80, 120], [160, 120]);
    await expect(page.getByRole('button', { name: 'Live, version 1' })).toBeVisible();

    const scale = 390 / 1440;
    const expectedY = (120 - (844 - 900 * scale) / 2) / scale;
    const saved = await (await editor.request.get(`/boards/${edgeBoardId}`)).json();
    expect(saved.strokes).toHaveLength(1);
    const points = saved.strokes[0].points;
    expect(points[0].x).toBeCloseTo(80 / scale);
    expect(points[0].y).toBeCloseTo(expectedY);
    expect(points.at(-1).x).toBeCloseTo(160 / scale);
    expect(points.at(-1).y).toBeCloseTo(expectedY);

    await page.reload();
    const drawing = page.getByRole('img', { name: 'Whiteboard drawing, 1 stroke' });
    await expect.poll(() => inkAt(drawing, 120, 120)).toBeGreaterThan(0);
    expect(await (await editor.request.get(`/boards/${edgeBoardId}`)).json()).toEqual(saved);
  } finally {
    await editor.close();
  }
});

test('pans without saving, draws at the transformed coordinates, and carries the view through replay', async ({ browser, baseURL }) => {
  const editor = await accountContext(browser, 'maya', {
    baseURL, viewport: { width: 1440, height: 900 },
  });
  const viewer = await accountContext(browser, 'lee', {
    baseURL, viewport: { width: 1440, height: 900 },
  });
  try {
    const page = await editor.newPage();
    const boardURL = `/boards/${panBoardId}`;
    await page.goto(`/workspace/${panBoardId}`);
    const drawing = page.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(page.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await dragStroke(page, [200, 300], [260, 300]);
    await expect(page.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    const first = await (await viewer.request.get(boardURL)).json();

    const canvas = page.getByRole('region', { name: 'Whiteboard canvas' });
    await canvas.focus();
    await page.keyboard.down('Space');
    await drag(page, [200, 500], [400, 550]);
    await page.keyboard.up('Space');
    await expect.poll(() => inkAt(drawing, 430, 350)).toBeGreaterThan(0);
    expect(await inkAt(drawing, 230, 300)).toBe(0);
    expect(await (await viewer.request.get(boardURL)).json()).toEqual(first);

    await page.getByRole('button', { name: 'Open History' }).click();
    const [reply] = await Promise.all([
      page.waitForResponse(response => new URL(response.url()).pathname === `${boardURL}/strokes`),
      dragStroke(page, [400, 390], [460, 390]),
    ]);
    expect(reply.status()).toBe(201);
    await expect(page.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    const saved = await (await viewer.request.get(boardURL)).json();
    expect(saved.strokes[0]).toEqual(first.strokes[0]);
    expect(saved.strokes[1].points[0]).toEqual({ x: 200, y: 340 });
    expect(saved.strokes[1].points.at(-1)).toEqual({ x: 260, y: 340 });

    await page.getByRole('button', { name: /^Version 1,/ }).click();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect.poll(() => inkAt(drawing, 430, 350)).toBeGreaterThan(0);
    await expect.poll(() => inkAt(drawing, 430, 390)).toBe(0);
    await drag(page, [400, 550], [450, 550]);
    await page.getByRole('button', { name: 'Return to live' }).click();
    await expect.poll(() => inkAt(drawing, 480, 390)).toBeGreaterThan(0);
    await page.getByRole('button', { name: 'Reset view' }).click();
    await expect.poll(() => inkAt(drawing, 230, 340)).toBeGreaterThan(0);
    await page.getByRole('button', { name: 'Hand', exact: true }).click();
    await drag(page, [400, 550], [600, 550]);
    await expect.poll(() => inkAt(drawing, 430, 340)).toBeGreaterThan(0);
    await page.reload();
    await expect.poll(() => inkAt(drawing, 230, 340)).toBeGreaterThan(0);
    expect(await (await viewer.request.get(boardURL)).json()).toEqual(saved);

    const lee = await viewer.newPage();
    await lee.goto(`/workspace/${panBoardId}`);
    const viewerInk = lee.getByRole('img', { name: 'Whiteboard drawing, 2 strokes' });
    await expect(viewerInk).toBeVisible();
    await drag(lee, [220, 500], [420, 500]);
    await expect.poll(() => inkAt(viewerInk, 430, 340)).toBeGreaterThan(0);
    const viewerCanvas = lee.getByRole('region', { name: 'Whiteboard canvas' });
    await viewerCanvas.press('ArrowRight');
    await expect.poll(() => inkAt(viewerInk, 430, 340)).toBe(0);
    await viewerCanvas.press('ArrowLeft');
    await expect.poll(() => inkAt(viewerInk, 430, 340)).toBeGreaterThan(0);
    await expect(lee.getByRole('button', { name: 'Pen', exact: true })).toHaveCount(0);
    await expect(lee.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('one finger pans in Hand and a cancelled Pen gesture leaves no ink', async ({ browser, baseURL }) => {
  const editor = await accountContext(browser, 'maya', {
    baseURL, viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true,
  });
  try {
    const page = await editor.newPage();
    await page.goto(`/workspace/${touchPanBoardId}`);
    await expect(page.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    const hand = page.getByRole('button', { name: 'Hand', exact: true });
    const reset = page.getByRole('button', { name: 'Reset view' });
    await expect(hand.locator('svg')).toBeVisible();
    await expect(reset.locator('svg')).toBeVisible();
    await expect(hand).toHaveText('');
    await expect(reset).toHaveText('');
    const input = await editor.newCDPSession(page);
    const gesture = async (x1: number, x2: number, y: number, cancel = false) => {
      await input.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: x1, y }] });
      await input.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: x2, y }] });
      await input.send('Input.dispatchTouchEvent', { type: cancel ? 'touchCancel' : 'touchEnd', touchPoints: [] });
    };
    await page.getByRole('button', { name: 'Pen', exact: true }).tap();
    await gesture(90, 150, 420, true);
    await gesture(90, 150, 400);
    await expect(page.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    const drawing = page.getByRole('img', { name: 'Whiteboard drawing, 1 stroke' });
    expect(await inkAt(drawing, 120, 420)).toBe(0);
    await page.getByRole('button', { name: 'Switch to dark theme' }).tap();
    await expect(page.getByRole('button', { name: 'Switch to light theme' })).toBeVisible();
    await hand.tap();
    await expect(hand).toHaveAttribute('aria-pressed', 'true');
    await gesture(100, 160, 470);
    await expect.poll(() => inkAt(drawing, 180, 400)).toBeGreaterThan(0);
    await page.setViewportSize({ width: 450, height: 844 });
    await expect.poll(() => inkAt(drawing, 208, 397)).toBeGreaterThan(0);
    await page.setViewportSize({ width: 390, height: 844 });
    await reset.tap();
    await expect.poll(() => inkAt(drawing, 120, 400)).toBeGreaterThan(0);
    const saved = await (await editor.request.get(`/boards/${touchPanBoardId}`)).json();
    expect(saved).toMatchObject({ headSequence: 1, displayedSequence: 1 });
    expect(saved.strokes).toHaveLength(1);
  } finally {
    await editor.close();
  }
});

test('one saved stroke reaches a read-only viewer and survives reload', async ({ browser, baseURL }, testInfo) => {
  const editor = await accountContext(browser, 'maya', {
    baseURL, viewport: { width: 1440, height: 900 },
  });
  const viewer = await accountContext(browser, 'lee', {
    baseURL, viewport: { width: 1440, height: 900 },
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

    await maya.getByRole('button', { name: 'Pen', exact: true }).click();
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
  const editor = await accountContext(browser, 'maya', {
    baseURL, viewport: { width: 1440, height: 900 },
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
    await maya.getByRole('button', { name: 'Pen', exact: true }).click();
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
    await maya.keyboard.down('Space');
    await drag(maya, [500, 550], [580, 550]);
    await maya.keyboard.up('Space');
    await expect.poll(() => inkAt(drawing, 596, 400)).toBe(255);
    expect(await inkAt(drawing, 516, 400)).toBe(0);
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
  const editor = await accountContext(browser, 'maya', {
    baseURL, viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true,
  });
  const saves: { key: string; body: string | null }[] = [];
  const boardURL = `/boards/${touchBoardId}`;
  let holdCatchUp = false;
  let releaseCatchUp!: () => void;
  const catchUpGate = new Promise<void>(resolve => { releaseCatchUp = resolve; });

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
    await maya.route(url => url.pathname === `${boardURL}/catch-up`, async route => {
      if (holdCatchUp) await catchUpGate;
      await route.continue();
    });
    const input = await editor.newCDPSession(maya);
    const firstReply = new Promise<{ requestId: string; responseStatusCode?: number }>(
      resolve => input.once('Fetch.requestPaused', resolve),
    );
    await maya.getByRole('button', { name: 'Pen', exact: true }).tap();
    await input.send('Fetch.enable', { patterns: [{ urlPattern: `*${boardURL}/strokes`, requestStage: 'Response' }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: 110, y: 395, id: 1 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: 148, y: 418, id: 1 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    const reply = await firstReply;
    expect(reply.responseStatusCode).toBe(201);
    holdCatchUp = true;
    // Drop Spring's successful response after the stroke has committed.
    await input.send('Fetch.failRequest', { requestId: reply.requestId, errorReason: 'Failed' });
    await input.send('Fetch.disable');

    await expect(maya.getByRole('status').getByText('Save unconfirmed')).toBeVisible();
    const drawing = maya.getByRole('img', { name: /Whiteboard drawing/ });
    await expect.poll(() => inkAt(drawing, 129, 406)).toBe(0);
    await maya.screenshot({ path: testInfo.outputPath('narrow-save-unconfirmed.png') });
    await input.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: 200, y: 400, id: 2 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: 240, y: 400, id: 2 }] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await expect.poll(() => inkAt(maya.getByRole('img', { name: /Whiteboard drawing/ }), 220, 400)).toBeGreaterThan(0);
    expect(await inkAt(drawing, 129, 406)).toBe(0);
    expect(saves).toHaveLength(1);
    releaseCatchUp();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect.poll(() => inkAt(drawing, 129, 406)).toBeGreaterThan(0);
    const retry = await maya.getByRole('button', { name: 'Retry save' }).boundingBox();
    expect(retry).toBeTruthy();
    const tap = { x: retry!.x + retry!.width / 2, y: retry!.y + retry!.height / 2, id: 3 };
    await input.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [tap] });
    await input.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await expect.poll(() => saves.length).toBe(3);
    await expect(maya.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
    await expect(maya.getByRole('img', { name: 'Whiteboard drawing, 2 strokes' })).toBeVisible();
    await expect(maya.getByRole('button', { name: 'Clear board', exact: true })).toBeEnabled();
    expect(saves).toHaveLength(3);
    expect(saves[0].key).toBeTruthy();
    expect(saves[1]).toEqual(saves[0]);
    expect(saves[2].key).toBeTruthy();
    expect(saves[2].key).not.toBe(saves[0].key);

    const saved = await (await editor.request.get(boardURL)).json();
    expect(saved).toMatchObject({ headSequence: 2, displayedSequence: 2 });
    expect(saved.strokes).toEqual([JSON.parse(saves[0].body!), JSON.parse(saves[2].body!)]);
  } finally {
    releaseCatchUp();
    await editor.close();
  }
});

test('registers an account, renews the access cookie, and signs out', async ({ page, context }) => {
  await page.goto('/register');
  const username = `learner-${Date.now()}`;
  await page.getByLabel('Username').fill(username);
  await page.getByLabel('Password').fill('winter mist over a painted mountain');
  await page.getByRole('button', { name: 'Create account', exact: true }).click();
  await expect(page.getByText(username, { exact: true })).toBeVisible();

  const refresh = (await context.cookies()).find(cookie => cookie.name === 'WB_REFRESH');
  expect(refresh?.httpOnly).toBe(true);
  await context.clearCookies({ name: 'WB_ACCESS' });
  await page.reload();
  await expect(page.getByText(username, { exact: true })).toBeVisible();
  expect((await context.cookies()).find(cookie => cookie.name === 'WB_REFRESH')?.value).not.toBe(refresh?.value);

  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  expect((await context.request.get('/auth/me')).status()).toBe(401);
});

test('signs in on a workspace URL and returns there after authentication', async ({ page }) => {
  await page.goto(`/workspace/${boardId}`);
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  await page.getByLabel('Username').fill('maya');
  await page.getByLabel('Password').fill(process.env.WHITEBOARD_MAYA_PASSWORD!);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();
  await expect(page).toHaveURL(new RegExp(`/workspace/${boardId}$`));

  await page.getByRole('button', { name: 'Menu', exact: true }).click();
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  await expect(page.getByRole('img', { name: /Whiteboard drawing/ })).toHaveCount(0);
  expect((await page.request.get('/auth/me')).status()).toBe(401);
});

test('creates and lists a board, accepts a username invite, and applies live access changes', async ({ browser, baseURL }) => {
  const owner = await accountContext(browser, 'maya', { baseURL });
  const editor = await accountContext(browser, 'lee', { baseURL });
  try {
    const maya = await owner.newPage();
    await maya.goto('/');
    await maya.getByLabel('Board name').fill('Architecture sketches');
    await maya.getByRole('button', { name: 'Create board' }).click();
    await expect(maya.getByRole('heading', { name: 'Architecture sketches' })).toBeVisible();
    const workspace = maya.url();
    await maya.getByRole('button', { name: 'Menu', exact: true }).click();
    await maya.getByRole('link', { name: 'My boards' }).click();
    await maya.getByRole('link', { name: 'Architecture sketches' }).click();
    await expect(maya).toHaveURL(workspace);
    await maya.getByRole('button', { name: 'Menu', exact: true }).click();
    await maya.getByRole('link', { name: 'Manage access' }).click();
    await maya.getByLabel('Invitation role').selectOption('EDITOR');
    await maya.getByLabel('Username').fill('lee');
    await maya.getByRole('button', { name: 'Send invitation' }).click();
    await expect(maya.getByText('Invitation sent.')).toBeVisible();

    const lee = await editor.newPage();
    await lee.goto('/');
    const invite = lee.getByRole('listitem').filter({ hasText: 'Architecture sketches' });
    await invite.getByRole('button', { name: 'Accept' }).click();
    await expect(lee).toHaveURL(workspace);
    await expect(lee.getByRole('button', { name: 'Pen', exact: true })).toBeEnabled();

    const anotherMaya = await owner.newPage();
    await anotherMaya.goto(workspace);
    await lee.getByRole('button', { name: 'Pen', exact: true }).click();
    await lee.mouse.move(500, 410);
    await lee.mouse.down();
    await lee.mouse.move(580, 480, { steps: 6 });
    await lee.mouse.up();
    const canvas = anotherMaya.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(canvas).toHaveAccessibleName('Whiteboard drawing, 1 stroke');

    await maya.reload();
    await maya.getByLabel('Role for lee').selectOption('VIEWER');
    await expect(lee.getByRole('button', { name: 'Pen', exact: true })).toHaveCount(0);
    await expect(lee.getByRole('img', { name: /Whiteboard drawing/ })).toBeVisible();

    await maya.getByRole('button', { name: 'Remove lee' }).click();
    await expect(lee.getByText('Access denied', { exact: true })).toBeVisible();
    await expect(lee.getByRole('img', { name: /Whiteboard drawing/ })).toHaveCount(0);
  } finally {
    await Promise.all([owner.close(), editor.close()]);
  }
});

test('a share link survives sign-in, grants viewer access on accept, and can only be used once', async ({ browser, baseURL }) => {
  const owner = await accountContext(browser, 'maya', { baseURL });
  const guest = await browser.newContext({ baseURL, viewport: { width: 390, height: 844 } });
  try {
    const maya = await owner.newPage();
    await maya.goto('/');
    await maya.getByLabel('Board name').fill('View-only sketches');
    await maya.getByRole('button', { name: 'Create board' }).click();
    await expect(maya.getByRole('heading', { name: 'View-only sketches' })).toBeVisible();
    const workspace = maya.url();
    await maya.getByRole('button', { name: 'Menu', exact: true }).click();
    await maya.getByRole('link', { name: 'Manage access' }).click();
    await maya.getByRole('button', { name: 'Create share link' }).click();
    const linkField = maya.getByLabel('Share link', { exact: true });
    await expect(linkField).toHaveValue(/\/join#[A-Za-z0-9_-]{43}$/);
    const link = await linkField.inputValue();

    const lee = await guest.newPage();
    await lee.goto(link);
    await lee.getByLabel('Username').fill('lee');
    await lee.getByLabel('Password').fill(process.env.WHITEBOARD_LEE_PASSWORD!);
    await lee.getByRole('button', { name: 'Sign in', exact: true }).click();
    await expect(lee.getByRole('heading', { name: 'Join a board' })).toBeVisible();
    expect((await guest.request.get(new URL(workspace).pathname.replace('/workspace/', '/boards/'))).status()).toBe(403);

    await lee.getByRole('button', { name: 'Accept invitation' }).click();
    await expect(lee).toHaveURL(workspace);
    await expect(lee.getByRole('button', { name: 'Viewer permissions' })).toBeVisible();
    await expect(lee.getByRole('button', { name: 'Pen', exact: true })).toHaveCount(0);
    await lee.goto(link);
    await lee.getByRole('button', { name: 'Accept invitation' }).click();
    await expect(lee.getByRole('alert')).toHaveText('This share link is unavailable.');
  } finally {
    await Promise.all([owner.close(), guest.close()]);
  }
});

test('versioned edits move an existing stroke live while the original version remains in History', async ({ browser, baseURL }) => {
  const editor = await accountContext(browser, 'maya', { baseURL });
  const viewer = await accountContext(browser, 'lee', { baseURL });
  const path = `/boards/${shapeReplayBoardId}`;
  async function edit(action: object, sequence: number) {
    const before = await editor.request.get(path);
    const response = await editor.request.post(`${path}/shape-edits`, {
      data: action,
      headers: { 'X-CSRF-TOKEN': before.headers()['x-csrf-token'],
        'Idempotency-Key': globalThis.crypto.randomUUID() },
    });
    expect(response.status()).toBe(201);
    expect(await response.json()).toEqual({ sequence });
  }

  try {
    const maya = await editor.newPage();
    const lee = await viewer.newPage();
    await Promise.all([maya.goto(`/workspace/${shapeReplayBoardId}`), lee.goto(`/workspace/${shapeReplayBoardId}`)]);
    await expect(maya.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await dragStroke(maya, [500, 420], [560, 420]);
    const drawing = lee.getByRole('img', { name: /Whiteboard drawing/ });
    await expect.poll(() => inkAt(drawing, 530, 420)).toBeGreaterThan(0);

    const id = globalThis.crypto.randomUUID();
    await edit({ type: 'ShapeCreated', id, kind: 'RECTANGLE', x: 44, y: 20, width: 80, height: 55, color: 'blue' }, 2);
    await edit({ type: 'ShapeMoved', id: 'legacy-1', x: 700, y: 450 }, 3);
    await expect(lee.getByRole('button', { name: 'Live, version 3' })).toBeVisible();
    await expect.poll(() => inkAt(drawing, 730, 450)).toBeGreaterThan(0);
    await expect.poll(() => inkAt(drawing, 530, 420)).toBe(0);

    const freshBoard = await (await viewer.request.get(path)).json();
    expect(freshBoard.shapes).toEqual([
      expect.objectContaining({ id: 'legacy-1', kind: 'STROKE', x: 700, y: 450 }),
      expect.objectContaining({ id, kind: 'RECTANGLE', x: 44, y: 20 }),
    ]);

    await lee.getByRole('button', { name: 'Open History' }).click();
    await lee.getByRole('button', { name: /^Version 1,/ }).click();
    await expect.poll(() => inkAt(drawing, 530, 420)).toBeGreaterThan(0);
    await expect.poll(() => inkAt(drawing, 730, 450)).toBe(0);
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('draws rectangle, ellipse, and text through versioned creation commands', async ({ browser, baseURL }) => {
  const editor = await accountContext(browser, 'maya', { baseURL });
  const viewer = await accountContext(browser, 'lee', { baseURL });
  try {
    const page = await editor.newPage();
    const observing = await viewer.newPage();
    const url = `/workspace/${boardId}`;
    await Promise.all([page.goto(url), observing.goto(url)]);
    const path = `/boards/${boardId}`;
    const before = await (await viewer.request.get(path)).json();
    const startingVersion = `Live, version ${before.headSequence}`;
    await expect(page.getByRole('button', { name: startingVersion })).toBeVisible();
    await expect(observing.getByRole('button', { name: startingVersion })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Select', exact: true })).toHaveAttribute('aria-pressed', 'true');
    await page.getByRole('button', { name: 'Rectangle', exact: true }).click();
    await drag(page, [470, 360], [550, 405]);
    await page.getByRole('button', { name: 'Ellipse', exact: true }).click();
    await drag(page, [640, 370], [730, 440]);
    await page.getByRole('button', { name: 'Text', exact: true }).click();
    await page.mouse.click(680, 515);
    const input = page.getByRole('textbox', { name: 'Board text' });
    await expect(page.getByRole('dialog', { name: 'Place text' })).toHaveCount(0);
    await expect(input).toBeFocused();
    expect(await input.boundingBox()).toMatchObject({ x: 680, y: 515 });
    await input.fill('Sketch');
    await input.press('Shift+Enter');
    await input.pressSequentially('notes');
    await input.press('Enter');
    const sequence = before.headSequence + 3;
    await expect(observing.getByRole('button', { name: `Live, version ${sequence}` })).toBeVisible();
    await expect(observing.getByRole('img', { name: /Whiteboard drawing/ })).toHaveAccessibleName(/, 3 shapes$/);
    const board = await (await viewer.request.get(path)).json();
    expect(board.shapes.slice(-3)).toEqual([
      expect.objectContaining({ kind: 'RECTANGLE', x: 470, y: 360, data: expect.objectContaining({ width: 80, height: 45, filled: false }) }),
      expect.objectContaining({ kind: 'ELLIPSE', x: 640, y: 370, data: expect.objectContaining({ width: 90, height: 70, filled: false }) }),
      expect.objectContaining({ kind: 'TEXT', x: 680, y: 515, data: expect.objectContaining({ text: 'Sketch\nnotes' }) }),
    ]);
    await expect(page.getByRole('button', { name: `Live, version ${sequence}` })).toBeVisible();
    await page.getByRole('button', { name: 'Open History' }).click();
    await page.getByRole('button', { name: new RegExp(`^Version ${sequence},`) }).click();
    await page.getByRole('button', { name: 'Fork this version' }).click();
    await Promise.all([
      page.waitForURL(destination => destination.pathname.startsWith('/workspace/') && destination.pathname !== url),
      page.getByRole('button', { name: 'Create fork' }).click(),
    ]);
    const forkId = new URL(page.url()).pathname.split('/').at(-1);
    const fork = await (await editor.request.get(`/boards/${forkId}`)).json();
    expect(fork.shapes).toEqual(board.shapes);
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('selects the topmost object, retries a lost move receipt, and handles a competing delete', async ({ browser, baseURL }) => {
  const maya = await accountContext(browser, 'maya', { baseURL });
  const lee = await accountContext(browser, 'lee', { baseURL });
  try {
    const page = await maya.newPage();
    const path = `/boards/${toolEditBoardId}`;
    const write = async (account: typeof maya, data: object) => {
      const before = await account.request.get(path);
      return account.request.post(`${path}/shape-edits`, {
        data, headers: { 'X-CSRF-TOKEN': before.headers()['x-csrf-token'],
          'Idempotency-Key': globalThis.crypto.randomUUID() },
      });
    };
    const bottom = globalThis.crypto.randomUUID();
    const top = globalThis.crypto.randomUUID();
    for (const id of [bottom, top]) {
      expect((await write(maya, { type: 'ShapeCreated', id, kind: 'RECTANGLE', x: 450, y: 350,
        width: 90, height: 80, color: 'blue' })).status()).toBe(201);
    }
    await page.goto(`/workspace/${toolEditBoardId}`);
    await expect(page.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await page.getByRole('button', { name: 'Select', exact: true }).click();
    await page.mouse.click(475, 375);
    await expect(page.getByRole('button', { name: 'Delete selection' })).toBeEnabled();
    expect((await (await lee.request.get(path)).json()).headSequence).toBe(2);

    const keys: string[] = [];
    await page.route(`**${path}/shape-edits`, async route => {
      keys.push(route.request().headers()['idempotency-key']);
      if (keys.length === 1) {
        expect((await route.fetch()).status()).toBe(201);
        await route.abort();
      } else await route.continue();
    });
    await drag(page, [475, 375], [625, 425]);
    await expect(page.getByText('Edit unconfirmed')).toBeVisible();
    const [retry] = await Promise.all([
      page.waitForResponse(response => new URL(response.url()).pathname === `${path}/shape-edits`),
      page.getByRole('button', { name: 'Retry edit' }).click(),
    ]);
    expect(retry.status()).toBe(201);
    await expect(page.getByRole('button', { name: 'Live, version 3' })).toBeVisible();
    expect(keys).toHaveLength(2);
    expect(keys[1]).toBe(keys[0]);
    expect((await (await lee.request.get(path)).json()).shapes).toEqual([
      expect.objectContaining({ id: bottom, x: 450, y: 350 }),
      expect.objectContaining({ id: top, x: 600, y: 400 }),
    ]);

    await page.unroute(`**${path}/shape-edits`);
    let resume!: () => void;
    const gate = new Promise<void>(resolve => { resume = resolve; });
    let observed!: () => void;
    const requestHeld = new Promise<void>(resolve => { observed = resolve; });
    await page.route(`**${path}/shape-edits`, async route => {
      observed();
      await gate;
      await route.continue();
    }, { times: 1 });
    const moveResponse = page.waitForResponse(response => new URL(response.url()).pathname === `${path}/shape-edits`);
    try {
      await drag(page, [625, 425], [720, 470]);
      await requestHeld;
      expect((await write(lee, { type: 'ShapeDeleted', id: top })).status()).toBe(201);
    } finally {
      resume();
    }
    expect((await moveResponse).status()).toBe(409);
    await expect(page.getByText('Edit could not be applied.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Live, version 4' })).toBeVisible();
    await page.mouse.click(475, 375);
    await page.keyboard.press('Delete');
    await expect(page.getByRole('button', { name: 'Live, version 5' })).toBeVisible();
    expect((await (await lee.request.get(path)).json()).shapes).toEqual([]);
    const earlier = await (await lee.request.get(`${path}?atSequence=3`)).json();
    expect(earlier.shapes).toHaveLength(2);
  } finally {
    await Promise.all([maya.close(), lee.close()]);
  }
});

test('anchors Ctrl-wheel at the pointer, centers button zoom, and saves unscaled world coordinates', async ({ browser, baseURL }) => {
  const maya = await accountContext(browser, 'maya', { baseURL, viewport: { width: 1440, height: 900 } });
  const lee = await accountContext(browser, 'lee', { baseURL, viewport: { width: 390, height: 844 }, hasTouch: true });
  try {
    const page = await maya.newPage();
    const path = `/boards/${zoomBoardId}`;
    const url = `/workspace/${zoomBoardId}`;
    await page.goto(url);
    const drawing = page.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(page.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await dragStroke(page, [500, 300], [560, 300]);
    await expect(page.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    const before = await (await lee.request.get(path)).json();

    await page.mouse.move(500, 300);
    await page.mouse.wheel(40, 65);
    await expect.poll(() => inkAt(drawing, 490, 235)).toBeGreaterThan(0);
    expect(await inkAt(drawing, 530, 300)).toBe(0);
    expect(await (await lee.request.get(path)).json()).toEqual(before);
    await page.getByRole('button', { name: 'Reset view' }).click();

    await page.mouse.move(500, 300);
    await page.keyboard.down('Control');
    try { await page.mouse.wheel(0, -100); } finally { await page.keyboard.up('Control'); }
    await expect.poll(() => inkAt(drawing, 500, 300)).toBeGreaterThan(0);
    await expect.poll(() => inkAt(drawing, 570, 300)).toBeGreaterThan(0);
    expect(await (await lee.request.get(path)).json()).toEqual(before);

    const [saved] = await Promise.all([
      page.waitForResponse(response => new URL(response.url()).pathname === `${path}/strokes`),
      dragStroke(page, [600, 400], [650, 400]),
    ]);
    expect(saved.status()).toBe(201);
    await expect(page.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    const after = await (await lee.request.get(path)).json();
    expect(after.strokes[1].points[0]).toEqual({ x: 580, y: 380 });
    expect(after.strokes[1].points.at(-1)).toEqual({ x: 620, y: 380 });

    await page.getByRole('button', { name: 'Reset view' }).click();
    await expect.poll(() => inkAt(drawing, 530, 300)).toBeGreaterThan(0);
    await page.getByRole('button', { name: 'Open History' }).click();
    await page.getByRole('button', { name: /^Version 1,/ }).click();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await page.getByRole('button', { name: 'Zoom in', exact: true }).press('Enter');
    await expect.poll(() => inkAt(drawing, 470, 263)).toBeGreaterThan(0);
    await page.getByRole('button', { name: 'Reset view' }).press('Enter');
    await expect.poll(() => inkAt(drawing, 530, 300)).toBeGreaterThan(0);
    expect((await (await lee.request.get(path)).json()).headSequence).toBe(2);

    const narrow = await lee.newPage();
    await narrow.goto(url);
    const narrowDrawing = narrow.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(narrow.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await expect(narrow.getByRole('button', { name: 'Select', exact: true })).toHaveCount(0);
    await narrow.getByRole('button', { name: 'Zoom in', exact: true }).tap();
    await expect.poll(() => inkAt(narrowDrawing, 131, 371)).toBeGreaterThan(0);
    await narrow.getByRole('button', { name: 'Zoom out', exact: true }).tap();
    await expect.poll(() => inkAt(narrowDrawing, 144, 381)).toBeGreaterThan(0);
    await narrow.getByRole('button', { name: 'Open History' }).tap();
    await narrow.getByRole('button', { name: /^Version 1,/ }).tap();
    await expect(narrowDrawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await narrow.getByRole('button', { name: 'Zoom in', exact: true }).tap();
    await expect.poll(() => inkAt(narrowDrawing, 131, 371)).toBeGreaterThan(0);
    await narrow.getByRole('button', { name: 'Reset view' }).tap();
    await expect.poll(() => inkAt(narrowDrawing, 144, 381)).toBeGreaterThan(0);

    await page.getByRole('button', { name: 'Return to live' }).click();
    await expect(page.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await page.getByRole('button', { name: 'Close History' }).click();
    await page.getByRole('button', { name: 'Zoom in', exact: true }).click();
    await page.getByRole('button', { name: 'Pen', exact: true }).click();
    await page.mouse.move(820, 450);
    await page.mouse.down();
    await page.mouse.move(850, 450);
    await page.mouse.move(880, 465);
    await page.mouse.move(880, 435);
    await expect.poll(() => inkAt(drawing, 830, 450)).toBeGreaterThan(0);
    const canvas = drawing.locator('canvas').first();
    const pixels = () => canvas.evaluate((element: HTMLCanvasElement) => element.toDataURL());
    const preview = await pixels();
    const [smoothSave] = await Promise.all([
      page.waitForResponse(response => new URL(response.url()).pathname === `${path}/strokes`),
      page.mouse.up(),
    ]);
    expect(smoothSave.status(), await smoothSave.text()).toBe(201);
    await expect(page.getByRole('button', { name: 'Live, version 3' })).toBeVisible();
    await expect.poll(pixels).toBe(preview);
    const smoothed = await (await lee.request.get(path)).json();
    expect(smoothed.strokes[2].points).toHaveLength(6);
    await page.getByRole('button', { name: 'Open History' }).click();
    await page.getByRole('button', { name: /^Version 3,/ }).click();
    await expect(page.getByRole('button', { name: 'Viewing version 3, latest version 3' })).toBeVisible();
    await expect.poll(pixels).toBe(preview);
  } finally {
    await Promise.all([maya.close(), lee.close()]);
  }
});

test('retries a committed undo once, redoes after reload, and shows activity to a viewer', async ({ browser, baseURL }) => {
  const maya = await accountContext(browser, 'maya', { baseURL });
  const lee = await accountContext(browser, 'lee', { baseURL });
  try {
    const editor = await maya.newPage();
    const viewer = await lee.newPage();
    const url = `/workspace/${undoBoardId}`;
    await Promise.all([editor.goto(url), viewer.goto(url)]);
    await expect(editor.getByRole('button', { name: 'Live, version 0' })).toBeVisible();
    await dragStroke(editor, [450, 350], [520, 350]);
    const drawing = viewer.getByRole('img', { name: /Whiteboard drawing/ });
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');
    await expect(viewer.getByRole('button', { name: 'Undo', exact: true })).toHaveCount(0);

    const keys: string[] = [];
    await editor.route(`**/boards/${undoBoardId}/undo`, async route => {
      keys.push(route.request().headers()['idempotency-key']);
      if (keys.length === 1) {
        expect((await route.fetch()).status()).toBe(201);
        await route.abort();
      } else {
        await route.continue();
      }
    });
    await editor.keyboard.press('Control+z');
    await expect(editor.getByRole('status')).toHaveText('Undo unconfirmed');
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
    const [retry] = await Promise.all([
      editor.waitForResponse(response => new URL(response.url()).pathname === `/boards/${undoBoardId}/undo`),
      editor.getByRole('button', { name: 'Retry undo' }).click(),
    ]);
    expect(retry.status()).toBe(201);
    expect(keys).toEqual([keys[0], keys[0]]);
    await expect(editor.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await editor.reload();
    await expect(editor.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await editor.getByRole('button', { name: 'Text', exact: true }).click();
    await editor.mouse.click(700, 460);
    const draft = editor.getByRole('textbox', { name: 'Board text' });
    await draft.pressSequentially('x');
    await draft.press('Control+z');
    await expect(draft).toHaveValue('');
    await draft.press('Escape');
    await editor.keyboard.press('Control+y');
    await expect(viewer.getByRole('button', { name: 'Live, version 3' })).toBeVisible();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 1 stroke');

    await viewer.getByRole('button', { name: 'Menu', exact: true }).click();
    await viewer.getByRole('button', { name: 'Activity', exact: true }).click();
    const activity = viewer.getByRole('dialog', { name: 'Board activity' });
    await expect(activity.getByRole('listitem').first()).toContainText('Redid an action');
    await expect(activity.getByRole('listitem').first()).toContainText('maya');
    await expect(activity.getByRole('listitem').first().locator('time')).toBeVisible();
    await expect(activity.getByRole('listitem').nth(1)).toContainText('Undid an action');
    await activity.getByRole('button', { name: 'Close' }).click();
    await viewer.getByRole('button', { name: 'Open History' }).click();
    await viewer.getByRole('button', { name: /^Version 2,/ }).click();
    await expect(drawing).toHaveAccessibleName('Whiteboard drawing, 0 strokes');
  } finally {
    await Promise.all([maya.close(), lee.close()]);
  }
});

test('fills and rotates a diamond as shared edits while a fork keeps its original angle', async ({ browser, baseURL }) => {
  const editor = await accountContext(browser, 'maya', { baseURL });
  const viewer = await accountContext(browser, 'lee', { baseURL });
  try {
    const page = await editor.newPage();
    const observing = await viewer.newPage();
    const url = `/workspace/${appearanceBoardId}`;
    const path = `/boards/${appearanceBoardId}`;
    await Promise.all([page.goto(url), observing.goto(url)]);
    const ink = observing.getByRole('img', { name: /Whiteboard drawing/ });
    await page.getByRole('button', { name: 'Text', exact: true }).click();
    await page.mouse.click(490, 338);
    const input = page.getByRole('textbox', { name: 'Board text' });
    await input.fill('Note');
    await input.press('Enter');
    await expect(page.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    await page.getByRole('button', { name: 'Diamond', exact: true }).click();
    await drag(page, [440, 300], [600, 380]);
    await expect(observing.getByRole('button', { name: 'Live, version 2' })).toBeVisible();
    await expect.poll(() => inkAt(ink, 440, 340)).toBeGreaterThan(0);
    expect(await inkAt(ink, 565, 350)).toBe(0);

    await page.getByRole('button', { name: 'Select', exact: true }).click();
    await page.mouse.click(501, 354);
    await expect(page.getByRole('button', { name: 'Delete selection' })).toBeEnabled();
    await expect(page.getByRole('button', { name: 'Rotate shape', exact: true })).toHaveCount(0);

    await page.mouse.click(440, 340, { button: 'right' });
    const menu = page.getByRole('group', { name: 'Shape options' });
    await expect(menu.getByRole('button', { name: 'Fill shape' })).toBeFocused();
    await menu.getByRole('button', { name: 'Fill shape' }).press('Enter');
    await expect(observing.getByRole('button', { name: 'Live, version 3' })).toBeVisible();
    await expect.poll(() => inkAt(ink, 565, 350)).toBeGreaterThan(0);
    await expect(page.getByRole('button', { name: 'Live, version 3' })).toBeVisible();

    const handle = await page.getByRole('button', { name: 'Rotate shape', exact: true }).boundingBox();
    if (!handle) throw new Error('Rotation handle is missing');
    await drag(page, [handle.x + handle.width / 2, handle.y + handle.height / 2], [586, 340]);
    await expect(observing.getByRole('button', { name: 'Live, version 4' })).toBeVisible();
    const live = await (await viewer.request.get(path)).json();
    expect(live.shapes[1]).toMatchObject({ kind: 'DIAMOND', x: 440, y: 300, data: { filled: true, rotation: 90 } });
    await expect.poll(() => inkAt(ink, 520, 270)).toBeGreaterThan(0);
    expect(await inkAt(ink, 565, 350)).toBe(0);

    await expect(page.getByRole('button', { name: 'Live, version 4' })).toBeVisible();
    await page.getByRole('button', { name: 'Undo', exact: true }).click();
    await expect(observing.getByRole('button', { name: 'Live, version 5' })).toBeVisible();
    await expect.poll(() => inkAt(ink, 565, 350)).toBeGreaterThan(0);
    await page.getByRole('button', { name: 'Redo', exact: true }).click();
    await expect(observing.getByRole('button', { name: 'Live, version 6' })).toBeVisible();

    await page.getByRole('button', { name: 'Open History' }).click();
    await page.getByRole('button', { name: /^Version 3,/ }).click();
    await expect(page.getByRole('button', { name: 'Viewing version 3, latest version 6' })).toBeVisible();
    await page.getByRole('button', { name: 'Fork this version' }).click();
    await Promise.all([
      page.waitForURL(destination => destination.pathname.startsWith('/workspace/') && destination.pathname !== url),
      page.getByRole('button', { name: 'Create fork' }).click(),
    ]);
    const forkId = new URL(page.url()).pathname.split('/').at(-1);
    const fork = await (await editor.request.get(`/boards/${forkId}`)).json();
    expect(fork.shapes[1].data).toMatchObject({ filled: true });
    expect(fork.shapes[1].data).not.toHaveProperty('rotation');
  } finally {
    await Promise.all([editor.close(), viewer.close()]);
  }
});

test('captures drawing style and returns to Select only after a valid shape', async ({ browser, baseURL }) => {
  const owner = await accountContext(browser, 'maya', { baseURL });
  try {
    const page = await owner.newPage();
    const path = `/boards/${styleBoardId}`;
    await page.goto(`/workspace/${styleBoardId}`);
    const pen = page.getByRole('button', { name: 'Pen', exact: true });
    const text = page.getByRole('button', { name: 'Text', exact: true });
    const select = page.getByRole('button', { name: 'Select', exact: true });
    const slider = page.getByRole('slider', { name: 'Stroke width' });
    const diamond = page.getByRole('button', { name: 'Diamond', exact: true });
    await pen.click();
    await expect(slider).toHaveAttribute('aria-valuetext', '8 board units');
    await expect(page.getByRole('group', { name: 'Drawing color' }).getByRole('button')).toHaveCount(5);
    await page.getByRole('button', { name: 'Red', exact: true }).click();
    await slider.press('End');
    await expect(slider).toHaveAttribute('aria-valuetext', '12 board units');
    await drag(page, [500, 420], [580, 420]);
    await expect(page.getByRole('button', { name: 'Live, version 1' })).toBeVisible();
    await expect(pen).toHaveAttribute('aria-pressed', 'true');
    await page.getByRole('button', { name: 'Green', exact: true }).click();
    await slider.press('Home');
    await drag(page, [500, 450], [580, 450]);
    await expect(page.getByRole('button', { name: 'Live, version 2' })).toBeVisible();

    await diamond.click();
    await expect(slider).toHaveAttribute('aria-valuetext', '3 board units');
    await slider.press('End');
    await page.mouse.click(650, 280);
    await expect(diamond).toHaveAttribute('aria-pressed', 'true');
    await page.mouse.move(650, 280);
    await page.mouse.down();
    await page.mouse.move(700, 330, { steps: 3 });
    await page.keyboard.press('Escape');
    await page.mouse.up();
    await expect(diamond).toHaveAttribute('aria-pressed', 'true');
    await drag(page, [650, 280], [750, 380]);
    await expect(select).toHaveAttribute('aria-pressed', 'true');
    await expect(page.getByRole('button', { name: 'Live, version 3' })).toBeVisible();

    await text.click();
    await expect(slider).toHaveCount(0);
    await page.getByRole('button', { name: 'Purple', exact: true }).click();
    await page.mouse.click(690, 410);
    const draft = page.getByRole('textbox', { name: 'Board text' });
    await draft.fill('Style sample');
    await draft.press('Enter');
    await expect(page.getByRole('button', { name: 'Live, version 4' })).toBeVisible();
    await expect(text).toHaveAttribute('aria-pressed', 'true');

    const latest = await (await owner.request.get(path)).json();
    expect(latest.strokes).toMatchObject([{ color: '#dc2626', width: 12 }, { color: '#15803d', width: 2 }]);
    expect(latest.shapes[2]).toMatchObject({ kind: 'DIAMOND', x: 650, y: 280, data: { color: '#15803d', outlineWidth: 10, filled: false } });
    expect(latest.shapes[3]).toMatchObject({ kind: 'TEXT', data: { text: 'Style sample', color: '#7e22ce' } });
    await page.reload();
    await expect(page.getByRole('button', { name: 'Live, version 4' })).toBeVisible();
    const ink = page.getByRole('img', { name: /Whiteboard drawing/ });
    await expect.poll(() => inkAt(ink, 700, 280)).toBe(255);
    expect(await inkAt(ink, 700, 330)).toBe(0);
    expect(await inkAt(ink, 540, 424)).toBe(255);
    expect(await inkAt(ink, 540, 454)).toBe(0);
    await page.getByRole('button', { name: 'Open History' }).click();
    await page.getByRole('button', { name: /^Version 3,/ }).click();
    await expect(ink).toHaveAccessibleName('Whiteboard drawing, 2 strokes, 1 shape');
    await expect.poll(() => inkAt(ink, 700, 280)).toBe(255);
  } finally {
    await owner.close();
  }
});
