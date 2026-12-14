# BusBooking static frontend

Một Nginx phục vụ GUEST và USER (`/`) cùng ADMIN (`/admin.html`, alias `/admin`). Không có framework, bundler hoặc frontend runtime service thứ hai.

| File | Responsibility |
|---|---|
| index.html / app.js / style.css | Tra cứu, đăng ký và đăng nhập cho GUEST, đặt vé cho USER |
| admin.html / admin/admin.js / admin/admin.css | Guarded ADMIN Dashboard, catalogue/trips/bookings/audit/account UI |
| admin/resources.js | Form metadata theo DTO create/update |
| shared/api.js | Session, API client, refresh single-flight, errors/pagination, logout |
| shared/ui.js | Shared password/escaping/presentation utilities |
| config.js | Optional BUSBOOKING_API origin; mặc định same-origin /api |

`/auth/me` quyết định redirect sau login/reload. GUEST được chuyển tới trang đăng nhập khi mở `/admin`. USER không có quyền truy cập giao diện ADMIN. Client guard không thay backend authorization. Access token nằm trong `sessionStorage` (script đọc được); refresh token nằm trong cookie HttpOnly. Refresh và logout gửi CSRF token lấy từ `/api/auth/csrf`, các tab dùng chung Web Lock khi xoay phiên.

Dashboard ADMIN lấy catalogue/trips và paginated booking totals từ backend, không fake statistics. Catalogue/trip APIs chưa có server pagination nên UI chỉ có filters/list counts; bookings dùng X-Page/X-Page-Size/X-Total-Count/X-Total-Pages. Booking lookup/details/cancel và manual refund có confirmation/error feedback. Không có monetary payment/refund integration hoặc UI cấp ADMIN.

USER và ADMIN dùng chung API hồ sơ và mật khẩu. ADMIN chưa xác nhận 2FA chỉ thấy phần tài khoản. Thiết lập và thay thiết bị cần mật khẩu hiện tại, riêng thay thiết bị cần mã từ thiết bị cũ. Mã xác nhận có hạn 10 phút. Sau khi xác nhận, đăng nhập lại bằng mã mới. Khi mất thiết bị, liên hệ người vận hành để [khôi phục 2FA](../docs-improvement/07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration). Native password selection/show-hide được giữ.

Màn hình [Nhật ký kiểm toán](../docs-improvement/07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) ở `/admin.html#audit-logs` chỉ cho phép đọc. ADMIN có thể lọc và phân trang trên máy chủ, xem chi tiết từ dữ liệu của từng dòng. Trên điện thoại mỗi sự kiện hiển thị thành một thẻ.

Các ô `datetime-local` dùng giờ Việt Nam. Bộ lọc nhật ký gửi `from` và `to` dưới dạng UTC. Những bảng rộng có thanh cuộn ngang riêng.

**Vé của tôi** dùng một yêu cầu `GET /api/users/me/bookings` cho mỗi trang. Trường `trip` chứa thông tin tuyến, giờ khởi hành và nhà xe. Khi thiếu thông tin chuyến, giao diện hiển thị `tripId`.

Nút X và phím Escape chỉ đóng hộp thoại đặt vé. `USER` có thể mở lại vé từ thanh giữ chỗ hoặc mục **Vé của tôi**. Sau khi đăng nhập hoặc tải lại trang, giao diện gọi `GET /api/users/me/bookings?status=HELD` để khôi phục danh sách. Khi mở lại một vé, giao diện tải chi tiết vé và chuyến mới nhất.

Đồng hồ đếm ngược dùng `holdExpiresAt` và header HTTP `Date` để giảm ảnh hưởng của sai lệch giờ trên thiết bị. Giao diện hiểu mốc thời gian thiếu múi giờ theo giờ Việt Nam (UTC+7). Backend kiểm tra hạn xác nhận và trả ghế khi lượt giữ chỗ hết hạn.

## Local

Chạy root `docker compose up -d --build`, mở http://127.0.0.1:5173/. Người vận hành cấp quyền ADMIN bằng [script quản trị](../docs-improvement/07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration); riêng profile `dev` có sẵn `admin@busbooking.local` trong dữ liệu seed. Xem [Triển khai cục bộ](../docs-improvement/07-deployment-and-operations.md#73-local-deployment). Backend thay code cần rebuild/recreate image; static files bind mount hiện có được tái sử dụng.

## Verification

```sh
node --test frontend/app.test.cjs
npm install --prefix /tmp/busbooking-browser --no-save playwright@1.65.2
/tmp/busbooking-browser/node_modules/.bin/playwright install chromium
PLAYWRIGHT_MODULE=/tmp/busbooking-browser/node_modules/playwright node --test frontend/browser.test.cjs frontend/admin.browser.test.cjs
```

Optional CHROME_PATH chỉ định Chrome executable. Browser suites dùng isolated API fixtures. `local.e2e.cjs` dùng backend thật, cần explicit BB_E2E_DISPOSABLE=1, localhost URL, Mailpit và thông tin đăng nhập của ADMIN đã xác minh email trong database disposable không nạp dữ liệu demo (test tìm chuyến vừa tạo ở trang đầu); không chạy vào development database. Dùng ADMIN chưa bật 2FA để kiểm tra cả bước thiết lập, hoặc đặt `BB_E2E_ADMIN_TOTP_SECRET` cho ADMIN đã bật. Xem [running guide](../docs-improvement/07-deployment-and-operations.md).

CI cài Playwright riêng trong runner temporary directory, không thêm runtime dependency cho ứng dụng. Full manual accessibility/device testing và load acceptance chưa được suy ra PASS từ các suites trên.
