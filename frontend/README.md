# Giao diện web tĩnh BusBooking (Static Frontend)

Nginx phục vụ giao diện cho `GUEST` và `USER` tại `/`, cho `ADMIN` tại `/admin.html` hoặc `/admin`. Giao diện dùng HTML, CSS và JavaScript thuần, được phục vụ trực tiếp dưới dạng tệp tĩnh.

| Tệp | Trách nhiệm |
|---|---|
| `index.html`, `app.js`, `style.css` | Tra cứu, đăng ký và đăng nhập cho `GUEST`, đặt vé cho `USER` |
| `admin.html`, `admin/admin.js`, `admin/admin.css` | Giao diện `ADMIN` cho danh mục, chuyến xe, vé, nhật ký kiểm toán và tài khoản |
| `admin/resources.js` | Cấu hình biểu mẫu theo DTO tạo và cập nhật |
| `shared/api.js` | Quản lý phiên, gọi API, gộp yêu cầu làm mới phiên (single-flight), xử lý lỗi, phân trang và đăng xuất |
| `shared/ui.js` | Tiện ích giao diện, xử lý mật khẩu và thoát ký tự |
| `config.js` | `BUSBOOKING_API` tùy chọn. Mặc định gọi `/api` cùng nguồn (same-origin) |

Giao diện dùng `/auth/me` để chọn trang đích sau khi đăng nhập hoặc tải lại trang. Khi mở `/admin`, `GUEST` được chuyển đến trang đăng nhập, còn `USER` bị từ chối truy cập. Backend kiểm tra quyền khi nhận yêu cầu API. Mã truy cập (access token) nằm trong `sessionStorage` và script có thể đọc được. Mã làm mới (refresh token) nằm trong cookie HttpOnly. Khi làm mới phiên hoặc đăng xuất, giao diện gửi mã CSRF lấy từ `/api/auth/csrf`. Các tab dùng chung Web Lock khi xoay mã làm mới.

Bảng điều khiển `ADMIN` lấy danh mục, chuyến và tổng số vé từ backend. Danh sách danh mục và chuyến được lọc, đếm ở giao diện. Danh sách vé dùng thông tin phân trang từ `X-Page`, `X-Page-Size`, `X-Total-Count` và `X-Total-Pages`. Giao diện hỗ trợ tra cứu, xem chi tiết, hủy vé và ghi nhận hoàn tiền thủ công, kèm thông báo xác nhận hoặc lỗi. Thu tiền, chuyển tiền hoàn và cấp quyền `ADMIN` được xử lý ngoài giao diện.

`USER` và `ADMIN` dùng chung API hồ sơ và mật khẩu. `ADMIN` chưa xác nhận 2FA chỉ thấy phần tài khoản. Thiết lập và thay thiết bị cần mật khẩu hiện tại. Thay thiết bị còn cần mã từ thiết bị cũ. Mã xác nhận có hạn 10 phút. Sau khi xác nhận, đăng nhập lại bằng mã mới. Khi mất thiết bị, liên hệ người vận hành để [khôi phục 2FA](../docs/07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration). Trường mật khẩu giữ hành vi chọn văn bản và hiện hoặc ẩn mật khẩu của trình duyệt.

Màn hình [Nhật ký kiểm toán](../docs/07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) ở `/admin.html#audit-logs` chỉ cho phép đọc. ADMIN có thể lọc và phân trang trên máy chủ, xem chi tiết từ dữ liệu của từng dòng. Trên điện thoại mỗi sự kiện hiển thị thành một thẻ.

Các ô `datetime-local` dùng giờ Việt Nam. Bộ lọc nhật ký gửi `from` và `to` dưới dạng UTC. Những bảng rộng có thanh cuộn ngang riêng.

**Vé của tôi** dùng một yêu cầu `GET /api/users/me/bookings` cho mỗi trang. Trường `trip` chứa thông tin tuyến, giờ khởi hành và nhà xe. Khi thiếu thông tin chuyến, giao diện hiển thị `tripId`.

Nút X và phím Escape chỉ đóng hộp thoại đặt vé. `USER` có thể mở lại vé từ thanh giữ chỗ hoặc mục **Vé của tôi**. Sau khi đăng nhập hoặc tải lại trang, giao diện gọi `GET /api/users/me/bookings?status=HELD` để khôi phục danh sách. Khi mở lại một vé, giao diện tải chi tiết vé và chuyến mới nhất.

Đồng hồ đếm ngược dùng `holdExpiresAt` và header HTTP `Date` để giảm ảnh hưởng của sai lệch giờ trên thiết bị. Giao diện hiểu mốc thời gian thiếu múi giờ theo giờ Việt Nam (UTC+7). Backend kiểm tra hạn xác nhận và trả ghế khi lượt giữ chỗ hết hạn.

## Chạy cục bộ

Chạy `docker compose up -d --build` từ thư mục gốc rồi mở [giao diện cục bộ](http://127.0.0.1:5173/). Người vận hành cấp quyền `ADMIN` bằng [script quản trị](../docs/07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration). Profile `dev` nạp sẵn tài khoản mẫu `admin@busbooking.local`. Khi thay đổi mã backend, cần build lại image và tạo lại container. Nginx đọc các tệp tĩnh từ thư mục gắn trực tiếp (bind mount). Xem [Triển khai cục bộ](../docs/07-deployment-and-operations.md#73-triển-khai-cục-bộ-local-deployment).

## Kiểm thử

```sh
node --test frontend/app.test.cjs
npm install --prefix /tmp/busbooking-browser --no-save playwright@1.65.2
/tmp/busbooking-browser/node_modules/.bin/playwright install chromium
PLAYWRIGHT_MODULE=/tmp/busbooking-browser/node_modules/playwright node --test frontend/browser.test.cjs frontend/admin.browser.test.cjs
```

Biến tùy chọn `CHROME_PATH` chỉ định tệp thực thi Chrome. Các bài kiểm thử trình duyệt dùng dữ liệu API giả lập riêng. `local.e2e.cjs` chạy với backend trên localhost, Mailpit, `BB_E2E_DISPOSABLE=1` và tài khoản `ADMIN` đã xác minh email. Dùng cơ sở dữ liệu thử nghiệm có thể xóa, chưa nạp dữ liệu mẫu để bài kiểm thử tìm được chuyến vừa tạo ở trang đầu. Dùng tài khoản chưa bật 2FA để kiểm tra bước thiết lập, hoặc đặt `BB_E2E_ADMIN_TOTP_SECRET` cho tài khoản đã bật. Xem [hướng dẫn triển khai](../docs/07-deployment-and-operations.md).

CI cài Playwright trong thư mục tạm của runner. Nghiệm thu tải, khả năng tiếp cận và khả năng tương thích thiết bị cần bằng chứng kiểm thử riêng.
