# 4. Truy vết yêu cầu đến dữ liệu

Các mã FR và BR tham chiếu [yêu cầu hệ thống](../../01-overview-and-requirements.md). Quyền gọi API được kiểm tra ở lớp bảo mật và nghiệp vụ. Ràng buộc DB vẫn bảo vệ dữ liệu khi nhiều giao dịch cùng ghi.

| Yêu cầu | Dữ liệu và cơ chế | Cách đối chiếu |
|---|---|---|
| FR-01–FR-04, BR-01–BR-03 | `GUEST` đăng ký tài khoản `USER`. `users` và `email_verifications` lưu trạng thái xác minh và mã băm. | Đăng ký, đọc OTP từ Mailpit, xác minh rồi đăng nhập. |
| FR-05–FR-09, BR-19 | `token_version` và `refresh_tokens` ràng buộc phiên với trạng thái hiện hành. | Thử dùng lại phiên sau khi đăng xuất hoặc thay mật khẩu. |
| FR-10, BR-04, BR-15 | `ADMIN` cần TOTP đã xác nhận để dùng quyền quản trị. Trigger trong V1 thu hồi phiên cũ khi thay yếu tố. | `AdminEnrollmentIntegrationTest` và `FlywaySchemaIntegrationTest`. |
| BR-15 | [`audit.audit_log`](../adr/ADR-006-audit-schema.md) ghi thay đổi cùng giao dịch nghiệp vụ và ghi riêng một số lần từ chối. Tài khoản ứng dụng tách riêng chỉ được đọc và thêm sự kiện. | [Kiểm thử giao dịch và quyền](../verification-report.md#tính-toàn-vẹn-của-nhật-ký-kiểm-toán) và [tra cứu thao tác ADMIN](../../06-running-guide.md#tra-cứu-nhật-ký-kiểm-toán). |
| FR-11–FR-13 | `discovery` lấy ID tuyến từ `catalogue` và tìm các chuyến còn ghế ở `core`. | Q1 và Q2 trong [kịch bản SQL](05-index-performance.md). |
| FR-14–FR-16, BR-09–BR-11, BR-16 | `booking_idempotency`, `trips.available_seats` và `bookings` được cập nhật trong giao dịch. | Gửi lại cùng khóa, cạnh tranh ghế cuối và kiểm tra rollback. |
| FR-17–FR-18, BR-05, BR-12, BR-18 | `USER` thao tác với vé của mình. Vé rời trạng thái `HELD` phải kết thúc thời hạn giữ chỗ. | `TripBookingIntegrationTest`, truy vấn Q3, Q4 và Q6. |
| FR-19–FR-22, BR-06–BR-08, BR-14 | Tên, email, tuyến và biển số được kiểm tra qua các khóa duy nhất. Danh mục đang dùng được bảo vệ qua hợp đồng `CatalogueUsageGuard`. | Các bài kiểm thử quản lý nhà xe, địa điểm và phương tiện. |
| FR-23, BR-17, BR-20 | GiST ngăn chồng lấn lịch xe. Giờ địa phương dùng `Asia/Ho_Chi_Minh`. | `AdminManagementIntegrationTest` và truy vấn Q5. |
| FR-24, BR-13, BR-15 | Hủy chuyến đưa vé đã xác nhận sang `REFUND_PENDING`, ghi job email và audit. `ADMIN` đánh dấu `REFUNDED` sau khi xử lý bên ngoài. | [Luồng trình duyệt trên DB tạm](../../../frontend/local.e2e.cjs), Q7 và Q8. |

## Giới hạn

Kế hoạch truy vấn không đo độ trễ HTTP, thời gian giữ khóa dưới tải đồng thời hay công suất toàn hệ thống. Đánh giá SLO theo [bộ nghiệm thu](../../../load-tests/ACCEPTANCE.md). [Baseline API](../verification-report.md#4-baseline-hiệu-năng-api) thuộc phiên bản `919bcef`.
