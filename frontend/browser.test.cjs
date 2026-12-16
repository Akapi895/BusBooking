// Optional real-browser checks; see README for Playwright setup. API responses are isolated fixtures.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createServer } = require('node:http');
const { readFile } = require('node:fs/promises');
const { join } = require('node:path');
let chromium;
try { ({ chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')); } catch { /* Optional tool, no app dependency. */ }

async function browserPage(t, { loggedIn = true } = {}) {
  const server = createServer(async (req, res) => {
    try {
      const name = new URL(req.url, 'http://localhost').pathname.slice(1) || 'index.html';
      if (!['index.html', 'app.js', 'config.js', 'style.css', 'favicon.svg', 'shared/ui.js', 'shared/api.js'].includes(name)) { res.writeHead(404).end(); return; }
      const body = await readFile(join(__dirname, name));
      res.setHeader('Content-Type', name.endsWith('.svg') ? 'image/svg+xml' : name.endsWith('.js') ? 'text/javascript' : name.endsWith('.css') ? 'text/css' : 'text/html');
      res.end(body);
    } catch { res.writeHead(500).end(); }
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise((resolve) => { server.closeAllConnections(); server.close(resolve); }));
  const browser = await chromium.launch({ headless: true, ...(process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : {}) });
  t.after(() => browser.close());
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 } });
  if (loggedIn) await context.addInitScript(() => sessionStorage.setItem('token', 'isolated-browser-token'));
  const page = await context.newPage();
  page.setDefaultTimeout(10000);
  const errors = [];
  page.on('pageerror', (error) => errors.push(error.message));
  page.on('console', (message) => { if (message.type() === 'error') errors.push(message.text()); });
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ status: 200, body: '' }));
  await page.route('https://fonts.gstatic.com/**', (route) => route.fulfill({ status: 200, body: '' }));
  // An explicit empty favicon avoids unrelated 404 console noise.
  await page.route('**/favicon.ico', (route) => route.fulfill({ status: 204 }));
  const state = { now: Date.now(), bookings: [], creates: 0, deletes: 0, confirms: 0, seats: 10, requests: [] };
  const trip = (id) => ({ id, origin: 'Hà Nội', destination: 'Hải Phòng', operatorName: 'Nhà xe kiểm thử', price: 100000, availableSeats: id === 1 ? state.seats : 10, status: 'SCHEDULED', departureTime: '2026-12-20T08:00:00', arrivalTime: '2026-12-20T10:00:00' });
  const profile = { role: 'USER', id: 1, fullName: 'Người dùng kiểm thử', email: 'test@example.com', phone: '0901234567' };
  const expire = () => {
    for (const b of state.bookings) if (b.status === 'HELD' && Date.parse(b.holdExpiresAt) <= state.now) {
      b.status = 'EXPIRED'; state.seats += b.quantity; b.holdExpiresAt = null;
    }
  };
  await page.route('**/api/**', async (route) => {
    const request = route.request(), url = new URL(request.url()), path = url.pathname;
    const method = request.method();
    state.requests.push({ path, query: url.search, method });
    expire();
    let body;
    const headers = { Date: new Date(state.now).toUTCString(), 'Content-Type': 'application/json' };
    const paged = (items) => {
      const index = Number(url.searchParams.get('page') || 0), size = Number(url.searchParams.get('size') || 20);
      Object.assign(headers, { 'X-Page': String(index), 'X-Page-Size': String(size), 'X-Total-Count': String(items.length), 'X-Total-Pages': String(Math.ceil(items.length / size)) });
      return items.slice(index * size, (index + 1) * size);
    };
    if (path === '/api/auth/me' || path === '/api/users/me') body = profile;
    else if (path === '/api/locations') body = [{ id: 1, name: 'Hà Nội' }, { id: 2, name: 'Hải Phòng' }];
    else if (path === '/api/trips') body = paged(Array.from({ length: 201 }, (_, i) => trip(i + 1)));
    else if (/^\/api\/trips\/\d+$/.test(path)) body = trip(Number(path.split('/').at(-1)));
    else if (path === '/api/users/me/bookings') body = paged(state.bookings
      .filter((b) => !url.searchParams.has('status') || b.status === url.searchParams.get('status'))
      .toReversed().map((b) => ({ ...b, trip: trip(b.tripId) })));
    else if (path === '/api/bookings' && method === 'POST') {
      const data = request.postDataJSON();
      state.creates++;
      body = { ...data, id: state.creates, bookingCode: `BK-${state.creates}`, status: 'HELD', totalAmount: data.quantity * 100000, holdExpiresAt: new Date(state.now + 180000).toISOString() };
      state.bookings.push(body); state.seats -= data.quantity;
    } else if (/^\/api\/bookings\/\d+(\/confirm)?$/.test(path)) {
      body = state.bookings.find((b) => b.id === Number(path.split('/')[3]));
      if (method === 'DELETE') { state.deletes++; state.seats += body.quantity; body.status = 'CANCELLED'; }
      if (path.endsWith('/confirm')) { state.confirms++; body.status = 'CONFIRMED'; body.holdExpiresAt = null; }
    } else throw new Error(`Unexpected fixture API request: ${method} ${url}`);
    await route.fulfill({ status: path === '/api/bookings' && method === 'POST' ? 201 : 200, headers, body: JSON.stringify(body) });
  });
  await page.clock.install({ time: new Date(state.now) });
  await page.goto(`http://127.0.0.1:${server.address().port}`);
  await page.locator('#trips [data-book]').first().waitFor();
  t.after(() => assert.deepEqual(errors, [], 'No browser console or script errors'));
  return {
    page, state,
    async advance(ms) { state.now += ms; await page.clock.fastForward(ms); },
    async hold() {
      await page.locator('#trips [data-book]').first().click();
      await page.locator('#quantity').fill('2');
      await page.getByRole('button', { name: 'Giữ chỗ', exact: true }).click();
      await page.locator('#book-hold').waitFor({ state: 'visible' });
    },
  };
}

const options = { timeout: 45000, skip: !chromium && 'Install Playwright or set PLAYWRIGHT_MODULE; see frontend/README.md' };

for (const loggedIn of [false, true]) {
  test(`real browser: ${loggedIn ? 'USER' : 'GUEST'} navigation only exposes passenger views`, options, async (t) => {
    const { page, state } = await browserPage(t, { loggedIn });
    const menu = await page.locator('nav [data-view]:visible').evaluateAll(buttons => buttons.map(b => b.dataset.view));
    assert.deepEqual(menu, loggedIn ? ['search', 'bookings', 'account'] : ['search']);
    const views = await page.locator('section[id^="view-"]').evaluateAll(sections => sections.map(s => s.id));
    assert.deepEqual(views, ['view-search', 'view-bookings', 'view-account', 'view-auth']);
    assert.equal(state.creates, 0);
  });
}

test('real browser: X, countdown, reopen, F5 and confirmation preserve a single hold', options, async (t) => {
  const p = await browserPage(t);
  await p.hold();
  await p.page.locator('#book-close').click();
  assert.equal(await p.page.locator('#book-dialog').evaluate((el) => el.open), false);
  await p.advance(60000);
  await p.page.locator('#hold-list [data-hold]').click();
  await p.page.waitForFunction(() => document.querySelector('#book-dialog').open);
  const left = await p.page.locator('#hold-countdown').textContent();
  assert.match(left, /^0[12]:/);
  await p.page.locator('#book-close').click();
  await p.page.reload();
  await p.page.locator('#hold-list [data-hold]').waitFor();
  const beforeHistory = p.state.requests.length;
  await p.page.getByRole('button', { name: 'Vé của tôi', exact: true }).click();
  await p.page.locator('#bookings [data-hold]').waitFor();
  assert.match(await p.page.locator('#bookings').textContent(), /Hà Nội → Hải Phòng/);
  assert.equal(p.state.requests.slice(beforeHistory).filter(r => r.path.startsWith('/api/trips/')).length, 0);
  await p.page.locator('#bookings [data-hold]').click();
  await p.page.waitForFunction(() => document.querySelector('#book-dialog').open);
  assert.equal(await p.page.locator('#hold-countdown').textContent(), left);
  assert.equal(p.state.creates, 1);
  assert.equal(p.state.deletes, 0);
  assert.equal(p.state.confirms, 0);
  assert.equal(p.state.seats, 8);
  await p.page.locator('#hold-confirm').click();
  await p.page.locator('#book-done').waitFor({ state: 'visible' });
  assert.equal(p.state.confirms, 1);
  assert.equal(p.state.seats, 8);
});

test('real browser: closing a modal then expiry updates history without client cancellation', options, async (t) => {
  const p = await browserPage(t);
  await p.hold();
  await p.page.locator('#book-close').click();
  await p.advance(181000);
  await p.page.getByRole('button', { name: 'Vé của tôi', exact: true }).click();
  await p.page.waitForFunction(() => document.querySelector('#bookings').textContent.includes('Hết hạn giữ chỗ'));
  assert.equal(p.state.seats, 10);
  assert.equal(p.state.creates, 1);
  assert.equal(p.state.deletes, 0);
  assert.equal(p.state.confirms, 0);
});

test('real browser: page numbers, previous and next change the actual requested API page', options, async (t) => {
  const { page, state } = await browserPage(t);
  await page.locator('#trip-pages [data-page="2"]').click();
  await page.waitForFunction(() => document.querySelector('#trip-pages [aria-current="page"]').dataset.page === '2');
  await page.locator('#trip-prev').click();
  await page.waitForFunction(() => document.querySelector('#trip-pages [aria-current="page"]').dataset.page === '1');
  await page.locator('#trip-next').click();
  await page.waitForFunction(() => document.querySelector('#trip-pages [aria-current="page"]').dataset.page === '2');
  await page.locator('#trip-pages [data-page="10"]').click();
  await page.waitForFunction(() => document.querySelector('#trip-next').disabled);
  assert.equal(await page.locator('#trips [data-book]').count(), 1);
  assert.ok(state.requests.some((r) => r.path === '/api/trips' && r.query.includes('page=10')
    && new URLSearchParams(r.query).get('compact') === 'true'));
});

test('real browser: native password select-all, partial deletion and reveal remain usable', options, async (t) => {
  const { page } = await browserPage(t);
  const selectAll = process.platform === 'darwin' ? 'Meta+A' : 'Control+A';
  for (const [id, screen] of [['login-password', 'login'], ['reg-password', 'register'], ['reset-password', 'reset'], ['current-password', 'account'], ['new-password', 'account']]) {
    await page.evaluate((screen) => screen === 'account' ? show('account') : showAuth(screen), screen);
    const input = page.locator('#' + id);
    await input.fill('Abcdefg!');
    await input.press(selectAll);
    await input.press('Backspace');
    assert.equal(await input.inputValue(), '', `${id}: native select-all deletion`);
    await input.fill('Abcdefg!');
    await input.evaluate((el) => { el.focus(); el.setSelectionRange(1, 4); });
    await input.press('Backspace');
    assert.equal(await input.inputValue(), 'Aefg!', `${id}: partial deletion`);
    await input.evaluate((el) => { el.focus(); el.setSelectionRange(1, 3); });
    await input.locator('..').locator('[data-toggle-pw]').click();
    assert.equal(await input.getAttribute('type'), 'text');
    assert.deepEqual(await input.evaluate((el) => [el.selectionStart, el.selectionEnd]), [1, 3]);
    assert.equal(await input.evaluate((el) => document.activeElement === el), true);
  }
});

test('real browser: validation feedback and responsive views have no horizontal overflow', options, async (t) => {
  const p = await browserPage(t);
  await p.page.evaluate(() => showAuth('register'));
  const input = p.page.locator('#reg-password');
  await input.fill('Short1!');
  assert.equal(await p.page.locator('#register-form button.primary').isDisabled(), true);
  assert.equal(await p.page.locator('#register-form [data-rule="length"]').getAttribute('class'), null);
  await input.fill('a long passphrase');
  assert.equal(await p.page.locator('#register-form button.primary').isDisabled(), false);
  assert.equal(await p.page.locator('#register-form .password-rules .met').count(), 1);
  for (const width of [320, 390, 768, 1280]) {
    const height = width === 320 ? 568 : width === 390 ? 844 : 900;
    await p.page.setViewportSize({ width, height });
    assert.equal(await p.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true, `registration at ${width}px`);
    await p.page.evaluate(() => show('search'));
    await p.page.locator('#trips [data-book]').first().waitFor();
    assert.equal(await p.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true, `search/pager at ${width}px`);
    await p.page.locator('#trips [data-book]').first().click();
    await p.page.locator('#book-close').waitFor({ state: 'visible' });
    assert.equal(await p.page.locator('#book-close').isVisible(), true);
    assert.equal(await p.page.locator('#book-dialog').evaluate((dialog) =>
      dialog.scrollHeight <= dialog.clientHeight || ['auto', 'scroll'].includes(getComputedStyle(dialog).overflowY)),
    true, `dialog content must remain scrollable at ${width}x${height}`);
    if (!p.state.creates) {
      await p.page.getByRole('button', { name: 'Giữ chỗ', exact: true }).click();
      await p.page.locator('#book-hold').waitFor({ state: 'visible' });
    }
    const bounds = await p.page.locator('#book-dialog').boundingBox();
    assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= width, `dialog at ${width}px`);
    assert.ok(bounds.y >= 0 && bounds.y + bounds.height <= height, `dialog height at ${width}x${height}`);
    if (process.env.BROWSER_SCREENSHOT_DIR) await p.page.screenshot({ path: join(process.env.BROWSER_SCREENSHOT_DIR, `booking-${width}.png`) });
    await p.page.locator('#book-close').click();
    await p.page.evaluate(() => showAuth('register'));
  }
});
