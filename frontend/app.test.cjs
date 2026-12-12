const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { test } = require('node:test');
const vm = require('node:vm');

const source = readFileSync(`${__dirname}/app.js`, 'utf8');
const serverDate = 'Tue, 01 Dec 2026 03:05:00 GMT';
const booking = {
  id: 7, bookingCode: 'BK-7', tripId: 1, quantity: 2, totalAmount: 200000,
  status: 'HELD', bookedAt: '2026-12-01T10:00:00', holdExpiresAt: '2026-12-01T10:10:00',
};

async function page(apiOrigin = '', hostname = 'localhost', stored = []) {
  const elements = new Map();
  const demoNotes = [{ hidden: true }, { hidden: true }];
  const navButtons = ['search', 'bookings', 'account', 'stress'].map((view) => {
    const attrs = new Map();
    return {
      dataset: { view },
      classList: { toggle() {} },
      setAttribute(k, v) { attrs.set(k, v); },
      removeAttribute(k) { attrs.delete(k); },
      getAttribute(k) { return attrs.get(k); },
    };
  });
  const storage = new Map(stored);
  const intervals = new Map();
  const requests = [];
  let elapsed = 0;
  let wallTime = Date.parse('2030-01-01T00:00:00Z'); // A deliberately wrong client clock.
  let nextId = 0;
  const element = (selector) => {
    if (!elements.has(selector)) {
      const attrs = new Map();
      elements.set(selector, {
        hidden: true, disabled: false, textContent: '', value: '', values: {}, listeners: new Map(),
        classList: { toggle() {} }, querySelector: (s) => element(`${selector} ${s}`),
        setAttribute(k, v) { attrs.set(k, v); },
        removeAttribute(k) { attrs.delete(k); },
        getAttribute(k) { return attrs.get(k); },
        reset() {},
        focus() {},
        addEventListener(type, listener) { this.listeners.set(type, listener); },
        close() { this.open = false; this.listeners.get('close')?.(); },
      });
    }
    return elements.get(selector);
  };
  class ClientDate extends Date { static now() { return wallTime; } }
  const context = vm.createContext({
    Date: ClientDate, atob, performance: { now: () => elapsed }, crypto: require('node:crypto').webcrypto,
    document: {
      querySelector: element,
      querySelectorAll: (s) => (s === '.demo-note' ? demoNotes : s === 'nav [data-view]' ? navButtons : []),
    },
    sessionStorage: {
      getItem: (k) => storage.get(k) ?? null,
      setItem: (k, v) => storage.set(k, String(v)),
      removeItem: (k) => storage.delete(k),
    },
    window: { BUSBOOKING_API: apiOrigin, location: { hostname }, scrollTo() {} },
    FormData: class { constructor(form) { this.form = form; } [Symbol.iterator]() { return Object.entries(this.form.values)[Symbol.iterator](); } },
    URLSearchParams, Uint8Array, setTimeout: () => ++nextId, clearTimeout() {},
    setInterval: (fn) => { intervals.set(++nextId, fn); return nextId; },
    clearInterval: (id) => intervals.delete(id),
    fetch: async (url, options) => {
      requests.push({ url, ...options });
      if (url === apiOrigin + '/api/bookings' || url.endsWith('/confirm') || customHandler) {
        if (customHandler) return customHandler(url, options);
        return response(url, options);
      }
      return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => [] };
    },
  });
  let customHandler = null;
  let response = () => ({
    status: 201, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ ...booking }),
  });
  element('#book-form').quantity = element('#quantity');
  element('#login-form').email = element('#login-email');
  element('#verify-form').email = element('#verify-email');
  vm.runInContext(source, context);
  await new Promise(setImmediate); // Let the application's boot requests finish.
  vm.runInContext("bookingTrip = { origin: 'Hà Nội', destination: 'Hải Phòng', departureTime: '2026-12-02T10:00:00' }", context);
  element('#book-form').values = { tripId: '1', passengerName: 'Test User', passengerPhone: '0900000000', quantity: '2' };
  return {
    element, demoNotes, navButtons, storage, intervals, requests,
    respond(fn) { response = fn; },
    handleFetch(fn) { customHandler = fn; },
    run(code) { return vm.runInContext(code, context); },
    advance(ms) { elapsed += ms; for (const fn of [...intervals.values()]) fn(); },
    changeClock(ms) { wallTime += ms; },
    async submit() {
      await element('#book-form').listeners.get('submit')({
        submitter: { value: 'ok', disabled: false }, target: element('#book-form'), preventDefault() {},
      });
    },
    async confirm() {
      const event = { currentTarget: element('#hold-confirm') };
      const result = event.currentTarget.listeners.get('click')(event);
      event.currentTarget = null; // Browsers clear currentTarget when event dispatch returns.
      await result;
    },
    hold(value = booking) { context.bookingFixture = value; vm.runInContext('startHold(bookingFixture)', context); },
  };
}

function busyHold() {
  return { status: 503, ok: false, headers: new Headers({ 'Retry-After': '1' }),
    json: async () => ({ error: 'SERVICE_UNAVAILABLE', message: 'Busy' }) };
}

test('a busy booking waits for Retry-After plus jitter and retries once with its original key', async () => {
  const p = await page();
  p.element('#book-dialog').open = true;
  p.run('setTimeout = (fn, ms) => { globalThis.delay = ms; fn(); }');
  p.respond(busyHold);
  await p.submit();
  const attempts = p.requests.filter(r => r.url === '/api/bookings');
  assert.equal(attempts.length, 2);
  assert.ok(p.run('delay >= 1000 && delay < 1500'));
  assert.ok(attempts[0].headers['Idempotency-Key']);
  assert.equal(attempts[0].headers['Idempotency-Key'], attempts[1].headers['Idempotency-Key']);
  assert.equal(attempts[0].body, attempts[1].body);
});

test('a delayed booking retry stops on close, logout or a passenger edit', async () => {
  for (const change of [p => p.element('#book-dialog').close(),
    p => { p.element('#book-dialog').close(); p.element('#book-dialog').open = true; },
    p => p.run('clearSession()'),
    p => { p.element('#book-form').values.quantity = '3'; }]) {
    const p = await page();
    p.element('#book-dialog').open = true;
    p.run('setTimeout = fn => { globalThis.resume = fn; }');
    p.respond(busyHold);
    const pending = p.submit();
    await new Promise(setImmediate);
    change(p);
    p.run('resume()');
    await pending;
    assert.equal(p.requests.filter(r => r.url === '/api/bookings').length, 1);
  }
});

test('a lost booking response is retried with the same key and only the remaining hold time', async () => {
  const p = await page();
  p.respond(() => { throw new TypeError('Network error'); });
  await p.submit();
  p.respond(() => ({ status: 201, ok: true, headers: new Headers({ Date: serverDate }), json: async () => booking }));
  await p.submit();
  const requests = p.requests.filter((r) => r.url === '/api/bookings');
  assert.equal(requests.length, 2);
  assert.equal(requests[0].headers['Idempotency-Key'], requests[1].headers['Idempotency-Key']);
  assert.equal(p.element('#hold-countdown').textContent, '05:00');
  assert.equal(p.element('#hold-confirm').disabled, false);
  assert.equal(p.element('#book-hold').hidden, false);
  p.changeClock(86400000);
  p.advance(1000);
  assert.equal(p.element('#hold-countdown').textContent, '04:59');
});

test('time spent reading the response is deducted from the hold', async () => {
  const p = await page();
  p.respond(() => ({
    status: 201, ok: true, headers: new Headers({ Date: serverDate }),
    json: async () => { p.advance(2000); return booking; },
  }));
  await p.submit();
  assert.equal(p.element('#hold-countdown').textContent, '04:58');
});

test('the configured backend origin is preserved and its Date anchors the countdown', async () => {
  const p = await page('https://api.example');
  await p.submit();
  assert.ok(p.requests.every((r) => r.url.startsWith('https://api.example/api/')));
  assert.equal(p.element('#hold-countdown').textContent, '05:00');
});

test('without HTTP Date a correctly set client clock still respects the Vietnam expiry', async () => {
  const p = await page();
  p.run('serverTime = null');
  p.changeClock(Date.parse(serverDate) - Date.parse('2030-01-01T00:00:00Z'));
  p.hold();
  assert.equal(p.element('#hold-countdown').textContent, '05:00');
});

test('a hold expires at its deadline, disables both actions and stops its timer', async () => {
  const p = await page();
  await p.submit();
  p.advance(300000);
  assert.equal(p.element('#hold-countdown').textContent, '00:00');
  assert.equal(p.element('#hold-confirm').disabled, true);
  assert.equal(p.element('#hold-release').disabled, true);
  assert.equal(p.intervals.size, 0);
});

test('a new hold re-enables actions after the previous hold expired', async () => {
  const p = await page();
  await p.submit();
  p.advance(300000);
  p.hold({ ...booking, holdExpiresAt: '2026-12-01T10:15:00' });
  assert.equal(p.element('#hold-confirm').disabled, false);
  assert.equal(p.element('#hold-release').disabled, false);
  assert.equal(p.element('#hold-countdown').textContent, '05:00');
});

for (const holdExpiresAt of ['2026-12-01T10:05:00', 'invalid', null]) {
  test(`an already lapsed or invalid hold cannot start a countdown (${holdExpiresAt})`, async () => {
    const p = await page();
    p.hold({ ...booking, holdExpiresAt });
    assert.equal(p.element('#hold-countdown').textContent, '00:00');
    assert.equal(p.element('#hold-confirm').disabled, true);
    assert.equal(p.intervals.size, 0);
  });
}

test('replaying a confirmed booking shows success and clears any previous hold timer', async () => {
  const p = await page();
  await p.submit();
  p.hold({ ...booking, status: 'CONFIRMED', holdExpiresAt: null });
  assert.equal(p.element('#book-done').hidden, false);
  assert.equal(p.element('#book-hold').hidden, true);
  assert.equal(p.element('#done-code').textContent, 'BK-7');
  assert.equal(p.intervals.size, 0);
});

for (const status of ['EXPIRED', 'CANCELLED', 'REFUND_PENDING', 'REFUNDED']) {
  test(`replaying a ${status} booking opens history instead of offering confirmation`, async () => {
    const p = await page();
    await p.submit();
    p.hold({ ...booking, status, holdExpiresAt: null });
    assert.equal(p.element('#book-dialog').open, false);
    assert.equal(p.element('#view-bookings').hidden, false);
    assert.match(p.element('#toast').textContent, /BK-7/);
    assert.equal(p.intervals.size, 0);
  });
}

test('a transient confirmation failure allows retry after event dispatch has ended', async () => {
  const p = await page();
  await p.submit();
  p.respond(() => ({ status: 503, ok: false, headers: new Headers({ Date: serverDate }), json: async () => ({ message: 'Please retry' }) }));
  await p.confirm();
  assert.equal(p.element('#hold-confirm').disabled, false);
  assert.equal(p.element('#toast').textContent, 'Please retry');
});

test('a failed confirmation cannot re-enable a hold that expired while awaiting the response', async () => {
  const p = await page();
  await p.submit();
  p.respond(() => {
    p.advance(300000);
    return { status: 503, ok: false, headers: new Headers({ Date: serverDate }), json: async () => ({ message: 'Please retry' }) };
  });
  await p.confirm();
  assert.equal(p.element('#hold-confirm').disabled, true);
  assert.equal(p.intervals.size, 0);
});

test('the server rejecting an expired hold stops the countdown immediately', async () => {
  const p = await page();
  await p.submit();
  p.respond(() => ({ status: 409, ok: false, headers: new Headers({ Date: serverDate }), json: async () => ({ code: 'HOLD_EXPIRED' }) }));
  await p.confirm();
  assert.equal(p.element('#hold-confirm').disabled, true);
  assert.equal(p.element('#hold-countdown').textContent, '00:00');
  assert.equal(p.intervals.size, 0);
});

test('a successful confirmation shows the booking code and stops the countdown', async () => {
  const p = await page();
  await p.submit();
  p.respond(() => ({ status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ ...booking, status: 'CONFIRMED', holdExpiresAt: null }) }));
  await p.confirm();
  assert.equal(p.element('#book-done').hidden, false);
  assert.equal(p.element('#done-code').textContent, 'BK-7');
  assert.equal(p.intervals.size, 0);
});

test('Mailpit demo notes are hidden by default in HTML and shown only on local loopback without remote API', async () => {
  const html = readFileSync(`${__dirname}/index.html`, 'utf8');
  const noteTags = html.match(/<[^>]*demo-note[^>]*>/g) ?? [];
  assert.equal(noteTags.length, 2);
  assert.ok(noteTags.every((tag) => /\bhidden\b/.test(tag)));

  const local = await page('', 'localhost');
  assert.ok(local.demoNotes.every((el) => el.hidden === false));

  const cloud = await page('', 'busbooking.example');
  assert.ok(cloud.demoNotes.every((el) => el.hidden === true));

  const remoteApiOnLocalhost = await page('https://api.example', 'localhost');
  assert.ok(remoteApiOnLocalhost.demoNotes.every((el) => el.hidden === true));
});

test('HTML and CSS include WCAG landmarks, skip-link, dialog labels, password toggle aria-pressed, and reduced-motion', () => {
  const html = readFileSync(`${__dirname}/index.html`, 'utf8');
  const css = readFileSync(`${__dirname}/style.css`, 'utf8');
  assert.match(html, /<link rel="icon" type="image\/svg\+xml" href="favicon\.svg">/);
  assert.match(readFileSync(`${__dirname}/favicon.svg`, 'utf8'), /<svg\b/);
  assert.match(html, /<a class="skip-link" href="#main">/);
  assert.match(html, /<main id="main" tabindex="-1">/);
  assert.match(html, /<nav aria-label="[^"]+">/);
  assert.match(html, /<dialog id="book-dialog" aria-labelledby="book-route" aria-describedby="book-when">/);
  const toggles = html.match(/<button[^>]*data-toggle-pw[^>]*>/g) ?? [];
  assert.equal(toggles.length, 5);
  assert.ok(toggles.every((t) => /aria-pressed="false"/.test(t)));
  assert.match(css, /prefers-reduced-motion:\s*reduce/);
});

test('show updates aria-current on nav buttons and toast switches ARIA alert semantics on errors', async () => {
  const p = await page();
  p.run("show('bookings')");
  assert.equal(p.navButtons.find((b) => b.dataset.view === 'bookings').getAttribute('aria-current'), 'page');
  assert.equal(p.navButtons.find((b) => b.dataset.view === 'search').getAttribute('aria-current'), undefined);

  p.run("toast('Đã lưu', false)");
  assert.equal(p.element('#toast').getAttribute('role'), 'status');
  assert.equal(p.element('#toast').getAttribute('aria-live'), 'polite');

  p.run("toast('Lỗi mạng', true)");
  assert.equal(p.element('#toast').getAttribute('role'), 'alert');
  assert.equal(p.element('#toast').getAttribute('aria-live'), 'assertive');
});

test('updatePage hides pager for single-page results and updates prev/next state across pages', async () => {
  const p = await page();
  p.run("updatePage('trip', 0, 5)");
  assert.equal(p.element('#trip-pager').hidden, true);

  p.run("updatePage('trip', 0, 20)");
  assert.equal(p.element('#trip-pager').hidden, false);
  assert.equal(p.element('#trip-prev').disabled, true);
  assert.equal(p.element('#trip-next').disabled, false);
  assert.equal(p.element('#trip-page').textContent, 'Trang 1');

  p.run("updatePage('trip', 6, 8)");
  assert.equal(p.element('#trip-pager').hidden, false);
  assert.equal(p.element('#trip-prev').disabled, false);
  assert.equal(p.element('#trip-next').disabled, true);
  assert.equal(p.element('#trip-page').textContent, 'Trang 7');
});

test('tripCard displays full dd/mm/yyyy dates for departure and arrival', async () => {
  const p = await page();
  const html = p.run(`tripCard({
    id: 9, operatorName: 'Phương Trang', vehicleType: 'Giường nằm', status: 'SCHEDULED',
    origin: 'TP. Hồ Chí Minh', destination: 'Đà Nẵng',
    departureTime: '2026-12-08T10:00:00', arrivalTime: '2026-12-09T04:30:00',
    price: 450000, availableSeats: 12
  })`);
  assert.match(html, /<time class="stop-time">10:00<\/time>\s*<span class="stop-place">TP\. Hồ Chí Minh<\/span>\s*<span class="stop-date">08\/12\/2026<\/span>/);
  assert.match(html, /<time class="stop-time">04:30<\/time>\s*<span class="stop-place">Đà Nẵng<\/span>\s*<span class="stop-date">09\/12\/2026<\/span>/);
  assert.doesNotMatch(html, /day-plus|\+1 ngày/);
});

test('loadTrips sets aria-busy while fetching and clears it afterward', async () => {
  const p = await page();
  let busyDuringFetch = null;
  p.handleFetch(async () => {
    busyDuringFetch = p.element('#trips').getAttribute('aria-busy');
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => [] };
  });
  await p.run('loadTrips(0)');
  assert.equal(busyDuringFetch, 'true');
  assert.equal(p.element('#trips').getAttribute('aria-busy'), 'false');
});

test('login omits 2FA field on step 1 and completes 2-step flow on 403 TOTP_REQUIRED', async () => {
  const html = readFileSync(`${__dirname}/index.html`, 'utf8');
  assert.doesNotMatch(html, /id="login-totp"/);
  assert.match(html, /<form id="totp-form" class="auth-form" hidden>/);

  const p = await page();
  const bodies = [];
  p.handleFetch(async (url, opts) => {
    if (url.endsWith('/auth/login')) {
      const parsed = JSON.parse(opts.body);
      bodies.push(parsed);
      if (!parsed.totpCode) {
        return {
          status: 403, ok: false, headers: new Headers({ Date: serverDate }),
          json: async () => ({ error: 'TOTP_REQUIRED', message: 'Two-factor authentication code is required' }),
        };
      }
      if (parsed.totpCode !== '123456') {
        return {
          status: 401, ok: false, headers: new Headers({ Date: serverDate }),
          json: async () => ({ error: 'UNAUTHORIZED', message: 'Authentication is required' }),
        };
      }
      return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ token: 'jwt-2fa' }) };
    }
    if (url.endsWith('/auth/me')) {
      return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ fullName: 'Admin', email: 'admin@example.com' }) };
    }
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => [] };
  });

  const loginForm = p.element('#login-form');
  let loginReset = false;
  loginForm.reset = () => { loginReset = true; };
  loginForm.values = { email: 'admin@example.com', password: 'secret-password' };
  await loginForm.listeners.get('submit')({ preventDefault() {} });

  assert.equal(loginReset, true);
  assert.deepEqual(bodies[0], { email: 'admin@example.com', password: 'secret-password' });
  assert.equal(p.element('#totp-form').hidden, false);
  assert.equal(p.element('#login-form').hidden, true);
  assert.match(p.element('#totp-form .form-notice').textContent, /admin@example\.com/);

  const totpForm = p.element('#totp-form');
  totpForm.values = { totpCode: '000000' };
  await totpForm.listeners.get('submit')({ preventDefault() {} });
  assert.equal(p.element('#totp-form').hidden, false);
  assert.equal(p.element('#totp-form .form-error').hidden, false);
  assert.equal(p.element('#totp-form .form-error').textContent, 'Mã 2FA không đúng hoặc đã hết hạn.');

  totpForm.values = { totpCode: '123456' };
  await totpForm.listeners.get('submit')({ preventDefault() {} });
  assert.deepEqual(bodies[2], { email: 'admin@example.com', password: 'secret-password', totpCode: '123456' });
  assert.equal(p.storage.get('token'), 'jwt-2fa');
  assert.equal(p.element('#view-search').hidden, false);
  assert.equal(p.run('pendingTotpLogin'), null);
});

test('leaving 2FA step clears pending login credentials from memory', async () => {
  const p = await page();
  p.handleFetch(async (url) => {
    if (url.endsWith('/auth/login')) {
      return {
        status: 403, ok: false, headers: new Headers({ Date: serverDate }),
        json: async () => ({ error: 'TOTP_REQUIRED', message: 'Two-factor authentication code is required' }),
      };
    }
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => [] };
  });

  const loginForm = p.element('#login-form');
  loginForm.values = { email: 'admin@example.com', password: 'secret-password' };
  await loginForm.listeners.get('submit')({ preventDefault() {} });
  assert.notEqual(p.run('pendingTotpLogin'), null);

  p.run("showAuth('login')");
  assert.equal(p.run('pendingTotpLogin'), null);
});

test('profile update refreshes displayed name and password change revokes local session', async () => {
  const p = await page();
  p.run("token = 'jwt-1'; me = { email: 'u@example.com', fullName: 'Old Name', phone: '0901111111' }");
  p.storage.set('token', 'jwt-1');
  p.handleFetch(async (url, opts) => {
    if (url.endsWith('/users/me') && opts.method === 'PUT') {
      return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ email: 'u@example.com', fullName: 'New Name', phone: '0902222222' }) };
    }
    if (url.endsWith('/users/me/password') && opts.method === 'PUT') {
      return { status: 204, ok: true, headers: new Headers({ Date: serverDate }) };
    }
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => [] };
  });

  const profileForm = p.element('#profile-form');
  profileForm.values = { fullName: 'New Name', phone: '0902222222' };
  await profileForm.listeners.get('submit')({ preventDefault() {} });
  assert.equal(p.element('#who').textContent, 'New Name');
  assert.equal(p.element('#toast').textContent, 'Đã cập nhật thông tin cá nhân');

  const pwForm = p.element('#password-form');
  pwForm.values = { currentPassword: 'old-password', newPassword: 'new-password-123' };
  await pwForm.listeners.get('submit')({ preventDefault() {} });
  assert.equal(p.storage.get('token'), undefined);
  assert.equal(p.element('#view-auth').hidden, false);
  assert.equal(p.element('#login-form').hidden, false);
});

const accessFixture = (subject, signature) => `e30.${Buffer.from(JSON.stringify({ sub: subject })).toString('base64url')}.${signature}`;
const sessionResponse = (status, data) => ({
  status, ok: status < 400, headers: new Headers({ Date: serverDate }), json: async () => data,
});

test('clears credentials stored by the old browser implementation', async () => {
  const p = await page('', 'localhost', [['token', 'old-access'], ['refreshToken', 'old-refresh']]);
  assert.equal(p.storage.has('refreshToken'), false);
  assert.equal(p.storage.has('token'), false);
  assert.equal(p.requests.some(({ url }) => url.endsWith('/auth/refresh')), false);
});

test('concurrent 401s share one cookie and CSRF refresh before retrying', async () => {
  const expired = accessFixture('42', 'expired');
  const next = accessFixture('42', 'new');
  const p = await page();
  p.run(`token = ${JSON.stringify(expired)}`);
  p.handleFetch(async (url, options) => {
    if (url.endsWith('/auth/csrf')) return sessionResponse(200, { token: 'csrf-proof' });
    if (url.endsWith('/auth/refresh')) return sessionResponse(200, { token: next });
    return options.headers.Authorization === 'Bearer ' + next ? sessionResponse(200, { id: 42 }) : sessionResponse(401);
  });

  const replies = await p.run("Promise.all([api('/auth/me'), api('/users/me')])");
  assert.deepEqual([...replies].map((reply) => reply.id), [42, 42]);
  const refreshes = p.requests.filter(({ url }) => url.endsWith('/auth/refresh'));
  assert.equal(refreshes.length, 1);
  assert.equal(refreshes[0].credentials, 'same-origin');
  assert.deepEqual({ ...refreshes[0].headers }, { 'X-XSRF-TOKEN': 'csrf-proof' });
  assert.equal(refreshes[0].body, undefined);
  assert.equal(p.storage.get('token'), next);
});

test('never retries an action with access credentials from another account', async () => {
  const p = await page();
  p.run(`token = ${JSON.stringify(accessFixture('42', 'expired'))}`);
  p.handleFetch(async (url) => {
    if (url.endsWith('/auth/csrf')) return sessionResponse(200, { token: 'csrf-proof' });
    if (url.endsWith('/auth/refresh')) return sessionResponse(200, { token: accessFixture('31', 'new') });
    return sessionResponse(401, { message: 'Expired' });
  });
  await assert.rejects(p.run("api('/users/me')"), { status: 401 });
  assert.equal(p.requests.filter(({ url }) => url.endsWith('/users/me')).length, 1);
  assert.equal(p.run('token'), null);
});

test('logout retains local login on failure and clears it after cookie logout succeeds', async () => {
  const p = await page();
  p.run("token = 'expired-access'; sessionStorage.setItem('token', token)");
  let logoutStatus = 403;
  p.handleFetch(async (url) => {
    if (url.endsWith('/auth/csrf')) return sessionResponse(200, { token: 'csrf-proof' });
    if (url.endsWith('/auth/logout')) return sessionResponse(logoutStatus);
    return sessionResponse(200, []);
  });

  await p.run('logout()');
  assert.equal(p.storage.get('token'), 'expired-access');
  assert.match(p.element('#toast').textContent, /thử lại/);
  logoutStatus = 204;
  await p.run('logout()');
  assert.equal(p.storage.has('token'), false);
  const request = p.requests.filter(({ url }) => url.endsWith('/auth/logout')).at(-1);
  assert.equal(request.credentials, 'same-origin');
  assert.deepEqual({ ...request.headers }, { 'X-XSRF-TOKEN': 'csrf-proof' });
});

test('login screen hides static verify link and redirects to verify form on 403 EMAIL_NOT_VERIFIED', async () => {
  const html = readFileSync(`${__dirname}/index.html`, 'utf8');
  assert.doesNotMatch(html, /data-auth="verify"/);

  const p = await page();
  p.handleFetch(async (url) => {
    if (url.endsWith('/auth/login')) {
      return {
        status: 403, ok: false, headers: new Headers({ Date: serverDate }),
        json: async () => ({ error: 'EMAIL_NOT_VERIFIED', message: 'Email address is not verified' }),
      };
    }
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => [] };
  });

  const form = p.element('#login-form');
  let resetCalled = false;
  form.reset = () => { resetCalled = true; };
  form.values = { email: 'pending@example.com', password: 'secret-password', totpCode: '' };
  await form.listeners.get('submit')({ preventDefault() {} });

  assert.equal(resetCalled, true);
  assert.equal(p.element('#view-auth').hidden, false);
  assert.equal(p.element('#verify-form').hidden, false);
  assert.equal(p.element('#login-form').hidden, true);
  assert.equal(p.element('#verify-email').value, 'pending@example.com');
  assert.equal(p.element('#verify-form .form-notice').hidden, false);
  assert.equal(p.element('#login-form .form-error').hidden, true);
});

test('login with wrong credentials stays on login form with generic error', async () => {
  const p = await page();
  p.run("showAuth('login')");
  p.handleFetch(async (url) => {
    if (url.endsWith('/auth/login')) {
      return {
        status: 401, ok: false, headers: new Headers({ Date: serverDate }),
        json: async () => ({ error: 'UNAUTHORIZED', message: 'Authentication is required' }),
      };
    }
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => [] };
  });

  const form = p.element('#login-form');
  form.values = { email: 'user@example.com', password: 'wrong-password', totpCode: '' };
  await form.listeners.get('submit')({ preventDefault() {} });

  assert.equal(p.element('#login-form').hidden, false);
  assert.equal(p.element('#verify-form').hidden, true);
  assert.equal(p.element('#login-form .form-error').hidden, false);
  assert.equal(p.element('#login-form .form-error').textContent, 'Email hoặc mật khẩu không đúng.');
});
