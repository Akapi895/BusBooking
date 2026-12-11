# 1. Overview and Requirements — current V30

BusBooking là hệ thống đặt vé xe khách dùng Java 21/Spring Boot, PostgreSQL và static HTML/CSS/JavaScript. Current runtime chỉ có **ADMIN** và **USER**. Guest là trạng thái chưa đăng nhập, không phải database role.

## Phạm vi và vai trò

| Actor | Chức năng |
|---|---|
| Guest | Tìm chuyến, xem địa điểm/chuyến, đăng ký USER, xác minh email, đăng nhập, quên/đặt lại mật khẩu |
| USER | Hồ sơ cá nhân, đổi mật khẩu, giữ ghế, xác nhận/hủy booking theo điều kiện, xem Vé của tôi |
| ADMIN | Dashboard, Locations, Operators, Routes, Vehicles, Trips, Bookings/refund; hồ sơ, mật khẩu và TOTP của chính mình |

Public registration luôn tạo USER và từ chối privileged/unknown fields. ADMIN không có API cấp/hạ quyền cho người khác. ADMIN mới được operator provisioning bằng opt-in ở dev/test, không có password quản trị mặc định. Xem [Running Guide](06-running-guide.md).

## Functional requirements đã implement

- Shared login/refresh/logout; role-based navigation tới `/` hoặc `/admin.html`.
- Guest/USER truy cập thẳng Admin entry được chuyển về shared login/User UI; backend tiếp tục kiểm tra quyền trên từng request.
- Đăng ký và xác minh email OTP; anti-enumeration 202; resend cooldown và attempt limits.
- USER booking lifecycle: HELD → CONFIRMED; quá hạn → EXPIRED, hoàn ghế bằng backend job.
- X/ESC chỉ đóng modal; timer và active holds tiếp tục được theo dõi. Reload lấy lại holds từ backend.
- Idempotency-Key, atomic inventory update, transaction rollback và booking ownership checks.
- Public search và user history có pagination; Admin bookings có pagination metadata, filter user/trip/status.
- ADMIN CRUD theo API thực: Locations tạo/sửa; Operators/Routes/Vehicles tạo/sửa và supported statuses; Trips tạo/sửa/hủy.
- Hủy trip giải phóng holds, đưa confirmed bookings vào REFUND_PENDING và queue email notice.
- ADMIN ghi nhận REFUNDED sau khi đã hoàn tiền ngoài hệ thống. Không có automatic monetary refund/payment gateway.
- Admin Dashboard dùng số bản ghi/status counts từ APIs; không giả lập doanh thu.
- Shared password policy: 8–128 Unicode code points, ít nhất một A–Z và một punctuation/symbol; backend có common-password blocklist nhỏ.
- ADMIN có TOTP setup/status/enable/disable. Enrolling lại không được tắt factor đang bật; enable gắn với secret đã xác minh.

## Business rules

- Chỉ USER tạo booking và đọc user booking history; ADMIN dùng APIs quản trị.
- Seat quantity phải dương; giới hạn mặc định 10 HELD/CONFIRMED seats/user/trip.
- Confirm phải còn hạn, trip SCHEDULED và chưa khởi hành; repeated confirmation idempotent.
- User cancel trước giờ đi hơn 30 phút; admin cancel vẫn phải trước departure. Rule 30 phút hiện áp dụng cả HELD.
- Trip đã có HELD/CONFIRMED seats bị hạn chế thay đổi itinerary; đổi vehicle phải đủ capacity.
- Vehicle schedule overlap bị chặn ở application và PostgreSQL exclusion constraint.
- LocalDateTime của lịch trình là giờ Việt Nam; JWT/OTP/session timestamps dùng Instant.

## Giới hạn

Chưa có seat-number map, payment integration, account-management/role-granting UI, autoscaling, full accessibility certification hoặc capacity claim cho current HEAD. Catalogue/trip admin lists chưa có server pagination; UI hiển thị danh sách theo filter, không giả vờ có backend pages. Pending TOTP setup chưa có TTL. Refresh expiry hiện sliding. Các benchmark cũ không chứng minh hiệu năng sau V30.

Nguồn: `SecurityConfig`, `BookingService`, `TripService`, `AuthService`, `BootstrapAdminService`, `TotpService`, migrations và frontend. Baseline lịch sử giữ nguyên tại [docs-upstream](../docs-upstream/README.md).
