(() => {
  'use strict';
  const esc = (value) => String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
  const money = (value) => Number(value).toLocaleString('vi-VN') + ' ₫';
  // Common passwords are rejected by the server; the client checks length only.
  const passwordChecks = (value = '') => ({ length: [...value].length >= 12 && [...value].length <= 128 });
  const passwordValid = (value) => Object.values(passwordChecks(value)).every(Boolean);
  const passwordHelp = 'Mật khẩu cần 12–128 ký tự và không được là mật khẩu phổ biến.';
  // Backend LocalDateTime is already Vietnam wall time: do not reinterpret it in the browser zone.
  const vietnamTime = (value) => value ? value.slice(0, 16).replace('T', ' ') : '—';
  const pageNumbers = (page, total) => [...new Set([0, page - 1, page, page + 1, total - 1].filter((n) => n >= 0 && n < total))].sort((a, b) => a - b);
  window.BusBookingUI = { esc, money, passwordChecks, passwordValid, passwordHelp, vietnamTime, pageNumbers };
})();
