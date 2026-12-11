// One session and API client for both static entry points. No credentials in localStorage.
(() => {
  'use strict';
  const base = (window.BUSBOOKING_API || '') + '/api';
  const session = { token: sessionStorage.getItem('token'), refreshToken: sessionStorage.getItem('refreshToken') };
  let refreshing = null;
  const client = { session, onExpired: null, onServerTime: null };
  function setSession(value) {
    session.token = value?.token || null;
    session.refreshToken = value?.refreshToken || null;
    for (const key of ['token', 'refreshToken']) {
      if (session[key]) sessionStorage.setItem(key, session[key]);
      else sessionStorage.removeItem(key);
    }
  }
  async function refresh() {
    if (!session.refreshToken) return false;
    if (!refreshing) {
      const previous = session.refreshToken;
      refreshing = fetch(base + '/auth/refresh', {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ refreshToken: previous }),
      }).then(async (response) => {
        const value = response.ok ? await response.json().catch(() => null) : null;
        // A logout or another login while refresh was in flight must not revive the old session.
        if (!value?.token || session.refreshToken !== previous) return false;
        setSession(value);
        return true;
      }).catch(() => false).finally(() => { refreshing = null; });
    }
    return refreshing;
  }
  async function api(path, { method = 'GET', body, idempotencyKey, pageInfo = false, _retried = false } = {}) {
    const headers = {};
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const sentToken = session.token;
    if (sentToken) headers.Authorization = 'Bearer ' + sentToken;
    if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey;
    const response = await fetch(base + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
    const date = Date.parse(response.headers.get('Date'));
    if (Number.isFinite(date)) client.onServerTime?.({ date, receivedAt: performance.now() });
    const value = response.status === 204 ? null : await response.json().catch(() => null);
    if (!response.ok) {
      if (response.status === 401 && sentToken && !_retried && !['/auth/login', '/auth/register', '/auth/refresh', '/auth/logout', '/auth/verify-email', '/auth/resend-verification', '/auth/forgot-password', '/auth/reset-password'].includes(path)) {
        if ((session.token !== sentToken && session.token) || await refresh()) {
          return api(path, { method, body, idempotencyKey, pageInfo, _retried: true });
        }
      }
      if (response.status === 401 && sentToken && session.token === sentToken) {
        setSession(null);
        client.onExpired?.();
      }
      const details = value?.details ? ' (' + Object.values(value.details).join('; ') + ')' : '';
      const error = new Error((value?.message || response.statusText || 'Request failed') + details);
      Object.assign(error, { status: response.status, code: value?.error ?? null, details: value?.details, retryAfter: response.headers.get('Retry-After') });
      throw error;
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
  async function logout() {
    const previous = session.token;
    setSession(null);
    if (previous) await fetch(base + '/auth/logout', { method: 'POST', headers: { Authorization: 'Bearer ' + previous } }).catch(() => {});
  }
  Object.assign(client, { api, apiPage: (path) => api(path, { pageInfo: true }), setSession, logout });
  window.BusBooking = client;
})();
