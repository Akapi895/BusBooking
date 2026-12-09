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

// Demo only: token in sessionStorage is readable by any script on the page.
let token = sessionStorage.getItem('token');
let refreshToken = sessionStorage.getItem('refreshToken');
let refreshInFlight = null;
let me = null;
let serverTime = null;
const API = (window.BUSBOOKING_API || '') + '/api';

async function tryRefresh() {
  if (!refreshToken) return false;
  if (!refreshInFlight) {
    const rt = refreshToken;
    refreshInFlight = fetch(API + '/auth/refresh', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: rt }),
    }).then(async (r) => {
      if (!r.ok) return false;
      const d = await r.json().catch(() => null);
      if (!d?.token) return false;
      token = d.token;
      sessionStorage.setItem('token', token);
      if (d.refreshToken) {
        refreshToken = d.refreshToken;
        sessionStorage.setItem('refreshToken', refreshToken);
      }
      return true;
    }).catch(() => false).finally(() => { refreshInFlight = null; });
  }
  return refreshInFlight;
}

async function api(path, { method = 'GET', body, idempotencyKey, pageInfo = false, _retried = false } = {}) {
  const headers = {};
  if (body) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = 'Bearer ' + token;
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey;
  const res = await fetch(API + path, { method, headers, body: body && JSON.stringify(body) });
  const date = Date.parse(res.headers.get('Date'));
  if (Number.isFinite(date)) serverTime = { date, receivedAt: performance.now() };
  const data = res.status === 204 ? null : await res.json().catch(() => null);
  if (!res.ok) {
    if (res.status === 401 && token && !_retried && path !== '/auth/refresh' && await tryRefresh()) {
      return api(path, { method, body, idempotencyKey, pageInfo, _retried: true });
    }
    if (res.status === 401 && token) logout();
    const details = data?.details ? ' (' + Object.values(data.details).join('; ') + ')' : '';
    const err = new Error((data?.message || res.statusText || 'Request failed') + details);
    err.status = res.status;
    err.code = data?.error ?? null;
    throw err;
  }
  if (pageInfo) {
    const values = ['X-Page', 'X-Page-Size', 'X-Total-Count', 'X-Total-Pages'].map((name) => res.headers.get(name));
    if (values.some((value) => value === null || !/^\d+$/.test(value))) {
      throw new Error('Không đọc được thông tin phân trang. Vui lòng tải lại sau khi máy chủ cập nhật.');
    }
    const [page, size, total, totalPages] = values.map(Number);
    if (![page, size, total, totalPages].every(Number.isSafeInteger) || size < 1 || size > 100 || Math.ceil(total / size) !== totalPages) {
      throw new Error('Thông tin phân trang từ máy chủ không hợp lệ.');
    }
    return { items: data, page, size, total, totalPages };
  }
  return data;
}

const apiPage = (path) => api(path, { pageInfo: true });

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
    const data = formData(form);
    const policy = passwordForms.get(form);
    if (policy && !passwordValid(data[policy.field])) {
      formError(form, passwordHelp);
      return;
    }
    if (btn.disabled) return;
    btn.disabled = true;
    try { await fn(data, form); } catch (ex) { formError(form, ex.message); }
    finally { btn.disabled = false; if (policy) updatePasswordRules(form); }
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
  document.querySelectorAll('.auth-only').forEach((el) => (el.hidden = !me));
  document.querySelectorAll('.guest-only').forEach((el) => (el.hidden = !!me));
  $('#who').textContent = me ? me.fullName : '';
  if (me) await refreshHolds();
  else clearHolds();
  return me;
}

function logout() {
  const old = token;
  token = null;
  refreshToken = null;
  pendingBooking = null;
  resumeTrip = null;
  bookingPage = 0;
  clearHolds();
  $('#book-dialog').close();
  sessionStorage.removeItem('token');
  sessionStorage.removeItem('refreshToken');
  // Revoke server-side too; plain fetch so a 401 here cannot loop back into logout().
  if (old) fetch(API + '/auth/logout', { method: 'POST', headers: { Authorization: 'Bearer ' + old } }).catch(() => {});
  refreshUser();
  show('search');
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
let resumeTrip = null; // trip a guest picked before signing in

<<<<<<< Updated upstream
function updatePage(prefix, page, count) {
  const hasPrev = page > 0;
  const hasNext = count >= pageSize;
  $('#' + prefix + '-pager').hidden = !hasPrev && !hasNext;
  $('#' + prefix + '-page').textContent = `Trang ${page + 1}`;
  $('#' + prefix + '-prev').disabled = !hasPrev;
  $('#' + prefix + '-next').disabled = !hasNext;
=======
const pagination = { trip: null, booking: null };
function pageNumbers(page, totalPages) {
  const current = page + 1;
  const numbers = new Set([1, totalPages]);
  const start = Math.max(2, Math.min(current - 1, totalPages - 3));
  for (let n = start; n <= Math.min(totalPages - 1, Math.max(current + 1, 4)); n++) numbers.add(n);
  const result = [];
  let previous = 0;
  for (const n of [...numbers].filter((n) => n > 0).sort((a, b) => a - b)) {
    if (n - previous === 2) result.push(previous + 1);
    else if (n - previous > 2) result.push('…');
    result.push(n);
    previous = n;
  }
  return result;
}
function updatePage(prefix, result) {
  pagination[prefix] = result;
  const { page, totalPages, total } = result;
  $('#' + prefix + '-page').textContent = `Trang ${page + 1} / ${Math.max(1, totalPages)} · ${total} kết quả`;
  $('#' + prefix + '-pager').hidden = totalPages <= 1;
  $('#' + prefix + '-prev').disabled = page === 0;
  $('#' + prefix + '-next').disabled = page + 1 >= totalPages;
  $('#' + prefix + '-pages').innerHTML = pageNumbers(page, totalPages).map((n) => n === '…'
    ? '<span class="page-ellipsis" aria-hidden="true">…</span>'
    : `<button type="button" data-page="${n - 1}" aria-label="Trang ${n}" ${n === page + 1 ? 'aria-current="page"' : ''}>${n}</button>`).join('');
}
for (const [prefix, load] of [['trip', (page) => loadTrips(page)], ['booking', (page) => loadBookings(page)]]) {
  $('#' + prefix + '-pages').addEventListener('click', (event) => {
    const button = event.target.closest('button[data-page]');
    const page = Number(button?.dataset.page);
    if (button && Number.isInteger(page) && page >= 0 && page < pagination[prefix].totalPages) load(page);
  });
>>>>>>> Stashed changes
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
    const result = await apiPage('/trips?' + params);
    if (request !== tripRequest) return;
<<<<<<< Updated upstream
    tripPage = page;
    updatePage('trip', tripPage, trips.length);
    const summary = $('#trip-summary');
    if (summary) summary.textContent = trips.length ? `${trips.length} chuyến trên trang này` : '';
=======
    if (page > Math.max(0, result.totalPages - 1)) return loadTrips(Math.max(0, result.totalPages - 1));
    const trips = result.items;
    tripPage = result.page;
    updatePage('trip', result);
>>>>>>> Stashed changes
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
  const existing = [...activeHolds.values()].find((h) => h.booking.tripId === t.id && h.deadline > performance.now());
  if (existing) return openHold(existing.booking.id);
  heldBooking = null;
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

$('#book-form').addEventListener('submit', async (e) => {
  if (e.submitter?.value !== 'ok') return; // "Huỷ"/"Đóng" just close the dialog
  e.preventDefault();
  const d = formData(e.target);
  const body = { ...d, tripId: +d.tripId, quantity: +d.quantity };
  const serialized = JSON.stringify(body);
  if (pendingBooking?.body !== serialized) {
    pendingBooking = { body: serialized, key: newBookingKey() };
  }
  const submit = e.submitter;
  const err = e.target.querySelector('.form-error');
  if (err) err.hidden = true;
  submit.disabled = true;
  try {
    const b = await api('/bookings', { method: 'POST', body, idempotencyKey: pendingBooking.key });
    pendingBooking = null;
    startHold(b);
    loadTrips();
  } catch (ex) { formError(e.target, ex.message); }
  finally { submit.disabled = false; }
});
$('#book-close').addEventListener('click', () => { holdViewRequest++; $('#book-dialog').close(); });
$('#go-bookings').addEventListener('click', () => { $('#book-dialog').close(); show('bookings'); });

<<<<<<< Updated upstream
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
=======
// ---------- Holds: UI dismissal never changes a booking or its absolute deadline ----------
const bookStep = (name) => ['step', 'hold', 'done'].forEach((s) => ($('#book-' + s).hidden = s !== name));
>>>>>>> Stashed changes
let heldBooking = null;
let holdDeadline = 0;
const activeHolds = new Map();
let holdPoll = null;
let holdsInFlight = null;
let holdGeneration = 0;
let holdRevision = 0;
let holdViewRequest = 0;

function deadlineFor(b) {
  const now = performance.now();
  const serverNow = serverTime ? serverTime.date + now - serverTime.receivedAt : Date.now();
  const value = b.holdExpiresAt;
  const expires = value ? Date.parse(/[zZ]|[+-]\d\d:\d\d$/.test(value) ? value : value + '+07:00') : NaN;
  return now + expires - serverNow;
}
const remaining = (deadline) => Math.max(0, Math.ceil((deadline - performance.now()) / 1000)) || 0;
const countdown = (seconds) => `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`;

function clearHolds() {
  holdGeneration++;
  holdViewRequest++;
  clearInterval(startHold.timer);
  clearTimeout(holdPoll);
  holdPoll = null;
  holdsInFlight = null;
  activeHolds.clear();
  heldBooking = null;
  $('#active-holds').hidden = true;
  $('#hold-list').innerHTML = '';
}
function scheduleHoldSync(delay = 15000) {
  clearTimeout(holdPoll);
  if (!token) return;
  holdPoll = setTimeout(() => { holdPoll = null; void refreshHolds(); }, delay);
}
function renderHolds() {
  $('#active-holds').hidden = !activeHolds.size;
  $('#hold-list').innerHTML = [...activeHolds.values()].map(({ booking: b, deadline }) =>
    `<button type="button" data-hold="${b.id}"><span>${esc(b.bookingCode)} · ${b.quantity} ghế</span><time>${remaining(deadline) ? countdown(remaining(deadline)) : 'Hết hạn · đang cập nhật'}</time><span>Xem giữ chỗ →</span></button>`).join('');
}
function tickHolds() {
  renderHolds();
  let running = false;
  for (const h of activeHolds.values()) if (remaining(h.deadline) > 0) running = true;
  if (heldBooking?.status === 'HELD') {
    const left = remaining(holdDeadline);
    $('#hold-countdown').textContent = countdown(left);
    if (!left) holdLapsed();
  }
  if (!running) clearInterval(startHold.timer);
}
function runHoldClock() {
  clearInterval(startHold.timer);
  if ([...activeHolds.values()].some((h) => remaining(h.deadline) > 0)) startHold.timer = setInterval(tickHolds, 1000);
  tickHolds();
}
async function refreshHolds() {
  if (!token) return;
  if (me?.role && me.role !== 'USER') { clearHolds(); return; }
  if (holdsInFlight) return holdsInFlight;
  const generation = holdGeneration;
  const revision = holdRevision;
  holdsInFlight = (async () => {
    let failed = false;
    try {
      const records = [];
      for (let page = 0, totalPages = 1; page < totalPages; page++) {
        const result = await apiPage(`/users/me/bookings?status=HELD&page=${page}&size=100`);
        if (generation !== holdGeneration || !token) return;
        totalPages = result.totalPages;
        records.push(...result.items);
      }
      // A GET begun before a successful create/confirm/cancel must not erase newer UI state.
      if (revision !== holdRevision) return;
      const previous = new Set(activeHolds.keys());
      activeHolds.clear();
      for (const booking of records) activeHolds.set(String(booking.id), { booking, deadline: deadlineFor(booking) });
      const changed = [...previous].some((id) => !activeHolds.has(id));
      if (heldBooking && previous.has(String(heldBooking.id)) && !activeHolds.has(String(heldBooking.id))) {
        const current = await api('/bookings/' + heldBooking.id);
        if (generation !== holdGeneration || !token) return;
        heldBooking = current;
        if (current.status === 'EXPIRED') holdLapsed();
        else if ($('#book-dialog').open && !$('#book-hold').hidden) {
          if (current.status === 'CONFIRMED') showDone(current);
          else { $('#book-dialog').close(); toast(`Vé ${current.bookingCode}: ${STATUS[current.status]?.[0] ?? current.status}.`); }
        }
      }
      runHoldClock();
      if (changed) {
        void loadTrips();
        if (!$('#view-bookings').hidden) void loadBookings();
      }
    } catch (err) {
      failed = true;
      if (err.status === 403) { clearHolds(); return; }
      // Keep known holds on transient errors; retry without inventing a new reservation.
      if (generation === holdGeneration && token) toast('Chưa cập nhật được giữ chỗ. Hệ thống sẽ thử lại.', true);
    } finally {
      if (generation === holdGeneration) {
        holdsInFlight = null;
        if (activeHolds.size || failed) scheduleHoldSync(revision === holdRevision ? 15000 : 0);
      }
    }
  })();
  return holdsInFlight;
}
function startHold(b) {
  holdRevision++;
  if (b.status !== 'HELD') {
    activeHolds.delete(String(b.id));
    heldBooking = b;
    runHoldClock();
    if (b.status === 'CONFIRMED') return showDone(b);
    $('#book-dialog').close();
    toast(`Vé ${b.bookingCode}: ${STATUS[b.status]?.[0] ?? b.status}.`);
    return show('bookings');
  }
  heldBooking = b;
  holdDeadline = deadlineFor(b);
  activeHolds.set(String(b.id), { booking: b, deadline: holdDeadline });
  $('#hold-total').textContent = `${b.quantity} ghế · ${money(b.totalAmount)}`;
  $('#hold-confirm').disabled = false;
  $('#hold-release').disabled = false;
  $('#hold-note').textContent = 'Xác nhận trước khi hết giờ. Bạn có thể đóng cửa sổ và xem lại tại Chỗ đang giữ hoặc Vé của tôi.';
  bookStep('hold');
  runHoldClock();
  scheduleHoldSync();
}
function holdLapsed() {
  if (heldBooking) {
    const held = activeHolds.get(String(heldBooking.id));
    if (held) held.deadline = Math.min(held.deadline, performance.now());
  }
  if (![...activeHolds.values()].some((h) => remaining(h.deadline) > 0)) clearInterval(startHold.timer);
  $('#hold-countdown').textContent = '00:00';
  $('#hold-confirm').disabled = true;
  $('#hold-release').disabled = true;
  $('#hold-note').textContent = 'Đã hết thời gian giữ chỗ. Hệ thống sẽ cập nhật vé và trả ghế tự động.';
}
async function openHold(id) {
  const request = ++holdViewRequest;
  try {
    const generation = holdGeneration;
    const b = await api('/bookings/' + id);
    const t = await tripFor(b.tripId);
    if (generation !== holdGeneration || request !== holdViewRequest || !token) return;
    bookingTrip = t;
    $('#book-route').textContent = t ? `${t.origin} → ${t.destination}` : `Chuyến #${b.tripId}`;
    $('#book-when').textContent = t ? `${day(t.departureTime)} · ${clock(t.departureTime)} · ${t.operatorName}` : '';
    startHold(b);
    if (b.status === 'HELD' || b.status === 'CONFIRMED') {
      if (!$('#book-dialog').open) $('#book-dialog').showModal();
    }
  } catch (err) { toast(err.message, true); }
}
$('#hold-list').addEventListener('click', (e) => {
  const button = e.target.closest('[data-hold]');
  if (button) void openHold(button.dataset.hold);
});
function showDone(b) {
  holdRevision++;
  activeHolds.delete(String(b.id));
  heldBooking = b;
  runHoldClock();
  if (!activeHolds.size) clearTimeout(holdPoll);
  $('#done-code').textContent = b.bookingCode;
  $('#done-summary').textContent = `${b.quantity} ghế · ${money(b.totalAmount)}`
    + (bookingTrip ? ` · ${bookingTrip.origin} → ${bookingTrip.destination}, ${clock(bookingTrip.departureTime)} ${day(bookingTrip.departureTime)}` : '');
  bookStep('done');
  if (!$('#view-bookings').hidden) void loadBookings();
}
const confirmBooking = (id) => api(`/bookings/${id}/confirm`, { method: 'POST' }).catch((err) => {
  if (err.status === 409) throw new Error('Hết thời gian giữ chỗ. Vui lòng đặt lại.');
  throw err;
});
$('#hold-confirm').addEventListener('click', async (e) => {
  const button = e.currentTarget;
  if (button.disabled || !heldBooking || !remaining(holdDeadline)) return;
  const id = heldBooking.id;
  const view = holdViewRequest;
  button.disabled = true;
  $('#hold-release').disabled = true;
  try {
    const confirmed = await confirmBooking(id);
    if (view === holdViewRequest) showDone(confirmed);
    else {
      holdRevision++;
      activeHolds.delete(String(id));
      if (heldBooking?.id === id) heldBooking = confirmed;
      runHoldClock();
      toast(`Đã xác nhận vé ${confirmed.bookingCode}`);
      if (!$('#view-bookings').hidden) void loadBookings();
    }
  }
  catch (err) {
    toast(err.message, true);
    if (view !== holdViewRequest) { void refreshHolds(); return; }
    if (/Hết thời gian/.test(err.message) || !remaining(holdDeadline)) { holdLapsed(); scheduleHoldSync(0); }
    else { button.disabled = false; $('#hold-release').disabled = false; }
  }
});
$('#hold-release').addEventListener('click', async (e) => {
  const button = e.currentTarget;
  if (button.disabled || !heldBooking) return;
  const id = heldBooking.id;
  const view = holdViewRequest;
  button.disabled = true;
  $('#hold-confirm').disabled = true;
  try {
    await api('/bookings/' + id, { method: 'DELETE' });
    holdRevision++;
    activeHolds.delete(String(id));
    if (heldBooking?.id === id) heldBooking = null;
    runHoldClock();
    if (view === holdViewRequest) $('#book-dialog').close();
    toast('Đã huỷ giữ chỗ');
    void loadTrips();
    if (!$('#view-bookings').hidden) void loadBookings();
  } catch (err) {
    toast(err.message, true);
    if (view === holdViewRequest && remaining(holdDeadline)) { button.disabled = false; $('#hold-confirm').disabled = false; }
    void refreshHolds();
  }
});
// Native Escape and X only dismiss the dialog. Neither stops the clock nor calls an API.
$('#book-dialog').addEventListener('cancel', () => { holdViewRequest++; });
window.addEventListener?.('focus', () => { if (token) void refreshHolds(); });
document.addEventListener?.('visibilitychange', () => { if (!document.hidden && token) void refreshHolds(); });

// ---------- My bookings ----------
// shortcut: booking history carries only tripId, so each trip is fetched once and cached;
// add route and departure to BookingHistoryResponse if pages grow past ~20 distinct trips.
const tripCache = new Map();
const tripFor = (id) => {
  if (!tripCache.has(id)) tripCache.set(id, api('/trips/' + id).catch(() => null));
  return tripCache.get(id);
};

function bookingCard(b, t) {
<<<<<<< Updated upstream
  const actions = (b.status === 'HELD' ? `<button class="cta" data-confirm="${b.id}">Xác nhận</button>` : '')
=======
  const actions = (b.status === 'HELD' ? `<button class="primary" data-hold="${b.id}">Xem giữ chỗ</button>` : '')
>>>>>>> Stashed changes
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
    const result = await apiPage(`/users/me/bookings?page=${page}&size=${pageSize}`);
    if (request !== bookingRequest || !token) return;
    if (page > Math.max(0, result.totalPages - 1)) return loadBookings(Math.max(0, result.totalPages - 1));
    const list = result.items;
    const trips = await Promise.all(list.map((b) => tripFor(b.tripId)));
    if (request !== bookingRequest || !token) return;
    bookingPage = result.page;
    updatePage('booking', result);
    listEl.innerHTML = list.map((b, i) => bookingCard(b, trips[i])).join('')
      || '<li class="empty">Bạn chưa đặt vé nào. Vào Tìm chuyến để chọn chuyến đầu tiên.</li>';
  } catch (err) { if (request === bookingRequest && token) toast(err.message, true); }
  finally { if (request === bookingRequest) listEl.setAttribute?.('aria-busy', 'false'); }
}
$('#booking-prev').addEventListener('click', () => loadBookings(bookingPage - 1));
$('#booking-next').addEventListener('click', () => loadBookings(bookingPage + 1));

$('#bookings').addEventListener('click', async (e) => {
  const hold = e.target.closest('[data-hold]');
  if (hold) return openHold(hold.dataset.hold);
  const id = e.target.dataset.cancel;
  if (!id || !confirm('Huỷ vé này?')) return;
  try {
    await api('/bookings/' + id, { method: 'DELETE' });
    holdRevision++;
    activeHolds.delete(String(id));
    if (String(heldBooking?.id) === String(id)) heldBooking = null;
    runHoldClock();
    toast('Đã huỷ vé');
    await refreshHolds();
    void loadTrips();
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
  const selection = { start: input.selectionStart, end: input.selectionEnd, direction: input.selectionDirection };
  const reveal = input.type === 'password';
  input.type = reveal ? 'text' : 'password';
  b.textContent = reveal ? 'Ẩn' : 'Hiện';
  b.setAttribute('aria-pressed', String(reveal));
  b.setAttribute('aria-label', reveal ? 'Ẩn mật khẩu' : 'Hiện mật khẩu');
  input.focus({ preventScroll: true });
  input.setSelectionRange?.(selection.start, selection.end, selection.direction);
}));

const passwordHelp = 'Mật khẩu cần 8–128 ký tự, ít nhất 1 chữ hoa (A–Z) và 1 ký tự đặc biệt (ví dụ !@#$%^&*).';
const passwordChecks = (value = '') => ({
  length: [...value].length >= 8 && [...value].length <= 128,
  uppercase: /[A-Z]/.test(value),
  special: /[\p{P}\p{S}]/u.test(value),
});
const passwordValid = (value) => Object.values(passwordChecks(value)).every(Boolean);
const passwordForms = new Map();
function updatePasswordRules(form) {
  const { input } = passwordForms.get(form);
  const checks = passwordChecks(input.value);
  for (const [rule, valid] of Object.entries(checks)) {
    const item = form.querySelector(`[data-rule="${rule}"]`);
    item.classList.toggle('met', valid);
    item.setAttribute('aria-label', `${valid ? 'Đạt' : 'Chưa đạt'}: ${item.textContent}`);
  }
  input.setCustomValidity?.(input.value && !passwordValid(input.value) ? passwordHelp : '');
  form.querySelector('button.primary').disabled = !passwordValid(input.value);
}
for (const [selector, field, inputSelector] of [
  ['#register-form', 'password', '#reg-password'],
  ['#password-form', 'newPassword', '#new-password'],
  ['#reset-form', 'newPassword', '#reset-password'],
]) {
  const form = $(selector), input = $(inputSelector);
  passwordForms.set(form, { field, input });
  input.addEventListener('input', () => updatePasswordRules(form));
  form.addEventListener('reset', () => setTimeout(() => updatePasswordRules(form), 0));
  updatePasswordRules(form);
}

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
  token = null;
  refreshToken = null;
  sessionStorage.removeItem('token');
  sessionStorage.removeItem('refreshToken');
  await refreshUser();
  showAuth('login', { email, notice: 'Đã đổi mật khẩu. Vui lòng đăng nhập lại bằng mật khẩu mới.' });
});

async function completeLogin(res, form) {
  token = res.token;
  sessionStorage.setItem('token', token);
  if (res.refreshToken) {
    refreshToken = res.refreshToken;
    sessionStorage.setItem('refreshToken', refreshToken);
  }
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
