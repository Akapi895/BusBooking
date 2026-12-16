const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { test } = require('node:test');
const vm = require('node:vm');

const source = ['shared/ui.js', 'shared/api.js', 'app.js'].map((file) => readFileSync(`${__dirname}/${file}`, 'utf8')).join('\n');
const serverDate = 'Tue, 01 Dec 2026 03:05:00 GMT';
const booking = {
  id: 7, bookingCode: 'BK-7', tripId: 1, quantity: 2, totalAmount: 200000,
  status: 'HELD', bookedAt: '2026-12-01T10:00:00', holdExpiresAt: '2026-12-01T10:10:00',
};

async function page(apiOrigin = '', hostname = 'localhost', initialStorage = {}, initialHandler = null) {
  const elements = new Map();
  const demoNotes = [{ hidden: true }, { hidden: true }];
  const navButtons = ['search', 'bookings', 'account'].map((view) => {
    const attrs = new Map();
    return {
      dataset: { view },
      classList: { toggle() {} },
      setAttribute(k, v) { attrs.set(k, v); },
      removeAttribute(k) { attrs.delete(k); },
      getAttribute(k) { return attrs.get(k); },
    };
  });
  const storage = new Map(Object.entries(initialStorage));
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
        showModal() { this.open = true; },
        setCustomValidity(message) { this.validationMessage = message; },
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
    window: { BUSBOOKING_API: apiOrigin, location: { hostname, replace(url) { this.href = url; } }, scrollTo() {} },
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
      return { status: 200, ok: true, headers: new Headers({ Date: serverDate, 'X-Page': '0', 'X-Page-Size': '20', 'X-Total-Count': '0', 'X-Total-Pages': '0' }), json: async () => [] };
    },
  });
  let customHandler = initialHandler;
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
  assert.equal(toggles.length, 6);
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

  p.run("updatePage('trip', { page: 0, size: 20, total: 5, totalPages: 1 })");
  assert.equal(p.element('#trip-pager').hidden, true);

  p.run("updatePage('trip', { page: 0, size: 20, total: 40, totalPages: 2 })");
  assert.equal(p.element('#trip-pager').hidden, false);
  assert.equal(p.element('#trip-prev').disabled, true);
  assert.equal(p.element('#trip-next').disabled, false);
  assert.match(p.element('#trip-page').textContent, /^Trang 1/);

  p.run("updatePage('trip', { page: 6, size: 20, total: 140, totalPages: 7 })");
  assert.equal(p.element('#trip-pager').hidden, false);
  assert.equal(p.element('#trip-prev').disabled, false);
  assert.equal(p.element('#trip-next').disabled, true);
  assert.match(p.element('#trip-page').textContent, /^Trang 7/);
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
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate, 'X-Page': '0', 'X-Page-Size': '20', 'X-Total-Count': '0', 'X-Total-Pages': '0' }), json: async () => [] };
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
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate, 'X-Page': '0', 'X-Page-Size': '20', 'X-Total-Count': '0', 'X-Total-Pages': '0' }), json: async () => [] };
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
  p.run("session.token = 'jwt-1'; me = { email: 'u@example.com', fullName: 'Old Name', phone: '0901111111' }");
  p.storage.set('token', 'jwt-1');
  p.handleFetch(async (url, opts) => {
    if (url.endsWith('/users/me') && opts.method === 'PUT') {
      return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ email: 'u@example.com', fullName: 'New Name', phone: '0902222222' }) };
    }
    if (url.endsWith('/users/me/password') && opts.method === 'PUT') {
      return { status: 204, ok: true, headers: new Headers({ Date: serverDate }) };
    }
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate, 'X-Page': '0', 'X-Page-Size': '20', 'X-Total-Count': '0', 'X-Total-Pages': '0' }), json: async () => [] };
  });

  const profileForm = p.element('#profile-form');
  profileForm.values = { fullName: 'New Name', phone: '0902222222' };
  await profileForm.listeners.get('submit')({ preventDefault() {} });
  assert.equal(p.element('#who').textContent, 'New Name');
  assert.equal(p.element('#toast').textContent, 'Đã cập nhật thông tin cá nhân');

  const pwForm = p.element('#password-form');
  pwForm.values = { currentPassword: 'old-password', newPassword: 'New-password-123!' };
  p.element('#new-password').value = pwForm.values.newPassword;
  p.element('#new-password').listeners.get('input')();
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
  const p = await page('', 'localhost', { token: 'old-access', refreshToken: 'old-refresh' });
  assert.equal(p.storage.has('refreshToken'), false);
  assert.equal(p.storage.has('token'), false);
  assert.equal(p.requests.some(({ url }) => url.endsWith('/auth/refresh')), false);
});

test('only the access token is written to session storage', async () => {
  const p = await page();
  p.run(`window.BusBooking.setSession({ token: 'access', refreshToken: 'unused' })`);
  assert.equal(p.storage.get('token'), 'access');
  assert.equal(p.storage.has('refreshToken'), false);
});

test('concurrent 401s share one cookie and CSRF refresh before retrying', async () => {
  const expired = accessFixture('42', 'expired');
  const next = accessFixture('42', 'new');
  const p = await page();
  p.run(`session.token = ${JSON.stringify(expired)}`);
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
  p.run(`session.token = ${JSON.stringify(accessFixture('42', 'expired'))}`);
  p.handleFetch(async (url) => {
    if (url.endsWith('/auth/csrf')) return sessionResponse(200, { token: 'csrf-proof' });
    if (url.endsWith('/auth/refresh')) return sessionResponse(200, { token: accessFixture('31', 'new') });
    return sessionResponse(401, { message: 'Expired' });
  });
  await assert.rejects(p.run("api('/users/me')"), { status: 401 });
  assert.equal(p.requests.filter(({ url }) => url.endsWith('/users/me')).length, 1);
  assert.equal(p.run('session.token'), null);
});

test('logout retains local login on failure and clears it after cookie logout succeeds', async () => {
  const p = await page();
  p.run("session.token = 'expired-access'; sessionStorage.setItem('token', session.token)");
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

test('X only closes the dialog; the hold and timer survive dismissal', async () => {
  const p = await page();
  p.hold();
  p.element('#book-dialog').open = true;
  const before = p.requests.length;
  p.element('#book-close').listeners.get('click')();
  assert.equal(p.element('#book-dialog').open, false);
  assert.equal(p.run('activeHolds.size'), 1);
  assert.equal(p.intervals.size, 1);
  p.advance(60000);
  assert.equal(p.element('#hold-countdown').textContent, '04:00');
  assert.match(p.element('#hold-list').innerHTML, /04:00/);
  assert.equal(p.requests.length, before);
});

test('reopening reads the existing booking and absolute deadline without posting a hold', async () => {
  const p = await page();
  p.run("session.token = 'jwt-1'");
  p.hold();
  p.element('#book-close').listeners.get('click')();
  p.advance(60000);
  p.handleFetch(async (url) => ({
    status: 200, ok: true,
    headers: new Headers({ Date: 'Tue, 01 Dec 2026 03:06:00 GMT' }),
    json: async () => url.includes('/bookings/') ? booking : { id: 1, origin: 'Hà Nội', destination: 'Hải Phòng', departureTime: '2026-12-02T10:00:00' },
  }));
  await p.run('openHold(7)');
  assert.equal(p.element('#book-dialog').open, true);
  assert.equal(p.element('#hold-countdown').textContent, '04:00');
  assert.equal(p.run('activeHolds.size'), 1);
  assert.equal(p.requests.filter((r) => r.method === 'POST').length, 0);
});

const pagedResponse = (items, page = 0, total = items.length, size = 20, date = serverDate) => ({
  status: 200, ok: true,
  headers: new Headers({ Date: date, 'X-Page': String(page), 'X-Page-Size': String(size), 'X-Total-Count': String(total), 'X-Total-Pages': String(Math.ceil(total / size)) }),
  json: async () => items,
});

test('a full booking history page renders 20 different trips in one request', async () => {
  const rows = Array.from({ length: 20 }, (_, id) => ({ ...booking, id, tripId: id + 100, status: 'CONFIRMED',
    trip: { origin: 'From ' + id, destination: 'To ' + id, departureTime: '2026-12-02T10:00:00', operatorName: 'Bus ' + id }
  }));
  const p = await page('', 'localhost', { token: 'jwt' }, async (url) => {
    if (url.endsWith('/auth/me')) return { status: 200, ok: true, headers: new Headers(), json: async () => ({ id: 2 }) };
    if (url.includes('/users/me/bookings?page=')) return pagedResponse(rows, 0, 20, 20);
    return pagedResponse([]);
  });
  const start = p.requests.length;
  await p.run('loadBookings()');
  assert.equal(p.requests.length - start, 1);
  assert.match(p.element('#bookings').innerHTML, /From 0 → To 0/);
  assert.match(p.element('#bookings').innerHTML, /Bus 19/);
});

test('F5 restores active holds from backend, keeps history consistent and never posts', async () => {
  const handler = async (url) => {
    if (url.endsWith('/auth/me')) return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ id: 2, fullName: 'User' }) };
    if (url.includes('/users/me/bookings')) return pagedResponse([booking], 0, 1, 20, 'Tue, 01 Dec 2026 03:07:00 GMT');
    if (url.includes('/trips/')) return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ id: 1, origin: 'A', destination: 'B', departureTime: '2026-12-02T10:00:00' }) };
    return pagedResponse([]);
  };
  const p = await page('', 'localhost', { token: 'jwt' }, handler);
  assert.equal(p.run('activeHolds.size'), 1);
  assert.match(p.element('#hold-list').innerHTML, /03:00/);
  assert.equal(p.element('#book-dialog').open, undefined);
  await p.run('loadBookings()');
  assert.match(p.element('#bookings').innerHTML, /BK-7/);
  assert.match(p.element('#bookings').innerHTML, /data-hold="7"/);
  assert.equal(p.requests.filter((r) => r.method === 'POST' || r.method === 'DELETE').length, 0);
});

test('backend expiry removes the active hold and refreshes trip and booking views', async () => {
  const p = await page();
  p.run("session.token = 'jwt';");
  p.hold();
  p.advance(300000);
  assert.equal(p.element('#hold-confirm').disabled, true);
  p.handleFetch(async (url) => {
    if (url.endsWith('/bookings/7')) return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ ...booking, status: 'EXPIRED', holdExpiresAt: null }) };
    return pagedResponse([]);
  });
  await p.run('refreshHolds()');
  assert.equal(p.element('#active-holds').hidden, true);
  assert.equal(p.run('activeHolds.size'), 0);
  assert.equal(p.intervals.size, 0);
  assert.ok(p.requests.some((r) => r.url.startsWith('/api/trips?')));
  assert.equal(p.requests.filter((r) => r.method === 'DELETE').length, 0);
});

test('holding another trip does not lose the first hold', async () => {
  const p = await page();
  p.hold();
  p.advance(60000);
  p.hold({ ...booking, id: 8, bookingCode: 'BK-8', tripId: 2, holdExpiresAt: '2026-12-01T10:12:00' });
  assert.equal(p.run('activeHolds.size'), 2);
  assert.match(p.element('#hold-list').innerHTML, /BK-7/);
  assert.match(p.element('#hold-list').innerHTML, /04:00/);
  assert.match(p.element('#hold-list').innerHTML, /BK-8/);
});

test('numbered pagination uses totals, including an exactly full last page and a single page', async () => {
  const p = await page();
  p.run("updatePage('trip', { page: 0, size: 20, total: 40, totalPages: 2 })");
  assert.equal(p.element('#trip-prev').disabled, true);
  assert.equal(p.element('#trip-next').disabled, false);
  assert.match(p.element('#trip-pages').innerHTML, /data-page="0"[^>]*aria-current="page"/);
  p.run("updatePage('trip', { page: 1, size: 20, total: 40, totalPages: 2 })");
  assert.equal(p.element('#trip-next').disabled, true);
  assert.equal(p.element('#trip-prev').disabled, false);
  p.run("updatePage('booking', { page: 0, size: 20, total: 1, totalPages: 1 })");
  assert.equal(p.element('#booking-pager').hidden, true);
  assert.equal(p.element('#booking-prev').disabled, true);
  assert.equal(p.element('#booking-next').disabled, true);
});

test('large pagination stays bounded and offers first, current and last pages', async () => {
  const p = await page();
  const pages = JSON.parse(p.run('JSON.stringify(pageNumbers(49, 1000))'));
  assert.ok(pages.includes(1) && pages.includes(50) && pages.includes(1000) && pages.includes('…'));
  assert.ok(pages.length <= 9);
});

test('number, previous and next clicks request the correct zero-based API page', async () => {
  const p = await page();
  p.handleFetch(async (url) => pagedResponse([], Number(new URL(url, 'http://local').searchParams.get('page')), 200));
  await p.run('loadTrips(2)');
  const button = { dataset: { page: '6' } };
  await p.element('#trip-pages').listeners.get('click')({ target: { closest: () => button } });
  await new Promise(setImmediate);
  assert.equal(p.run('tripPage'), 6);
  await p.element('#trip-prev').listeners.get('click')();
  assert.equal(p.run('tripPage'), 5);
  await p.element('#trip-next').listeners.get('click')();
  assert.equal(p.run('tripPage'), 6);
  assert.ok(p.requests.some((r) => /page=6&size=20/.test(r.url)));
});

test('shrinking results clamp an invalid current page to the backend last page', async () => {
  const p = await page();
  p.handleFetch(async (url) => pagedResponse([], Number(new URL(url, 'http://local').searchParams.get('page')), 21));
  await p.run('loadTrips(9)');
  assert.equal(p.run('tripPage'), 1);
  assert.equal(p.element('#trip-next').disabled, true);
});

for (const [password, valid] of [['twelve chars', true], ['lowercaseonly', true], ['MậtKhẩuDàiHơn', true], ['abcdefghijk😀', true], ['elevenchars', false], ['Abcdefg!', false], ['x'.repeat(128), true], ['x'.repeat(129), false], ['', false]]) {
  test(`shared password policy: ${JSON.stringify(password)} -> ${valid}`, async () => {
    const p = await page();
    assert.equal(p.run(`passwordValid(${JSON.stringify(password)})`), valid);
  });
}

for (const [formId, inputId, field] of [['register', 'reg-password', 'password'], ['password', 'new-password', 'newPassword'], ['reset', 'reset-password', 'newPassword']]) {
  test(`${formId}: invalid passwords cannot submit; input edits update the button`, async () => {
    const p = await page();
    const form = p.element(`#${formId}-form`), input = p.element(`#${inputId}`);
    input.value = 'Short1!';
    input.listeners.get('input')();
    assert.equal(form.querySelector('button.primary').disabled, true);
    form.values = { [field]: input.value };
    const before = p.requests.length;
    await form.listeners.get('submit')({ preventDefault() {} });
    assert.equal(p.requests.length, before);
    assert.match(form.querySelector('.form-error').textContent, /12–128/);
    input.value = 'a long passphrase';
    input.listeners.get('input')();
    assert.equal(form.querySelector('button.primary').disabled, false);
    assert.equal(input.validationMessage, '');
    assert.equal(input.listeners.has('keydown'), false);
    assert.equal(input.listeners.has('keyup'), false);
  });
}

test('a stale restoration response cannot erase a newly created hold', async () => {
  const p = await page();
  p.run("session.token = 'jwt'");
  let release;
  p.handleFetch(async () => new Promise((resolve) => { release = () => resolve(pagedResponse([])); }));
  const restoring = p.run('refreshHolds()');
  await new Promise(setImmediate);
  p.hold();
  release();
  await restoring;
  assert.equal(p.run('activeHolds.size'), 1);
  assert.match(p.element('#hold-list').innerHTML, /BK-7/);
});

test('closing while a hold GET is pending does not reopen the modal', async () => {
  const p = await page();
  p.run("session.token = 'jwt'");
  p.hold();
  let release;
  p.handleFetch(async (url) => {
    if (url.endsWith('/bookings/7')) return new Promise((resolve) => { release = () => resolve({ status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => booking }); });
    return { status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ id: 1, origin: 'A', destination: 'B' }) };
  });
  const opening = p.run('openHold(7)');
  p.element('#book-close').listeners.get('click')();
  release();
  await opening;
  assert.equal(p.element('#book-dialog').open, false);
  assert.equal(p.run('activeHolds.size'), 1);
});

test('confirmation finishing after X never replaces another hold being viewed', async () => {
  const p = await page();
  p.hold();
  let release;
  p.respond(async () => new Promise((resolve) => {
    release = () => resolve({ status: 200, ok: true, headers: new Headers({ Date: serverDate }), json: async () => ({ ...booking, status: 'CONFIRMED', holdExpiresAt: null }) });
  }));
  const confirming = p.confirm();
  p.element('#book-close').listeners.get('click')();
  p.hold({ ...booking, id: 8, bookingCode: 'BK-8', tripId: 2 });
  release();
  await confirming;
  assert.equal(p.run('heldBooking.id'), 8);
  assert.equal(p.run('activeHolds.size'), 1);
  assert.equal(p.element('#book-hold').hidden, false);
});

test('admin login does not poll the USER-only hold history endpoint', async () => {
  const p = await page('', 'localhost', { token: 'admin-token' }, async (url) => url.endsWith('/auth/me') ? ({
    status: 200, ok: true, headers: new Headers({ Date: serverDate }),
    json: async () => ({ id: 3, fullName: 'Admin', role: 'ADMIN' }),
  }) : pagedResponse([]));
  assert.equal(p.requests.filter((r) => r.url.includes('/users/me/bookings')).length, 0);
  assert.equal(p.element('#active-holds').hidden, true);
});
