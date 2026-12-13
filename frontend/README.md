# BusBooking static frontend

Một Nginx phục vụ GUEST và USER (`/`) cùng ADMIN (`/admin.html`, alias `/admin`). Không có framework, bundler hoặc frontend runtime service thứ hai.

| File | Responsibility |
|---|---|
| index.html / app.js / style.css | Tra cứu, đăng ký và đăng nhập cho GUEST; đặt vé và màn hình "Thử tải" cho USER |
| admin.html / admin/admin.js / admin/admin.css | Guarded ADMIN Dashboard, catalogue/trips/bookings/account UI |
| admin/resources.js | Form metadata theo DTO create/update |
| shared/api.js | Session, API client, refresh single-flight, errors/pagination, logout |
| shared/ui.js | Shared password/escaping/presentation utilities |
| config.js | Optional BUSBOOKING_API origin; mặc định same-origin /api |

`/auth/me` quyết định redirect sau login/reload. GUEST được chuyển tới trang đăng nhập khi mở `/admin`. USER không có quyền truy cập giao diện ADMIN. Client guard không thay backend authorization. Access token nằm trong `sessionStorage` (script đọc được); refresh token nằm trong cookie HttpOnly. Refresh và logout gửi CSRF token lấy từ `/api/auth/csrf`, các tab dùng chung Web Lock khi xoay phiên.

Dashboard ADMIN lấy catalogue/trips và paginated booking totals từ backend, không fake statistics. Catalogue/trip APIs chưa có server pagination nên UI chỉ có filters/list counts; bookings dùng X-Page/X-Page-Size/X-Total-Count/X-Total-Pages. Booking lookup/details/cancel và manual refund có confirmation/error feedback. Không có monetary payment/refund integration hoặc UI cấp ADMIN.

USER và ADMIN dùng chung API hồ sơ và mật khẩu. ADMIN chưa xác nhận 2FA chỉ thấy phần tài khoản. Thiết lập và thay thiết bị cần mật khẩu hiện tại, riêng thay thiết bị cần mã từ thiết bị cũ. Mã xác nhận có hạn 10 phút. Sau khi xác nhận, đăng nhập lại bằng mã mới. Khi mất thiết bị, sử dụng quy trình khôi phục của người vận hành trong Running Guide. Native password selection/show-hide được giữ.

Datetime-local inputs là giờ Việt Nam, không convert sang browser timezone. Sidebar/table/dialog responsive; table có horizontal scroll bên trong, không làm tràn document.

Nút X và Escape chỉ đóng dialog đặt vé, không hủy giữ chỗ. Chỗ đang giữ hiển thị ở thanh giữ chỗ và mở lại được từ đó hoặc từ "Vé của tôi". Đăng nhập hoặc F5 khôi phục bằng `GET /api/users/me/bookings?status=HELD`; mở lại dùng `GET /api/bookings/{id}`. Đồng hồ đếm ngược đọc `holdExpiresAt` theo giờ Việt Nam và dùng header HTTP `Date` để tránh lệch đồng hồ máy khách; backend luôn quyết định giữ chỗ còn xác nhận được hay không, và chỉ job hết hạn của backend trả ghế khi hold hết hạn.

## Local

Chạy root `docker compose up -d --build`, mở http://127.0.0.1:5173/. ADMIN được cấp ngoài ứng dụng bằng SQL; riêng profile `dev` có sẵn `admin@busbooking.local` trong dữ liệu seed. Xem [Running Guide](../docs-improvement/06-running-guide.md). Backend thay code cần rebuild/recreate image; static files bind mount hiện có được tái sử dụng.

## Verification

```sh
node --test frontend/app.test.cjs
npm install --prefix /tmp/busbooking-browser --no-save playwright@1.65.2
/tmp/busbooking-browser/node_modules/.bin/playwright install chromium
PLAYWRIGHT_MODULE=/tmp/busbooking-browser/node_modules/playwright node --test frontend/browser.test.cjs frontend/admin.browser.test.cjs
```

Optional CHROME_PATH chỉ định Chrome executable. Browser suites dùng isolated API fixtures. `local.e2e.cjs` dùng backend thật, cần explicit BB_E2E_DISPOSABLE=1, localhost URL, Mailpit và thông tin đăng nhập của ADMIN đã xác minh email trong database disposable không nạp dữ liệu demo (test tìm chuyến vừa tạo ở trang đầu); không chạy vào development database. Dùng ADMIN chưa bật 2FA để kiểm tra cả bước thiết lập, hoặc đặt `BB_E2E_ADMIN_TOTP_SECRET` cho ADMIN đã bật. Xem [running guide](../docs-improvement/06-running-guide.md).

CI cài Playwright riêng trong runner temporary directory, không thêm runtime dependency cho ứng dụng. Full manual accessibility/device testing và load acceptance chưa được suy ra PASS từ các suites trên.