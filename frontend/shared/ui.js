(() => {
  'use strict';
  const esc = (value) => String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
  const money = (value) => Number(value).toLocaleString('vi-VN') + ' ₫';
  const passwordChecks = (value = '') => ({ length: [...value].length >= 8 && [...value].length <= 128, uppercase: /[A-Z]/.test(value), special: /[\p{P}\p{S}]/u.test(value) });
  const passwordValid = (value) => Object.values(passwordChecks(value)).every(Boolean);
  const passwordHelp = 'Mật khẩu cần 8–128 ký tự, ít nhất 1 chữ hoa (A–Z) và 1 ký tự đặc biệt (ví dụ !@#$%^&*).';
  // Backend LocalDateTime is already Vietnam wall time: do not reinterpret it in the browser zone.
  const vietnamTime = (value) => value ? value.slice(0, 16).replace('T', ' ') : '—';
  const pageNumbers = (page, total) => [...new Set([0, page - 1, page, page + 1, total - 1].filter((n) => n >= 0 && n < total))].sort((a, b) => a - b);
  window.BusBookingUI = { esc, money, passwordChecks, passwordValid, passwordHelp, vietnamTime, pageNumbers };
})();
