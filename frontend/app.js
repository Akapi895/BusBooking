// Demo UI for the BusBooking API. No build step: served as static files by Nginx.
const $ = (sel) => document.querySelector(sel);
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
const money = (v) => Number(v).toLocaleString('vi-VN') + ' ₫';
const clock = (v) => (v ? v.slice(11, 16) : '--:--');
const shortDate = (v) => (v && v.length >= 10 ? `${v.slice(8, 10)}/${v.slice(5, 7)}/${v.slice(0, 4)}` : '');
const day = (v) => (v ? new Date(v).toLocaleDateString('vi-VN', { weekday: 'short', day: '2-digit', month: '2-digit', year: 'numeric' }) : '');
function duration(t) {
  const mins = t.arrivalTime ? (new Date(t.arrivalTime) - new Date(t.departureTime)) / 6e4 : t.route?.estimatedDurationMinutes;
  return mins > 0 ? `${Math.floor(mins / 60)}h${String(mins % 60).padStart(2, '0')}` : '';
}

const STATUS = {
  HELD: ['Đang giữ chỗ', 'warn'], EXPIRED: ['Hết hạn giữ chỗ', ''],
  SCHEDULED: ['Sắp khởi hành', 'ok'], IN_PROGRESS: ['Đang chạy', 'info'], COMPLETED: ['Đã hoàn thành', ''],
  CANCELLED: ['Đã huỷ', 'err'], CONFIRMED: ['Đã xác nhận', 'ok'], REFUND_PENDING: ['Chờ hoàn tiền', 'warn'], REFUNDED: ['Đã hoàn tiền', ''],
};
const chip = (s) => `<span class="chip ${STATUS[s]?.[1] ?? ''}">${esc(STATUS[s]?.[0] ?? s)}</span>`;

// Only the access token is available to JavaScript.
if (sessionStorage.getItem('refreshToken')) sessionStorage.removeItem('token');
sessionStorage.removeItem('refreshToken');
let token = sessionStorage.getItem('token');
let refreshInFlight = null;
let logoutInFlight = null;
let me = null;
let serverTime = null;
const API = (window.BUSBOOKING_API || '') + '/api';

function withSessionLock(action) {
  const locks = globalThis.navigator?.locks;
  return locks ? locks.request('busbooking-session', action) : Promise.resolve().then(action);
}

async function sessionRequest(action) {
  const csrf = await fetch(API + '/auth/csrf', { credentials: 'same-origin', cache: 'no-store' });
  if (!csrf.ok) throw requestError(csrf, await csrf.json().catch(() => null));
  const { token: csrfToken } = await csrf.json();
  return fetch(API + '/auth/' + action, {
    method: 'POST', credentials: 'same-origin', headers: { 'X-XSRF-TOKEN': csrfToken },
  });
}

function accessSubject(jwt) {
  try {
    const payload = jwt.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(atob(payload)).sub ?? null;
  } catch { return null; }
}

function tryRefresh(previousToken) {
  if (!token || logoutInFlight) return false;
  const subject = accessSubject(previousToken);
  if (previousToken !== token) return subject !== null && subject === accessSubject(token);
  if (!refreshInFlight) {
    refreshInFlight = withSessionLock(async () => {
      if (token !== previousToken || logoutInFlight) return false;
      const response = await sessionRequest('refresh');
      const data = await response.json().catch(() => null);
      if (token !== previousToken || logoutInFlight) return false;
      // Another tab can log into a different account while this tab still holds its original access token.
      if (response.status === 401 || (response.ok && data?.token && subject !== accessSubject(data.token))) {
        clearSession();
        return false;
      }
      if (!response.ok || !data?.token) throw requestError(response, data);
      token = data.token;
      sessionStorage.setItem('token', token);
      return true;
    }).finally(() => { refreshInFlight = null; });
  }
  return refreshInFlight;
}

function requestError(response, data) {
  const details = data?.details ? ' (' + Object.values(data.details).join('; ') + ')' : '';
  const error = new Error((data?.message || response.statusText || 'Request failed') + details);
  error.status = response.status;
  error.code = data?.error ?? null;
  error.retryAfter = response.headers.get('Retry-After');
  return error;
}

async function api(path, { method = 'GET', body, idempotencyKey, _retried = false } = {}) {
  const login = path === '/auth/login';
  const guestAuth = login || ['/auth/register', '/auth/verify-email', '/auth/resend-verification',
    '/auth/forgot-password', '/auth/reset-password'].includes(path);
  const sentToken = guestAuth ? null : token;
  const headers = {};
  if (body) headers['Content-Type'] = 'application/json';
  if (sentToken) headers.Authorization = 'Bearer ' + sentToken;
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey;
  const send = () => fetch(API + path, {
    method, headers, body: body && JSON.stringify(body), credentials: login ? 'same-origin' : 'omit',
  });
  const res = await (login ? withSessionLock(send) : send());
  const date = Date.parse(res.headers.get('Date'));
  if (Number.isFinite(date)) serverTime = { date, receivedAt: performance.now() };
  const data = res.status === 204 ? null : await res.json().catch(() => null);
  if (!res.ok) {
    if (res.status === 401 && sentToken && !_retried && await tryRefresh(sentToken)) {
      return api(path, { method, body, idempotencyKey, _retried: true });
    }
    if (res.status === 401 && _retried && token === sentToken) clearSession();
    throw requestError(res, data);
  }
  return data;
}

function toast(msg, isErr = false) {
  const el = $('#toast');
  el.textContent = msg;
  el.className = isErr ? 'err' : '';
  el.setAttribute?.('role', isErr ? 'alert' : 'status');
  el.setAttribute?.('aria-live', isErr ? 'assertive' : 'polite');
  el.hidden = false;
  clearTimeout(toast.t);
  toast.t = setTimeout(() => (el.hidden = true), 4000);
}

const formData = (form) => Object.fromEntries(new FormData(form));

function formError(form, msg) {
  const el = form.querySelector('.form-error');
  if (!el) return toast(msg, true);
  el.textContent = msg;
  el.hidden = false;
}

function onSubmit(form, fn) {
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const btn = form.querySelector('button.primary, button.cta');
    const err = form.querySelector('.form-error');
    if (err) err.hidden = true;
    btn.disabled = true;
    try { await fn(formData(form), form); } catch (ex) { formError(form, ex.message); }
    finally { btn.disabled = false; }
  });
}

// ---------- Views ----------
const views = ['search', 'bookings', 'account', 'stress', 'auth'];
function show(view) {
  if (view !== 'auth') pendingTotpLogin = null;
  views.forEach((v) => ($('#view-' + v).hidden = v !== view));
  document.querySelectorAll('nav [data-view]').forEach((b) => {
    const active = b.dataset.view === view;
    b.classList.toggle('active', active);
    if (active) b.setAttribute?.('aria-current', 'page');
    else b.removeAttribute?.('aria-current');
  });
  if (view === 'search') loadTrips();
  if (view === 'bookings') loadBookings();
  if (view === 'account') loadProfile();
  window.scrollTo(0, 0);
}
document.querySelectorAll('[data-view]').forEach((b) => b.addEventListener('click', () => show(b.dataset.view)));

async function refreshUser() {
  me = token ? await api('/auth/me').catch(() => null) : null;
  renderSession();
  return me;
}

function renderSession() {
  document.querySelectorAll('.auth-only').forEach((el) => (el.hidden = !me));
  document.querySelectorAll('.guest-only').forEach((el) => (el.hidden = !!me));
  $('#who').textContent = me ? me.fullName : '';
}

function clearSession() {
  token = null;
  me = null;
  pendingBooking = null;
  resumeTrip = null;
  bookingPage = 0;
  sessionStorage.removeItem('token');
  renderSession();
}

function logout() {
  if (!logoutInFlight) {
    const button = $('#logout');
    button.disabled = true;
    logoutInFlight = (async () => {
      await refreshInFlight?.catch(() => {});
      await withSessionLock(async () => {
        const response = await sessionRequest('logout');
        if (!response.ok) throw requestError(response, await response.json().catch(() => null));
        clearSession();
        show('search');
      });
    })().catch(() => toast('Không thể đăng xuất. Vui lòng thử lại.', true)).finally(() => {
      logoutInFlight = null;
      button.disabled = false;
    });
  }
  return logoutInFlight;
}
$('#logout').addEventListener('click', logout);

// ---------- Search & book ----------
const pageSize = 20;
let tripPage = 0;
let bookingPage = 0;
let pendingBooking = null;
let tripRequest = 0;
let bookingRequest = 0;
let tripsById = new Map();
let bookingTrip = null;
let bookingDialogVersion = 0;
let resumeTrip = null; // trip a guest picked before signing in

function updatePage(prefix, page, count) {
  const hasPrev = page > 0;
  const hasNext = count >= pageSize;
  $('#' + prefix + '-pager').hidden = !hasPrev && !hasNext;
  $('#' + prefix + '-page').textContent = `Trang ${page + 1}`;
  $('#' + prefix + '-prev').disabled = !hasPrev;
  $('#' + prefix + '-next').disabled = !hasNext;
}

async function loadLocations() {
  const locations = await api('/locations').catch(() => []);
  const opts = locations.map((l) => `<option value="${l.id}">${esc(l.name)}</option>`).join('');
  document.querySelectorAll('#search-form select').forEach((s) => s.insertAdjacentHTML('beforeend', opts));
}

$('#departure-date').min = new Date().toLocaleDateString('en-CA'); // local YYYY-MM-DD
$('#swap').addEventListener('click', () => {
  const [o, d] = [$('#origin'), $('#destination')];
  [o.value, d.value] = [d.value, o.value];
});

const longDay = (v) => new Date(v).toLocaleDateString('vi-VN', { weekday: 'long', day: '2-digit', month: '2-digit', year: 'numeric' });

function tripCard(t) {
  const seats = t.availableSeats ?? 0;
  const bookable = t.status === 'SCHEDULED' && seats > 0;
  const dur = duration(t);
  return `
    <li class="trip">
      <div class="trip-carrier">
        <b class="operator">${esc(t.operatorName)}</b>
        ${t.vehicleType ? `<span class="vehicle-tag">${esc(t.vehicleType)}</span>` : ''}
        ${t.status === 'SCHEDULED' ? '' : chip(t.status)}
      </div>
      <div class="journey">
        <div class="stop">
          <time class="stop-time">${clock(t.departureTime)}</time>
          <span class="stop-place">${esc(t.origin)}</span>
          <span class="stop-date">${shortDate(t.departureTime)}</span>
        </div>
        <div class="leg" aria-hidden="true">
          <div class="leg-track">
            <i class="dot"></i>
            <i class="line"></i>
            ${dur ? `<span class="leg-dur">${dur}</span>` : ''}
            <i class="line"></i>
            <i class="dot end"></i>
          </div>
        </div>
        <div class="stop stop-end">
          <time class="stop-time">${clock(t.arrivalTime)}</time>
          <span class="stop-place">${esc(t.destination)}</span>
          <span class="stop-date">${shortDate(t.arrivalTime)}</span>
        </div>
      </div>
      <div class="trip-offer">
        <div class="offer-meta">
          <span class="price">${money(t.price)}</span>
          <span class="seats ${seats === 0 ? 'none' : seats <= 5 ? 'low' : ''}">${seats === 0 ? 'Hết chỗ' : `Còn ${seats} chỗ`}</span>
        </div>
        <button class="cta" data-book="${t.id}" ${bookable ? '' : 'disabled'}>Chọn chuyến</button>
      </div>
    </li>`;
}

// Group the (already time-ordered) trips under one heading per departure day.
function tripList(trips) {
  let lastDay = '';
  return trips.map((t) => {
    const d = t.departureTime.slice(0, 10);
    const head = d === lastDay ? '' : `<li class="day-head">${esc(longDay(t.departureTime))}</li>`;
    lastDay = d;
    return head + tripCard(t);
  }).join('');
}

async function loadTrips(page = tripPage) {
  const request = ++tripRequest;
  const listEl = $('#trips');
  listEl.setAttribute?.('aria-busy', 'true');
  const params = new URLSearchParams(Object.entries(formData($('#search-form'))).filter(([, v]) => v));
  params.set('page', page);
  params.set('size', pageSize);
  try {
    const trips = await api('/trips?' + params);
    if (request !== tripRequest) return;
    tripPage = page;
    updatePage('trip', tripPage, trips.length);
    const summary = $('#trip-summary');
    if (summary) summary.textContent = trips.length ? `${trips.length} chuyến trên trang này` : '';
    tripsById = new Map(trips.map((t) => [String(t.id), t]));
    listEl.innerHTML = tripList(trips)
      || '<li class="empty">Không có chuyến nào khớp. Thử bỏ bớt điều kiện hoặc chọn ngày khác.</li>';
  } catch (err) { if (request === tripRequest) toast(err.message, true); }
  finally { if (request === tripRequest) listEl.setAttribute?.('aria-busy', 'false'); }
}
onSubmit($('#search-form'), (d) => {
  if (d.originId && d.originId === d.destinationId) throw new Error('Điểm đi và điểm đến phải khác nhau.');
  return loadTrips(0);
});
$('#trip-prev').addEventListener('click', () => loadTrips(tripPage - 1));
$('#trip-next').addEventListener('click', () => loadTrips(tripPage + 1));

function newBookingKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

$('#trips').addEventListener('click', (e) => {
  const t = tripsById.get(e.target.closest('[data-book]')?.dataset.book);
  if (!t) return;
  if (!me) {
    resumeTrip = t;
    return showAuth('login');
  }
  openBooking(t);
});

function openBooking(t) {
  bookingTrip = t;
  const form = $('#book-form');
  form.reset();
  form.tripId.value = t.id;
  form.passengerName.value = me?.fullName ?? '';
  form.passengerPhone.value = me?.phone ?? '';
  form.quantity.max = t.availableSeats || '';
  $('#book-route').textContent = `${t.origin} → ${t.destination}`;
  $('#book-when').textContent = `${day(t.departureTime)} · ${clock(t.departureTime)} · ${t.operatorName}`;
  const err = form.querySelector('.form-error');
  if (err) err.hidden = true;
  bookStep('step');
  updateTotal();
  $('#book-dialog').showModal();
}

function updateTotal() {
  const qty = +$('#book-form').quantity.value || 0;
  $('#book-total').textContent = bookingTrip ? money(bookingTrip.price * qty) : '';
}
$('#book-form').quantity.addEventListener('input', updateTotal);

function bookingBody(form) {
  const data = formData(form);
  return { ...data, tripId: +data.tripId, quantity: +data.quantity };
}

async function requestHold(form, body, intent) {
  const send = () => api('/bookings', { method: 'POST', body, idempotencyKey: intent.key });
  const version = bookingDialogVersion;
  try {
    return await send();
  } catch (error) {
    // Retry a busy hold once, only while the same passenger request is still active.
    const seconds = Number(error.retryAfter);
    if (error.status !== 503 || error.code !== 'SERVICE_UNAVAILABLE'
        || !Number.isInteger(seconds) || seconds < 1 || seconds > 3) throw error;
    await new Promise(resolve => setTimeout(resolve, seconds * 1000 + Math.random() * 500));
    if (!$('#book-dialog').open || version !== bookingDialogVersion || pendingBooking !== intent || logoutInFlight) return null;
    if (JSON.stringify(bookingBody(form)) !== intent.body) throw error;
    return send();
  }
}

$('#book-form').addEventListener('submit', async (e) => {
  if (e.submitter?.value !== 'ok') return; // "Huỷ"/"Đóng" just close the dialog
  e.preventDefault();
  const body = bookingBody(e.target);
  const serialized = JSON.stringify(body);
  if (pendingBooking?.body !== serialized) {
    pendingBooking = { body: serialized, key: newBookingKey() };
  }
  const submit = e.submitter;
  const err = e.target.querySelector('.form-error');
  if (err) err.hidden = true;
  submit.disabled = true;
  try {
    const b = await requestHold(e.target, body, pendingBooking);
    if (!b) return;
    pendingBooking = null;
    startHold(b);
    loadTrips();
  } catch (ex) { formError(e.target, ex.message); }
  finally { submit.disabled = false; }
});
$('#go-bookings').addEventListener('click', () => { $('#book-dialog').close(); show('bookings'); });

const bookSteps = ['step', 'hold', 'done'];
const bookStep = (name) => {
  const idx = bookSteps.indexOf(name);
  bookSteps.forEach((s) => ($('#book-' + s).hidden = s !== name));
  document.querySelectorAll('[data-dstep]').forEach((el) => {
    const i = bookSteps.indexOf(el.dataset.dstep);
    el.classList.toggle('active', i === idx);
    el.classList.toggle('done', i < idx);
  });
};
let heldBooking = null;
let holdDeadline = 0;

function startHold(b) {
  clearInterval(startHold.timer);
  heldBooking = null;
  if (b.status === 'CONFIRMED') return showDone(b);
  if (b.status !== 'HELD') {
    $('#book-dialog').close();
    toast(`Vé ${b.bookingCode}: ${STATUS[b.status]?.[0] ?? b.status}.`);
    return show('bookings');
  }
  heldBooking = b;
  const now = performance.now();
  // API wall-clock timestamps are Vietnam time; HTTP Date anchors the countdown across retries and clock changes.
  // shortcut: without HTTP Date, use the browser clock; add server time to the API if a proxy strips that header.
  const serverNow = serverTime ? serverTime.date + now - serverTime.receivedAt : Date.now();
  holdDeadline = now + Date.parse(b.holdExpiresAt + '+07:00') - serverNow;
  $('#hold-total').textContent = `${b.quantity} ghế · ${money(b.totalAmount)}`;
  $('#hold-confirm').disabled = false;
  $('#hold-release').disabled = false;
  $('#hold-note').textContent = 'Xác nhận trước khi hết giờ, nếu không ghế sẽ được trả lại cho chuyến.';
  const tick = () => {
    const left = Math.max(0, Math.ceil((holdDeadline - performance.now()) / 1000));
    $('#hold-countdown').textContent = `${String(Math.floor(left / 60)).padStart(2, '0')}:${String(left % 60).padStart(2, '0')}`;
    if (!Number.isFinite(left) || left === 0) { clearInterval(startHold.timer); holdLapsed(); }
  };
  startHold.timer = setInterval(tick, 1000);
  tick();
  bookStep('hold');
}

function holdLapsed() {
  clearInterval(startHold.timer);
  $('#hold-countdown').textContent = '00:00';
  $('#hold-confirm').disabled = true;
  $('#hold-release').disabled = true;
  $('#hold-note').textContent = 'Đã hết thời gian giữ chỗ. Chọn chuyến để đặt lại.';
}

function showDone(b) {
  clearInterval(startHold.timer);
  $('#done-code').textContent = b.bookingCode;
  $('#done-summary').textContent = `${b.quantity} ghế · ${money(b.totalAmount)} · ${bookingTrip.origin} → ${bookingTrip.destination}, ${clock(bookingTrip.departureTime)} ${day(bookingTrip.departureTime)}`;
  bookStep('done');
}

const confirmBooking = (id) => api(`/bookings/${id}/confirm`, { method: 'POST' }).catch((err) => {
  if (err.status === 409) throw new Error('Hết thời gian giữ chỗ. Vui lòng đặt lại.');
  throw err;
});

$('#hold-confirm').addEventListener('click', async (e) => {
  const button = e.currentTarget;
  button.disabled = true;
  try { showDone(await confirmBooking(heldBooking.id)); }
  catch (err) {
    toast(err.message, true);
    if (/Hết thời gian/.test(err.message) || !Number.isFinite(holdDeadline) || performance.now() >= holdDeadline) holdLapsed();
    else button.disabled = false;
  }
});

$('#hold-release').addEventListener('click', async () => {
  try {
    await api('/bookings/' + heldBooking.id, { method: 'DELETE' });
    clearInterval(startHold.timer);
    $('#book-dialog').close();
    toast('Đã huỷ giữ chỗ');
    loadTrips();
  } catch (err) { toast(err.message, true); }
});
$('#book-dialog').addEventListener('close', () => {
  bookingDialogVersion++;
  clearInterval(startHold.timer);
});

// ---------- My bookings ----------
// shortcut: booking history carries only tripId, so each trip is fetched once and cached;
// add route and departure to BookingHistoryResponse if pages grow past ~20 distinct trips.
const tripCache = new Map();
const tripFor = (id) => {
  if (!tripCache.has(id)) tripCache.set(id, api('/trips/' + id).catch(() => null));
  return tripCache.get(id);
};

function bookingCard(b, t) {
  const actions = (b.status === 'HELD' ? `<button class="cta" data-confirm="${b.id}">Xác nhận</button>` : '')
    + (b.status === 'CONFIRMED' || b.status === 'HELD' ? `<button class="ghost danger" data-cancel="${b.id}">Huỷ vé</button>` : '');
  return `
    <li class="booking">
      <div class="booking-main">
        <div class="booking-head"><b>${t ? `${esc(t.origin)} → ${esc(t.destination)}` : `Chuyến #${b.tripId}`}</b>${chip(b.status)}</div>
        ${t ? `<p>${esc(day(t.departureTime))} · ${clock(t.departureTime)} · ${esc(t.operatorName)}</p>` : ''}
        ${b.status === 'HELD' && b.holdExpiresAt ? `<p class="deadline">Xác nhận trước ${clock(b.holdExpiresAt)}, nếu không ghế sẽ được trả lại.</p>` : ''}
        <p><span class="code">${esc(b.bookingCode)}</span> · ${esc(b.passengerName)} · ${b.quantity} ghế</p>
      </div>
      <div class="booking-side">
        <span class="price">${money(b.totalAmount)}</span>
        <div class="row-actions">${actions}</div>
      </div>
    </li>`;
}

async function loadBookings(page = bookingPage) {
  const request = ++bookingRequest;
  const listEl = $('#bookings');
  listEl.setAttribute?.('aria-busy', 'true');
  try {
    const list = await api(`/users/me/bookings?page=${page}&size=${pageSize}`);
    const trips = await Promise.all(list.map((b) => tripFor(b.tripId)));
    if (request !== bookingRequest || !token) return;
    bookingPage = page;
    updatePage('booking', bookingPage, list.length);
    listEl.innerHTML = list.map((b, i) => bookingCard(b, trips[i])).join('')
      || '<li class="empty">Bạn chưa đặt vé nào. Vào Tìm chuyến để chọn chuyến đầu tiên.</li>';
  } catch (err) { if (request === bookingRequest && token) toast(err.message, true); }
  finally { if (request === bookingRequest) listEl.setAttribute?.('aria-busy', 'false'); }
}
$('#booking-prev').addEventListener('click', () => loadBookings(bookingPage - 1));
$('#booking-next').addEventListener('click', () => loadBookings(bookingPage + 1));

$('#bookings').addEventListener('click', async (e) => {
  if (e.target.dataset.confirm) {
    try { await confirmBooking(e.target.dataset.confirm); toast('Đã xác nhận vé'); }
    catch (err) { toast(err.message, true); }
    return loadBookings();
  }
  const id = e.target.dataset.cancel;
  if (!id || !confirm('Huỷ vé này?')) return;
  try {
    await api('/bookings/' + id, { method: 'DELETE' });
    toast('Đã huỷ vé');
    loadBookings();
  } catch (err) { toast(err.message, true); }
});

// ---------- Concurrency demo ----------
onSubmit($('#stress-form'), async ({ tripId, n }) => {
  const out = $('#stress-out');
  const before = await api('/trips/' + tripId);
  out.textContent = `Chuyến #${tripId}: còn ${before.availableSeats} ghế. Đang gửi ${n} yêu cầu cùng lúc…`;

  const body = { tripId: +tripId, passengerName: 'Load Test', passengerPhone: '0900000000', quantity: 1 };
  const started = performance.now();
  const results = await Promise.allSettled(Array.from({ length: +n }, () =>
    api('/bookings', { method: 'POST', body, idempotencyKey: newBookingKey() })));
  const ms = Math.round(performance.now() - started);

  const ok = results.filter((r) => r.status === 'fulfilled').length;
  const errors = {};
  results.filter((r) => r.status === 'rejected').forEach((r) => (errors[r.reason.message] = (errors[r.reason.message] || 0) + 1));
  const after = await api('/trips/' + tripId);
  const consistent = before.availableSeats - ok === after.availableSeats && ok <= before.availableSeats;

  out.textContent = [
    `Ghế trước:      ${before.availableSeats}`,
    `Yêu cầu gửi:    ${n} (xong trong ${ms} ms)`,
    `Thành công:     ${ok}`,
    `Bị từ chối:     ${+n - ok}`,
    ...Object.entries(errors).map(([m, c]) => `   ${c} × ${m}`),
    `Ghế sau:        ${after.availableSeats}`,
    '',
    consistent ? '[PASS] Nhất quán: không oversell, số ghế khớp số vé bán ra.' : '[FAIL] KHÔNG nhất quán: số ghế không khớp số vé bán ra!',
  ].join('\n');
});

// ---------- Auth: login → (register → verify) / (forgot → reset) ----------
const authScreens = ['login', 'totp', 'register', 'verify', 'forgot', 'reset'];
let pendingTotpLogin = null;
const visibleAuthForm = () => ($('#view-auth').hidden ? null : authScreens.map((s) => $('#' + s + '-form')).find((f) => !f.hidden));

function showAuth(screen, { email, notice } = {}) {
  if (screen !== 'totp') pendingTotpLogin = null;
  email ??= visibleAuthForm()?.email?.value;
  authScreens.forEach((s) => ($('#' + s + '-form').hidden = s !== screen));
  const form = $('#' + screen + '-form');
  form.querySelector('.form-error').hidden = true;
  if (email && form.email) form.email.value = email;
  const n = form.querySelector('.form-notice');
  if (n) { n.textContent = notice ?? ''; n.hidden = !notice; }
  show('auth');
  (form.email?.value
    ? form.querySelector('input:not([type=hidden]):not([name=email])')
    : (form.email || form.querySelector('input:not([type=hidden])')))?.focus();
}
document.querySelectorAll('[data-auth]').forEach((b) => b.addEventListener('click', () => showAuth(b.dataset.auth)));

document.querySelectorAll('[data-toggle-pw]').forEach((b) => b.addEventListener('click', () => {
  const input = b.previousElementSibling;
  const reveal = input.type === 'password';
  input.type = reveal ? 'text' : 'password';
  b.textContent = reveal ? 'Ẩn' : 'Hiện';
  b.setAttribute('aria-pressed', String(reveal));
  b.setAttribute('aria-label', reveal ? 'Ẩn mật khẩu' : 'Hiện mật khẩu');
}));

function cooldown(btn, seconds) {
  const label = (btn.dataset.label ??= btn.textContent);
  clearTimeout(btn.timer);
  btn.disabled = true;
  const tick = () => {
    if (seconds <= 0) { btn.disabled = false; btn.textContent = label; return; }
    btn.textContent = `${label} (${seconds--}s)`;
    btn.timer = setTimeout(tick, 1000);
  };
  tick();
}

async function loadProfile() {
  if (!token) return;
  try {
    const profile = await api('/users/me');
    me = { ...me, ...profile };
    $('#profile-email').value = profile.email ?? '';
    $('#profile-name').value = profile.fullName ?? '';
    $('#profile-phone').value = profile.phone ?? '';
  } catch (err) { toast(err.message, true); }
}

onSubmit($('#profile-form'), async (d) => {
  const updated = await api('/users/me', { method: 'PUT', body: { fullName: d.fullName, phone: d.phone } });
  me = { ...me, ...updated };
  $('#who').textContent = me.fullName ?? '';
  toast('Đã cập nhật thông tin cá nhân');
});

onSubmit($('#password-form'), async (d, form) => {
  const email = me?.email ?? '';
  await api('/users/me/password', { method: 'PUT', body: { currentPassword: d.currentPassword, newPassword: d.newPassword } });
  form.reset();
  clearSession();
  showAuth('login', { email, notice: 'Đã đổi mật khẩu. Vui lòng đăng nhập lại bằng mật khẩu mới.' });
});

async function completeLogin(res, form) {
  token = res.token;
  sessionStorage.setItem('token', token);
  form.reset();
  await refreshUser();
  toast(`Xin chào, ${me?.fullName ?? ''}`);
  const t = resumeTrip;
  resumeTrip = null;
  show('search');
  if (t) openBooking(t);
}

onSubmit($('#login-form'), async (d, form) => {
  const body = { email: d.email, password: d.password };
  let res;
  try { res = await api('/auth/login', { method: 'POST', body }); }
  catch (e) {
    if (e.status === 403 && e.code === 'EMAIL_NOT_VERIFIED') {
      form.reset();
      showAuth('verify', { email: d.email, notice: 'Tài khoản chưa được kích hoạt. Nhập mã 6 số đã gửi qua email hoặc bấm Gửi lại mã.' });
      return;
    }
    if (e.status === 403 && e.code === 'TOTP_REQUIRED') {
      pendingTotpLogin = { email: d.email, password: d.password };
      form.reset();
      showAuth('totp', { notice: `Đang đăng nhập với ${d.email}.` });
      return;
    }
    if (e.status === 401) throw new Error('Email hoặc mật khẩu không đúng.');
    throw e;
  }
  await completeLogin(res, form);
});

onSubmit($('#totp-form'), async (d, form) => {
  if (!pendingTotpLogin) {
    showAuth('login');
    return;
  }
  const body = { email: pendingTotpLogin.email, password: pendingTotpLogin.password, totpCode: d.totpCode.trim() };
  let res;
  try { res = await api('/auth/login', { method: 'POST', body }); }
  catch (e) {
    if (e.status === 401) throw new Error('Mã 2FA không đúng hoặc đã hết hạn.');
    throw e;
  }
  pendingTotpLogin = null;
  await completeLogin(res, form);
});

onSubmit($('#register-form'), async (d, form) => {
  await api('/auth/register', { method: 'POST', body: d });
  form.reset();
  showAuth('verify', { email: d.email, notice: `Nếu ${d.email} hợp lệ, mã kích hoạt đã được gửi tới hộp thư. Mã có thể mất vài giây để tới.` });
  cooldown($('#resend'), 60);
});

onSubmit($('#verify-form'), async (d, form) => {
  await api('/auth/verify-email', { method: 'POST', body: d });
  form.reset();
  showAuth('login', { email: d.email, notice: 'Tài khoản đã được kích hoạt. Đăng nhập để tiếp tục.' });
});

$('#resend').addEventListener('click', async (e) => {
  const form = $('#verify-form');
  const btn = e.currentTarget;
  if (!form.email.reportValidity()) return;
  btn.disabled = true;
  try {
    await api('/auth/resend-verification', { method: 'POST', body: { email: form.email.value } });
    toast('Đã gửi lại mã. Kiểm tra hộp thư sau vài giây.');
    cooldown(btn, 60);
  } catch (err) { btn.disabled = false; formError(form, err.message); }
});

onSubmit($('#forgot-form'), async (d) => {
  await api('/auth/forgot-password', { method: 'POST', body: d });
  showAuth('reset', { email: d.email, notice: `Nếu ${d.email} đã đăng ký, mã đặt lại mật khẩu đã được gửi tới hộp thư.` });
});

onSubmit($('#reset-form'), async (d, form) => {
  await api('/auth/reset-password', { method: 'POST', body: d });
  form.reset();
  showAuth('login', { email: d.email, notice: 'Đã đổi mật khẩu. Đăng nhập bằng mật khẩu mới.' });
});

// ---------- Boot ----------
const isLocalDemo = !window.BUSBOOKING_API && ['localhost', '127.0.0.1', '::1', '[::1]'].includes(window.location?.hostname);
document.querySelectorAll('.demo-note').forEach((el) => (el.hidden = !isLocalDemo));
loadLocations();
refreshUser().then(() => show('search'));
