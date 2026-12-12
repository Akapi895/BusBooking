// One session and API client for both static entry points. JavaScript only holds the access token; the refresh
// token stays in an HttpOnly cookie that refresh and logout send together with a CSRF token.
(() => {
  'use strict';
  const base = (window.BUSBOOKING_API || '') + '/api';
  // Endpoints that must not carry the current access token.
  const guestPaths = ['/auth/login', '/auth/register', '/auth/verify-email', '/auth/resend-verification',
    '/auth/forgot-password', '/auth/reset-password'];
  // Earlier builds stored the refresh token here: drop it, and the access token that came with it.
  if (sessionStorage.getItem('refreshToken')) sessionStorage.removeItem('token');
  sessionStorage.removeItem('refreshToken');
  const session = { token: sessionStorage.getItem('token') };
  let refreshing = null;
  let loggingOut = null;
  const client = { session, onExpired: null, onServerTime: null, get loggingOut() { return loggingOut !== null; } };

  function setSession(value) {
    session.token = value?.token || null;
    if (session.token) sessionStorage.setItem('token', session.token);
    else sessionStorage.removeItem('token');
  }

  function expire() {
    setSession(null);
    client.onExpired?.();
  }

  // Tabs share the cookie: serialize everything that rotates or replaces it.
  function withSessionLock(action) {
    const locks = globalThis.navigator?.locks;
    return locks ? locks.request('busbooking-session', action) : Promise.resolve().then(action);
  }

  function requestError(response, data) {
    const details = data?.details ? ' (' + Object.values(data.details).join('; ') + ')' : '';
    const error = new Error((data?.message || response.statusText || 'Request failed') + details);
    return Object.assign(error, { status: response.status, code: data?.error ?? null, details: data?.details,
      retryAfter: response.headers?.get('Retry-After') });
  }

  async function sessionRequest(action) {
    const csrf = await fetch(base + '/auth/csrf', { credentials: 'same-origin', cache: 'no-store' });
    if (!csrf.ok) throw requestError(csrf, await csrf.json().catch(() => null));
    const { token } = await csrf.json();
    return fetch(base + '/auth/' + action, {
      method: 'POST', credentials: 'same-origin', headers: { 'X-XSRF-TOKEN': token },
    });
  }

  function accessSubject(jwt) {
    try {
      const payload = jwt.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
      return JSON.parse(atob(payload)).sub ?? null;
    } catch { return null; }
  }

  function refresh(previousToken) {
    if (!session.token || loggingOut) return false;
    const subject = accessSubject(previousToken);
    if (previousToken !== session.token) return subject !== null && subject === accessSubject(session.token);
    if (!refreshing) {
      refreshing = withSessionLock(async () => {
        if (session.token !== previousToken || loggingOut) return false;
        const response = await sessionRequest('refresh');
        const data = await response.json().catch(() => null);
        if (session.token !== previousToken || loggingOut) return false;
        // Another tab can log into a different account while this tab still holds its original access token.
        if (response.status === 401 || (response.ok && data?.token && subject !== accessSubject(data.token))) {
          expire();
          return false;
        }
        if (!response.ok || !data?.token) throw requestError(response, data);
        setSession(data);
        return true;
      }).finally(() => { refreshing = null; });
    }
    return refreshing;
  }

  async function api(path, { method = 'GET', body, idempotencyKey, pageInfo = false, _retried = false } = {}) {
    const changesCookie = path === '/auth/login' || path === '/auth/2fa/enable';
    const sentToken = guestPaths.includes(path) ? null : session.token;
    const headers = {};
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (sentToken) headers.Authorization = 'Bearer ' + sentToken;
    if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey;
    // Login sets the cookie and confirming 2FA clears it.
    const send = () => fetch(base + path, {
      method, headers, body: body === undefined ? undefined : JSON.stringify(body),
      credentials: changesCookie ? 'same-origin' : 'omit',
    });
    const response = await (changesCookie ? withSessionLock(send) : send());
    const date = Date.parse(response.headers.get('Date'));
    if (Number.isFinite(date)) client.onServerTime?.({ date, receivedAt: performance.now() });
    const value = response.status === 204 ? null : await response.json().catch(() => null);
    if (!response.ok) {
      // Setup may return 401 for a wrong password even when the current session is valid.
      if (response.status === 401 && path !== '/auth/2fa/setup' && sentToken && !_retried && await refresh(sentToken)) {
        return api(path, { method, body, idempotencyKey, pageInfo, _retried: true });
      }
      if (response.status === 401 && _retried && session.token === sentToken) expire();
      throw requestError(response, value);
    }
    if (!pageInfo) return value;
    const raw = ['X-Page', 'X-Page-Size', 'X-Total-Count', 'X-Total-Pages'].map((name) => response.headers.get(name));
    if (raw.some((v) => v === null || !/^\d+$/.test(v))) throw new Error('Không đọc được thông tin phân trang. Vui lòng tải lại sau khi máy chủ cập nhật.');
    const [page, size, total, totalPages] = raw.map(Number);
    if (![page, size, total, totalPages].every(Number.isSafeInteger) || size < 1 || size > 100 || Math.ceil(total / size) !== totalPages) {
      throw new Error('Thông tin phân trang từ máy chủ không hợp lệ.');
    }
    return { items: value, page, size, total, totalPages };
  }

  // Keeps the session when the server did not confirm the logout: the cookie is still valid there.
  function logout() {
    loggingOut ??= (async () => {
      await refreshing?.catch(() => {});
      await withSessionLock(async () => {
        const response = await sessionRequest('logout');
        if (!response.ok) throw requestError(response, await response.json().catch(() => null));
        setSession(null);
      });
    })().finally(() => { loggingOut = null; });
    return loggingOut;
  }

  Object.assign(client, { api, apiPage: (path) => api(path, { pageInfo: true }), setSession, logout });
  window.BusBooking = client;
})();
