(() => {
  'use strict';
  const client = window.BusBooking;
  const { api, apiPage } = client;
  const { esc, money, vietnamTime, pageNumbers, passwordChecks, passwordValid, passwordHelp } = window.BusBookingUI;
  const resources = window.BusBookingAdminResources;
  const $ = (selector) => document.querySelector(selector);
  const BOOKING = ['HELD', 'CONFIRMED', 'CANCELLED', 'EXPIRED', 'REFUND_PENDING', 'REFUNDED'];
  const TRIP = ['SCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'];
  const labels = { ACTIVE: 'Hoạt động', INACTIVE: 'Ngừng hoạt động', MAINTENANCE: 'Bảo trì', SCHEDULED: 'Sắp khởi hành', IN_PROGRESS: 'Đang chạy', COMPLETED: 'Hoàn thành', CANCELLED: 'Đã hủy', HELD: 'Đang giữ chỗ', CONFIRMED: 'Đã xác nhận', EXPIRED: 'Hết hạn', REFUND_PENDING: 'Chờ hoàn tiền', REFUNDED: 'Đã ghi nhận hoàn tiền' };
  const AUDIT = 'audit-logs';
  const outcomes = { SUCCEEDED: 'Thành công', DENIED: 'Bị từ chối', FAILED: 'Thất bại' };
  const outcomeStyles = { SUCCEEDED: 'ok', DENIED: 'warn', FAILED: 'err' };
  const auditClock = new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
  });
  const badge = (value) => `<span class="chip ${['ACTIVE', 'CONFIRMED', 'SCHEDULED'].includes(value) ? 'ok' : ['HELD', 'REFUND_PENDING'].includes(value) ? 'warn' : ''}">${esc(labels[value] || value)}</span>`;
  let me, view = 'overview', generation = 0, page = 0, rows = new Map(), editing = null, confirmAction = null;
  let references = {};
  let filters = {};
  function notify(message, error = false) {
    const el = $('#toast'); el.textContent = message; el.className = error ? 'err' : '';
    el.setAttribute('role', error ? 'alert' : 'status'); el.hidden = false;
    clearTimeout(notify.timer); notify.timer = setTimeout(() => { el.hidden = true; }, 5000);
  }
  function message(error) {
    return error.message + (error.code ? ` [${error.code}]` : '') + (error.retryAfter ? ` · Thử lại sau ${error.retryAfter} giây.` : '');
  }
  function status(text = '', error = false) {
    $('#admin-status').textContent = text; $('#admin-status').className = error ? 'error' : '';
    $('#admin-status').setAttribute('role', error ? 'alert' : 'status');
  }
  async function submit(form, operation) {
    if (!form.reportValidity()) return;
    const button = form.querySelector('button.primary') || form.querySelector('button:not([type="button"])');
    if (button.disabled) return;
    const error = form.querySelector('.form-error'); if (error) error.hidden = true;
    button.disabled = true;
    try { await operation(Object.fromEntries(new FormData(form))); }
    catch (ex) { if (error) { error.textContent = message(ex); error.hidden = false; } else notify(message(ex), true); }
    finally { button.disabled = false; }
  }
  const routeName = (r) => `${r.origin?.name || r.origin} → ${r.destination?.name || r.destination}`;
  function optionLabel(resource, item) {
    if (resource === 'routes') return `#${item.id} · ${routeName(item)} (${labels[item.status] || item.status})`;
    if (resource === 'vehicles') return `${item.licensePlate} · ${item.vehicleType} · ${item.seatCapacity} ghế (${labels[item.status] || item.status})`;
    return `${item.name}${item.province ? ' · ' + item.province : ''}${item.status ? ' (' + (labels[item.status] || item.status) + ')' : ''}`;
  }
  function options(source, current = '', blank = 'Tất cả') {
    const values = Array.isArray(source) ? source.map((v) => ({ value: v, label: labels[v] || outcomes[v] || v }))
      : (references[source] || []).map((item) => ({ value: item.id, label: optionLabel(source, item) }));
    return `<option value="">${esc(blank)}</option>` + values.map((item) => `<option value="${esc(item.value)}" ${String(item.value) === String(current) ? 'selected' : ''}>${esc(item.label)}</option>`).join('');
  }
  async function loadReferences() {
    const names = ['locations', 'operators', 'routes', 'vehicles'];
    const data = await Promise.all(names.map((name) => api('/admin/' + name)));
    references = Object.fromEntries(names.map((name, i) => [name, data[i]]));
  }
  function filterField(name, label, source, type = 'text') {
    return `<label>${esc(label)}${source ? `<select name="${name}">${options(source, filters[name])}</select>` : `<input name="${name}" type="${type}" ${type === 'number' ? 'min="1" step="1"' : 'maxlength="100"'} value="${esc(filters[name] || '')}">`}</label>`;
  }
  function renderFilters() {
    let fields = '';
    $('#admin-filters').classList.toggle('audit-filters', view === AUDIT);
    if (view === AUDIT) {
      fields = filterField('from', 'Từ lúc', null, 'datetime-local')
        + filterField('to', 'Đến trước', null, 'datetime-local')
        + filterField('action', 'Hành động')
        + filterField('outcome', 'Kết quả', Object.keys(outcomes))
        + '<p class="hint">Giờ Việt Nam (UTC+7). Có thể để trống một hoặc cả hai mốc thời gian.</p>'
        + '<details><summary>Bộ lọc nâng cao</summary><div>'
        + filterField('actorId', 'ID người thực hiện', null, 'number')
        + filterField('subjectType', 'Loại đối tượng')
        + filterField('subjectId', 'ID đối tượng')
        + filterField('requestId', 'Mã yêu cầu')
        + '</div></details>';
    }
    if (['locations', 'operators', 'vehicles'].includes(view)) fields += filterField('q', 'Tìm theo tên / thông tin');
    if (view === 'vehicles') fields += filterField('operatorId', 'Nhà xe', 'operators');
    if (view === 'routes') fields += filterField('originId', 'Điểm đi', 'locations') + filterField('destinationId', 'Điểm đến', 'locations');
    if (view === 'trips') fields += filterField('routeId', 'Tuyến đường', 'routes') + filterField('departureDate', 'Ngày khởi hành (VN)', null, 'date');
    if (view === 'bookings') fields += filterField('userId', 'User ID', null, 'number') + filterField('tripId', 'Trip ID', null, 'number');
    const statuses = view === 'bookings' ? BOOKING : view === 'trips' ? TRIP : resources[view]?.statuses;
    if (statuses) fields += filterField('status', 'Trạng thái', statuses);
    $('#admin-filters').innerHTML = fields + '<button class="primary">Áp dụng</button><button type="button" id="admin-filter-reset" class="ghost">Xóa bộ lọc</button>';
    if (view === AUDIT) $('#admin-filters').elements.action.placeholder = 'Ví dụ auth.login';
  }
  const cell = (value) => esc(value ?? '—');
  const rowKey = (row) => String(row.eventId ?? row.id);
  const auditSubject = (row) => [row.subjectType, row.subjectId].filter(Boolean).join(' · ') || '—';
  function tableData(resource, row) {
    switch (resource) {
      case AUDIT: return [
        cell(auditClock.format(new Date(row.occurredAt))), cell(row.action),
        `<span class="chip ${outcomeStyles[row.outcome] || ''}">${cell(outcomes[row.outcome] || row.outcome)}</span>`,
        cell(row.actorId), cell(auditSubject(row)),
      ];
      case 'locations': return [cell(row.id), cell(row.name), cell(row.province), cell(row.address)];
      case 'operators': return [cell(row.id), cell(row.name), cell(row.email), cell(row.phone), cell(row.address), badge(row.status)];
      case 'routes': return [cell(row.id), cell(row.origin?.name), cell(row.destination?.name), cell(row.estimatedDurationMinutes + ' phút'), badge(row.status)];
      case 'vehicles': return [cell(row.id), cell(row.licensePlate), cell(row.operator?.name), cell(row.vehicleType), cell(row.seatCapacity), badge(row.status)];
      case 'trips': return [cell(row.id), cell(row.origin + ' → ' + row.destination), cell(vietnamTime(row.departureTime)), cell(vietnamTime(row.arrivalTime)), cell(row.operatorName), cell(money(row.price)), cell(`${row.availableSeats} / ${row.vehicle?.seatCapacity ?? '—'}`), badge(row.status)];
      case 'bookings': return [cell(row.id), cell(row.bookingCode), cell(row.tripId), cell(row.passengerName), cell(row.quantity), cell(money(row.totalAmount)), badge(row.status), cell(vietnamTime(row.holdExpiresAt))];
      default: return [];
    }
  }
  function renderTable(items) {
    rows = new Map(items.map((row) => [rowKey(row), row]));
    const headings = {
      [AUDIT]: ['Thời gian · VN', 'Hành động', 'Kết quả', 'ID người thực hiện', 'Đối tượng'],
      locations: ['ID', 'Tên địa điểm', 'Tỉnh / Thành phố', 'Địa chỉ'],
      operators: ['ID', 'Nhà xe', 'Email', 'Điện thoại', 'Địa chỉ', 'Trạng thái'],
      routes: ['ID', 'Điểm đi', 'Điểm đến', 'Thời gian', 'Trạng thái'],
      vehicles: ['ID', 'Biển số', 'Nhà xe', 'Loại xe', 'Sức chứa', 'Trạng thái'],
      trips: ['ID', 'Hành trình', 'Khởi hành · VN', 'Đến nơi · VN', 'Nhà xe', 'Giá vé', 'Ghế trống / Sức chứa', 'Trạng thái'],
      bookings: ['ID', 'Mã đặt vé', 'Trip ID', 'Hành khách', 'Số ghế', 'Tổng tiền', 'Trạng thái', 'Hạn giữ chỗ · VN'],
    };
    $('#admin-table thead').innerHTML = '<tr>' + [...headings[view], 'Thao tác'].map((h) => `<th scope="col">${esc(h)}</th>`).join('') + '</tr>';
    $('#admin-table tbody').innerHTML = items.map((row) => {
      let actions = '';
      const action = (name, label) => `<button type="button" class="ghost" data-action="${name}" data-id="${esc(rowKey(row))}">${label}</button>`;
      if (view === AUDIT) actions = action('audit-detail', 'Chi tiết');
      if (resources[view].fields && (view !== 'trips' || row.status === 'SCHEDULED')) actions += action('edit', 'Chỉnh sửa');
      if (view === 'trips' && row.status === 'SCHEDULED') actions += action('cancel-trip', 'Hủy chuyến');
      if (view === 'bookings') {
        actions += action('detail', 'Chi tiết');
        if (['HELD', 'CONFIRMED'].includes(row.status)) actions += action('cancel-booking', 'Hủy vé');
        if (row.status === 'REFUND_PENDING') actions += action('refund', 'Ghi nhận hoàn tiền');
      }
      return '<tr>' + tableData(view, row).map((value, i) => `<td data-label="${esc(headings[view][i])}">${value}</td>`).join('') + `<td><div class="admin-row-actions">${actions || '—'}</div></td></tr>`;
    }).join('');
    $('#admin-empty').hidden = items.length !== 0;
  }
  function renderPager(result) {
    const el = $('#admin-pager'); el.hidden = result.totalPages <= 1;
    let previous = -1;
    const numbers = pageNumbers(result.page, result.totalPages).map((n) => {
      const gap = n > previous + 1 ? '<span aria-hidden="true">…</span>' : ''; previous = n;
      return gap + `<button type="button" class="ghost" data-page="${n}" ${n === result.page ? 'aria-current="page"' : ''}>${n + 1}</button>`;
    }).join('');
    el.innerHTML = `<button type="button" class="ghost" data-page="${result.page - 1}" ${result.page === 0 ? 'disabled' : ''}>‹ Trước</button>${numbers}<button type="button" class="ghost" data-page="${result.page + 1}" ${result.page + 1 >= result.totalPages ? 'disabled' : ''}>Sau ›</button>`;
  }
  async function loadData() {
    const request = ++generation, resource = view;
    status('Đang tải dữ liệu…'); $('#admin-data').setAttribute('aria-busy', 'true');
    $('#admin-table tbody').innerHTML = ''; $('#admin-empty').hidden = true; $('#admin-pager').hidden = true;
    $('#data-count').textContent = '';
    try {
      const query = new URLSearchParams(filters);
      if (resource === AUDIT) {
        for (const key of ['from', 'to']) {
          // datetime-local has no offset. Always interpret the field in Vietnam, even when travelling.
          if (filters[key]) query.set(key, new Date(filters[key] + '+07:00').toISOString());
        }
      }
      const paged = resources[resource].paged;
      if (paged) { query.set('page', page); query.set('size', 20); }
      const path = '/admin/' + resource + '?' + query;
      const result = paged ? await apiPage(path) : { items: await api(path) };
      if (request !== generation) return;
      if (paged && page > 0 && page >= result.totalPages) { page = Math.max(0, result.totalPages - 1); return loadData(); }
      renderTable(result.items);
      if (paged) renderPager(result);
      const unit = resource === AUDIT ? 'sự kiện' : resource === 'trips' ? 'chuyến xe' : 'đặt vé';
      $('#data-count').textContent = paged ? `${result.total} ${unit} · Trang ${result.page + 1}/${Math.max(1, result.totalPages)}` : `${result.items.length} bản ghi phù hợp · Danh sách theo bộ lọc API`;
      status();
    } catch (error) { if (request === generation) status(message(error), true); }
    finally { if (request === generation) $('#admin-data').removeAttribute('aria-busy'); }
  }
  async function overview() {
    const request = ++generation; status('Đang tải tổng quan…');
    $('#overview-cards').innerHTML = ''; $('#overview-trips').innerHTML = ''; $('#overview-bookings').innerHTML = '';
    try {
      const { catalogue, trips, bookings } = await api('/admin/dashboard/summary');
      if (request !== generation) return;
      const tripCount = Object.values(trips).reduce((total, count) => total + count, 0);
      const cards = [['Địa điểm', catalogue.locations], ['Nhà xe', catalogue.operators], ['Tuyến đường', catalogue.routes],
        ['Phương tiện', catalogue.vehicles], ['Chuyến xe', tripCount], ['Chờ hoàn tiền', bookings.REFUND_PENDING]];
      $('#overview-cards').innerHTML = cards.map(([name, total]) => `<article class="admin-card"><span>${esc(name)}</span><strong>${total.toLocaleString('vi-VN')}</strong></article>`).join('');
      const metric = (state, total) => `<div class="admin-metric">${badge(state)}<strong>${total.toLocaleString('vi-VN')}</strong></div>`;
      $('#overview-trips').innerHTML = TRIP.map((s) => metric(s, trips[s])).join('');
      $('#overview-bookings').innerHTML = BOOKING.map((s) => metric(s, bookings[s])).join('');
      status('Đã cập nhật từ Backend · ' + new Date().toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' }) + ' (giờ Việt Nam)');
    } catch (error) { if (request === generation) status(message(error), true); }
  }
  async function navigate() {
    const canManage = me?.twoFactorEnabled === true;
    const next = canManage ? window.location.hash.slice(1) || 'overview' : 'account';
    document.querySelectorAll('[data-admin-view]').forEach((link) => {
      link.hidden = !canManage && link.dataset.adminView !== 'account';
    });
    view = resources[next] || ['overview', 'account'].includes(next) ? next : 'overview';
    generation++; page = 0; filters = {};
    for (const dialog of document.querySelectorAll('dialog[open]')) dialog.close();
    $('#admin-sidebar').classList.remove('open'); $('#admin-menu').setAttribute('aria-expanded', 'false');
    document.querySelectorAll('[data-admin-view]').forEach((a) => { if (a.dataset.adminView === view) a.setAttribute('aria-current', 'page'); else a.removeAttribute('aria-current'); });
    $('#admin-title').textContent = view === 'overview' ? 'Tổng quan' : view === 'account' ? 'Tài khoản & bảo mật' : resources[view].title;
    $('#admin-overview').hidden = view !== 'overview'; $('#admin-account').hidden = view !== 'account'; $('#admin-data').hidden = !resources[view];
    status();
    if (view === 'overview') return overview();
    if (view === 'account') return loadAccount();
    $('#data-title').textContent = view === AUDIT ? 'Tra cứu sự kiện' : resources[view].title;
    $('#table-caption').textContent = resources[view].title;
    $('#admin-create').hidden = !resources[view].fields;
    $('#booking-lookup').hidden = view !== 'bookings';
    $('#audit-refresh').hidden = view !== AUDIT;
    $('#admin-table').classList.toggle('audit-table', view === AUDIT);
    $('#admin-empty').textContent = view === AUDIT ? 'Không tìm thấy sự kiện. Hãy thử khoảng thời gian khác hoặc xóa bộ lọc.' : 'Không có dữ liệu phù hợp. Hãy thay đổi bộ lọc hoặc thêm bản ghi mới.';
    $('#admin-table thead').innerHTML = '';
    const request = generation;
    $('#admin-filters').hidden = true;
    status('Đang tải dữ liệu…');
    $('#admin-table tbody').innerHTML = '';
    $('#data-count').textContent = '';
    try {
      if (view !== AUDIT) await loadReferences();
      if (request !== generation) return;
      renderFilters(); $('#admin-filters').hidden = false; await loadData();
    }
    catch (error) { if (request === generation) status(message(error), true); }
  }
  async function openEdit(row = null) {
    const resource = view;
    try { await loadReferences(); } catch (error) { notify(message(error), true); return; }
    if (view !== resource) return;
    editing = { resource, id: row?.id };
    const config = resources[resource], fields = [...config.fields];
    if (row && config.statuses) fields.push({ name: 'status', label: 'Trạng thái', type: 'select', choices: config.statuses });
    $('#admin-edit-title').textContent = `${row ? 'Chỉnh sửa' : 'Thêm mới'} · ${config.title}`;
    $('#admin-edit-note').textContent = resource === 'trips' ? 'Thời gian nhập là giờ Việt Nam (UTC+07:00). Chuyến có vé sẽ bị hạn chế thay đổi lịch trình; hệ thống kiểm tra xe trùng lịch.' : 'Các ràng buộc dữ liệu được kiểm tra tại Backend. Không có thao tác xóa danh mục.';
    $('#admin-edit-fields').innerHTML = fields.map((field) => {
      let value = row?.[field.name] ?? '';
      if (field.name === 'originId') value = row?.origin?.id ?? '';
      if (field.name === 'destinationId') value = row?.destination?.id ?? '';
      if (field.name === 'operatorId') value = row?.operator?.id ?? '';
      const input = field.type === 'select' ? `<select name="${field.name}" required>${options(field.choices || field.source, value, 'Chọn…')}</select>` : `<input name="${field.name}" type="${field.type}" value="${esc(value)}" required ${['min', 'max', 'step', 'maxLength'].filter((key) => field[key] !== undefined).map((key) => `${key.toLowerCase()}="${field[key]}"`).join(' ')}>`;
      return `<label>${esc(field.label)}${input}</label>`;
    }).join('');
    $('#admin-edit-form .form-error').hidden = true; $('#admin-edit-form button.primary').disabled = false;
    $('#admin-edit-dialog').showModal();
  }
  $('#admin-edit-form').addEventListener('submit', (event) => {
    event.preventDefault(); const context = editing;
    void submit(event.currentTarget, async (data) => {
      for (const field of resources[context.resource].fields) if (field.type === 'number' || field.source) data[field.name] = Number(data[field.name]);
      if (context.resource === 'routes' && data.originId === data.destinationId) throw new Error('Điểm đi và điểm đến phải khác nhau.');
      if (context.resource === 'trips' && data.arrivalTime <= data.departureTime) throw new Error('Thời gian đến phải sau thời gian khởi hành.');
      await api('/admin/' + context.resource + (context.id ? '/' + context.id : ''), { method: context.id ? 'PUT' : 'POST', body: data });
      $('#admin-edit-dialog').close(); notify('Đã lưu dữ liệu.');
      if (view === context.resource) await loadData();
    });
  });
  $('#admin-create').addEventListener('click', () => { void openEdit(); });
  $('#audit-refresh').addEventListener('click', () => { page = 0; void loadData(); });
  $('#admin-filters').addEventListener('input', () => {
    if (view === AUDIT) $('#admin-filters').elements.to.setCustomValidity('');
  });
  $('#admin-filters').addEventListener('submit', (event) => {
    event.preventDefault();
    const form = event.currentTarget;
    if (view === AUDIT) {
      const { from, to } = form.elements;
      if (from.value && to.value && from.valueAsNumber >= to.valueAsNumber) {
        to.setCustomValidity('Thời gian kết thúc phải sau thời gian bắt đầu.');
        to.reportValidity();
        return;
      }
    }
    filters = Object.fromEntries([...new FormData(form)].filter(([, value]) => value !== ''));
    page = 0; void loadData();
  });
  $('#admin-filters').addEventListener('click', (event) => { if (event.target.closest('#admin-filter-reset')) { filters = {}; page = 0; renderFilters(); void loadData(); } });
  $('#admin-pager').addEventListener('click', (event) => { const button = event.target.closest('[data-page]'); if (button && !button.disabled) { page = Number(button.dataset.page); void loadData(); } });
  document.querySelectorAll('[data-close-dialog]').forEach((button) => button.addEventListener('click', () => button.closest('dialog').close()));
  function confirm(messageText, operation) {
    confirmAction = operation; $('#admin-confirm-message').textContent = messageText;
    $('#admin-confirm-form .form-error').hidden = true; $('#admin-confirm-form button.primary').disabled = false;
    $('#admin-confirm-dialog').showModal();
  }
  $('#admin-confirm-form').addEventListener('submit', (event) => {
    event.preventDefault(); const operation = confirmAction;
    void submit(event.currentTarget, async () => { await operation(); $('#admin-confirm-dialog').close(); notify('Đã cập nhật trạng thái.'); await loadData(); });
  });
  function showDetail(title, values, hint = '') {
    $('#admin-detail-title').textContent = title;
    $('#admin-detail').innerHTML = '<dl>' + values.map(([name, value]) => `<dt>${esc(name)}</dt><dd>${cell(value)}</dd>`).join('') + '</dl>'
      + (hint ? `<p class="hint">${esc(hint)}</p>` : '');
    $('#admin-detail-dialog').showModal();
  }
  function auditDetail(row) {
    showDetail('Chi tiết sự kiện', [
      ['Thời gian · VN', auditClock.format(new Date(row.occurredAt))], ['Hành động', row.action],
      ['Kết quả', outcomes[row.outcome] || row.outcome], ['ID người thực hiện', row.actorId],
      ['Đối tượng', auditSubject(row)], ['Lý do', row.reason], ['Mã thay đổi', row.changeRef],
      ['Mã yêu cầu', row.requestId], ['Mã sự kiện', row.eventId],
    ]);
  }
  async function detail(id) {
    const request = generation;
    try {
      const row = await api('/bookings/' + id), trip = await api('/trips/' + row.tripId);
      if (request !== generation) return;
      const values = [['ID', row.id], ['Mã đặt vé', row.bookingCode], ['Hành khách', row.passengerName], ['Điện thoại', row.passengerPhone], ['Trip ID', row.tripId], ['Hành trình', `${trip.origin} → ${trip.destination}`], ['Khởi hành · VN', vietnamTime(trip.departureTime)], ['Số ghế', row.quantity], ['Đơn giá', money(row.unitPrice)], ['Tổng tiền', money(row.totalAmount)], ['Trạng thái', labels[row.status]], ['Ngày tạo · VN', vietnamTime(row.bookedAt)], ['Hạn giữ chỗ · VN', vietnamTime(row.holdExpiresAt)]];
      showDetail('Chi tiết đặt vé', values, 'REFUNDED chỉ ghi nhận khoản hoàn đã thực hiện bên ngoài hệ thống; không tự chuyển tiền.');
    } catch (error) { notify(message(error), true); }
  }
  $('#booking-lookup').addEventListener('submit', (event) => { event.preventDefault(); void detail(new FormData(event.currentTarget).get('bookingId')); });
  $('#admin-table tbody').addEventListener('click', (event) => {
    const button = event.target.closest('[data-action]'); if (!button) return;
    const row = rows.get(button.dataset.id); if (!row) return;
    if (button.dataset.action === 'audit-detail') return auditDetail(row);
    if (button.dataset.action === 'edit') return void openEdit(row);
    if (button.dataset.action === 'detail') return void detail(row.id);
    if (button.dataset.action === 'cancel-trip') return confirm(`Hủy chuyến #${row.id}? Holds sẽ được hủy; vé đã xác nhận chuyển sang chờ hoàn tiền và được gửi thông báo.`, () => api('/admin/trips/' + row.id, { method: 'DELETE' }));
    if (button.dataset.action === 'cancel-booking') return confirm(`Hủy đặt vé ${row.bookingCode}? Backend sẽ kiểm tra trạng thái và điều kiện hoàn ghế.`, () => api('/bookings/' + row.id, { method: 'DELETE' }));
    if (button.dataset.action === 'refund') return confirm(`Bạn đã hoàn ${money(row.totalAmount)} cho khách của vé ${row.bookingCode} bên ngoài hệ thống? Thao tác này chỉ ghi nhận, không chuyển tiền.`, () => api('/admin/bookings/' + row.id + '/refund', { method: 'POST' }));
  });
  async function loadAccount() {
    const request = ++generation; status('Đang tải tài khoản…');
    try {
      const [profile, totp] = await Promise.all([api('/users/me'), api('/auth/2fa')]);
      if (request !== generation) return;
      for (const name of ['email', 'fullName', 'phone']) $('#admin-profile-form').elements.namedItem(name).value = profile[name] ?? '';
      me = { ...me, ...profile }; $('#admin-who').textContent = me.fullName;
      $('#totp-status').textContent = totp.setupPending
        ? 'Đang chờ xác nhận mã từ thiết bị mới.'
        : totp.enabled ? '2FA đang bật' : 'Cần bật 2FA và đăng nhập lại để sử dụng quyền quản trị.';
      $('#totp-current').hidden = !totp.enabled;
      $('#totp-current-code').required = totp.enabled;
      $('#totp-current-code').disabled = !totp.enabled;
      $('#totp-setup-code-field').hidden = totp.enabled;
      $('#totp-setup-code').required = !totp.enabled;
      $('#totp-setup-code').disabled = totp.enabled;
      $('#totp-setup').textContent = totp.enabled ? 'Thay thiết bị xác thực' : 'Thiết lập 2FA';
      $('#totp-enable-form').hidden = !totp.setupPending;
      status();
    } catch (error) { if (request === generation) status(message(error), true); }
  }
  $('#admin-profile-form').addEventListener('submit', (event) => { event.preventDefault(); void submit(event.currentTarget, async (data) => { me = { ...me, ...await api('/users/me', { method: 'PUT', body: data }) }; $('#admin-who').textContent = me.fullName; notify('Đã cập nhật tài khoản.'); }); });
  function updatePassword() {
    const form = $('#admin-password-form'), value = form.elements.namedItem('newPassword').value;
    for (const [name, valid] of Object.entries(passwordChecks(value))) $('#admin-password-rules [data-rule="' + name + '"]').classList.toggle('met', valid);
    form.querySelector('button.primary').disabled = !passwordValid(value);
    form.elements.namedItem('newPassword').setCustomValidity(value && !passwordValid(value) ? passwordHelp : '');
  }
  $('#admin-password-form [name="newPassword"]').addEventListener('input', updatePassword);
  $('#admin-password-form').addEventListener('submit', (event) => {
    event.preventDefault(); const form = event.currentTarget;
    if (!passwordValid(form.elements.namedItem('newPassword').value)) return updatePassword();
    void submit(form, async (data) => { await api('/users/me/password', { method: 'PUT', body: data }); client.setSession(null); window.location.replace('/?login=1'); });
  });
  document.querySelectorAll('[data-toggle-password]').forEach((button) => button.addEventListener('click', () => {
    const input = button.previousElementSibling, selection = [input.selectionStart, input.selectionEnd, input.selectionDirection];
    const reveal = input.type === 'password'; input.type = reveal ? 'text' : 'password'; button.textContent = reveal ? 'Ẩn' : 'Hiện';
    button.setAttribute('aria-label', reveal ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'); button.setAttribute('aria-pressed', reveal); input.focus(); input.setSelectionRange(...selection);
  }));
  function clearSecret() {
    $('#totp-secret').hidden = true;
    $('#totp-secret-value').value = '';
    $('#totp-uri').value = '';
    $('#totp-setup-form').reset();
    $('#totp-enable-form').reset();
  }

  $('#totp-setup-form').addEventListener('submit', (event) => {
    event.preventDefault();
    const form = event.currentTarget;
    const request = generation;
    void submit(form, async (data) => {
      let setup;
      try { setup = await api('/auth/2fa/setup', { method: 'POST', body: data }); }
      catch (error) {
        if (error.code !== 'INVALID_VERIFICATION_CODE' || !data.setupCode) throw error;
        throw new Error('Mã thiết lập không đúng hoặc đã hết hạn. Liên hệ người vận hành để được cấp lại.');
      }
      form.reset();
      if (request !== generation || view !== 'account') return;
      $('#totp-secret-value').value = setup.secret;
      $('#totp-uri').value = setup.otpauthUri;
      $('#totp-secret').hidden = false;
      $('#totp-enable-form').hidden = false;
      $('#totp-status').textContent = 'Đang chờ xác nhận mã từ thiết bị mới.';
      $('#totp-enable-form [name="code"]').focus();
    });
  });

  $('#totp-enable-form').addEventListener('submit', (event) => {
    event.preventDefault();
    void submit(event.currentTarget, async (data) => {
      await api('/auth/2fa/enable', { method: 'POST', body: data });
      clearSecret();
      client.setSession(null);
      window.location.replace('/?login=1&totp=enabled');
    });
  });
  $('#admin-menu').addEventListener('click', () => { const open = $('#admin-sidebar').classList.toggle('open'); $('#admin-menu').setAttribute('aria-expanded', open); });
  $('#overview-refresh').addEventListener('click', () => { void overview(); });
  $('#admin-logout').addEventListener('click', async () => {
    clearSecret();
    try { await client.logout(); window.location.replace('/?login=1'); }
    catch { notify('Không thể đăng xuất. Vui lòng thử lại.', true); }
  });
  client.onExpired = () => { clearSecret(); window.location.replace('/?login=1'); };
  window.addEventListener('hashchange', () => { clearSecret(); if (me?.role === 'ADMIN') void navigate(); });
  async function boot() {
    if (!client.session.token) { window.location.replace('/?login=1'); return; }
    try {
      me = await api('/auth/me');
      if (me.role !== 'ADMIN') { window.location.replace('/'); return; }
      $('#admin-who').textContent = me.fullName; $('#admin-gate').hidden = true; $('#admin-shell').hidden = false;
      await navigate();
    } catch (error) { $('#admin-gate').textContent = message(error); }
  }
  void boot();
})();
