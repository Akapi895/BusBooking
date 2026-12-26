# ADR-009 — Xác thực hai giai đoạn

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng), [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập)

Chạy BCrypt ngoài giao dịch ghi, rồi kiểm tra lại trạng thái tài khoản trước khi cập nhật hoặc cấp phiên.

## Bối cảnh (Context)

So khớp BCrypt (cost 10) chủ ý tốn nhiều CPU, khoảng vài chục mili giây cho mỗi lần đăng nhập, và lâu hơn nhiều khi CPU bị tranh chấp. Nếu đặt toàn bộ đăng nhập trong một transaction, mỗi request giữ một connection của pool trong suốt thời gian BCrypt chạy. Khi nhiều người đăng nhập cùng lúc, pool cạn dần:

- Request đọc (tìm chuyến) phải xếp hàng chờ connection.
- Một phần request lỗi vì hết thời gian chờ.

Ngược lại, nếu chỉ đưa BCrypt ra ngoài transaction thì có khoảng hở giữa lúc kiểm tra mật khẩu và lúc cấp phiên. Trong khoảng đó, mật khẩu có thể vừa bị đổi, tài khoản vừa bị khóa, hoặc tài khoản vừa đăng xuất khỏi mọi thiết bị. Đổi mật khẩu có cùng vấn đề: hai lần đổi song song cùng biết mật khẩu cũ có thể đều thành công.

## Quyết định (Decision)

**Đăng nhập** (`AuthService.login`) chia hai giai đoạn:

1. **Giai đoạn 1, không transaction.** Đọc tài khoản theo email (connection được trả lại ngay sau câu đọc), rồi so mật khẩu bằng BCrypt. Khi email không tồn tại hoặc hash không hợp lệ, hệ thống vẫn so khớp với hash giả đã tạo sẵn rồi từ chối đăng nhập. Sai thông tin đăng nhập bị từ chối trước khi báo email chưa xác minh.
2. **Giai đoạn 2, một transaction ngắn:**
   - Khóa dòng tài khoản (`SELECT … FOR NO KEY UPDATE`) rồi đọc lại bản đã commit mới nhất.
   - Yêu cầu trạng thái bảo mật vẫn y như lúc kiểm tra mật khẩu: còn hoạt động, đã xác minh email, cùng `token_version`, cùng hash mật khẩu. Khác thì từ chối bằng cùng lỗi 401 và ghi audit lý do `security_state_changed`.
   - Kiểm tra mã TOTP ngay dưới khóa, nên một mã chỉ thành công một lần kể cả khi có hai request đồng thời.
   - Mã TOTP sai làm tăng `users.totp_failed_attempts`. Lần sai thứ 5 liên tiếp đặt `totp_locked_until` sau 1 giờ và ghi `auth.totp_locked`. Trong thời gian khóa, mã không được kiểm tra và đăng nhập trả `401`. Lần sai và khóa được commit, rồi mới trả lỗi, vì một exception trong transaction sẽ rollback bộ đếm. Mã đúng đặt lại bộ đếm. Thiếu mã vẫn trả `403 TOTP_REQUIRED` cho giao diện.
   - Cấp phiên (refresh token) và ghi sự kiện audit trong cùng transaction. Token chỉ trả về sau khi commit.

**Đổi mật khẩu** (`UserService.changePassword`) theo cùng mô hình:
- So mật khẩu hiện tại và băm mật khẩu mới bên ngoài transaction.
- Transaction khóa dòng tài khoản, chỉ lưu khi hash và `token_version` vẫn là bản vừa kiểm tra, rồi tăng `token_version` và ghi audit.

**Đặt lại mật khẩu** (`PasswordResetService.reset`) băm mật khẩu trước khi mở giao dịch. Sau khi khóa tài khoản, hệ thống kiểm tra mã, hạn dùng và số lần nhập sai. Khi sai mã, bộ đếm và sự kiện audit được commit trước khi API trả lỗi.

**Thiết lập 2FA** (`TotpService.setup`) kiểm tra mật khẩu ADMIN ngoài giao dịch. Sau khi khóa dòng tài khoản, hệ thống kiểm tra lại vai trò, trạng thái, xác minh email, `token_version` và hash mật khẩu. Nếu thay thế 2FA đang bật, hệ thống xác nhận mã TOTP hiện hành dưới cùng khóa trước khi lưu khóa mới chờ kích hoạt. Nếu chưa có 2FA, hệ thống yêu cầu mã thiết lập một lần do người vận hành cấp ([ADR-007](ADR-007-manage-admin-privileges-externally.md)), kiểm tra hạn và SHA-256 dưới cùng khóa. Nhờ vậy, mật khẩu hoặc hộp thư bị lộ không đủ để gắn thiết bị xác thực đầu tiên.

### Giới hạn BCrypt

| Quyết định | Giá trị và phạm vi |
|---|---|
| Phạm vi | [BCryptPasswordHasher](../../src/main/java/com/example/busbooking/identity/internal/security/BCryptPasswordHasher.java) dùng chung giới hạn cho mọi phép băm và so khớp trong một JVM, kể cả so khớp với hash giả. |
| Số phép chạy đồng thời | Khi `AUTH_BCRYPT_MAX_CONCURRENT=0`, đặt `N = max(1, availableProcessors − 1)`. Có thể đặt N trực tiếp bằng số nguyên dương. Giới hạn số phép đồng thời không đảm bảo dành riêng một lõi CPU. |
| Hàng đợi | Tối đa `min(2 × N, 16)` luồng HTTP chờ. Mỗi phép chờ tối đa 300 ms, theo thứ tự vào hàng. Không tạo executor riêng. |
| Quá tải | Trả `503 SERVICE_UNAVAILABLE` với `Retry-After: 1` nếu hết chỗ chờ hoặc quá hạn. Giới hạn tần suất theo IP và tài khoản vẫn trả `429`. |
| Kiểm chứng | [Kiểm thử quá tải BCrypt](../../src/test/java/com/example/busbooking/api/PasswordCapacityIntegrationTest.java) và [chỉ số vận hành](../07-deployment-and-operations.md#chỉ-số-cần-theo-dõi). |

### Đọc tài khoản trong giao dịch đăng nhập

Identity đọc lại tài khoản bằng JDBC với `FOR NO KEY UPDATE OF u`. Lệnh này lấy trạng thái cần kiểm tra sau khi có khóa dòng. Tài khoản không được đưa vào persistence context của giao dịch cấp phiên. Phát hành phiên, tiêu thụ mã TOTP nếu có và ghi audit tiếp tục diễn ra trong cùng giao dịch.

### Làm nóng đường đăng nhập

Trước readiness, Identity khởi tạo đọc và kiểm tra dữ liệu JSON, truy vấn tài khoản không khớp, BCrypt với hash giả, ký JWT bằng khóa tạm riêng và định dạng cookie làm nóng. Cookie này chỉ được tạo trong bộ nhớ. Bước này không phát hành phiên, ghi audit hay tiêu thụ quota. Có thể tắt bằng `AUTH_LOGIN_WARMUP_ENABLED=false`. Lượt đăng nhập thực vẫn kiểm tra mật khẩu, khóa tài khoản và ghi phiên cùng audit theo luồng hai pha.

## Hệ quả (Consequences)

- Không giữ kết nối DB trong lúc BCrypt chạy. Khi xác thực JWT ở những yêu cầu tiếp theo, `findActiveVerifiedPrincipal` chỉ đọc các trường cần để [kiểm tra phiên](ADR-011-secure-browser-sessions.md).
- Không có khoảng hở nào cho phép cấp phiên dựa trên trạng thái cũ. Trong hai lần đổi mật khẩu song song, đúng một lần thành công.
- Đăng ký, đăng nhập, đổi và đặt lại mật khẩu, thiết lập 2FA dùng chung giới hạn CPU. Đổi mật khẩu có hai phép BCrypt nối tiếp. Hạn chờ áp dụng cho từng phép, không phải toàn bộ yêu cầu.
- Khóa TOTP dùng chung khóa dòng đã có nên không thêm truy vấn hay độ trễ. Kẻ đã biết mật khẩu có thể cố ý khóa 2FA của ADMIN trong 1 giờ; đổi lại, xác suất dò trúng mã giảm từ khoảng 2%/ngày xuống khoảng 0,04%/ngày.
- Unit test giả lập trạng thái thay đổi giữa hai giai đoạn. Test tích hợp làm ba việc:
  - xen thay đổi thật giữa hai giai đoạn;
  - chạy song song hai lần đăng nhập cùng một mã TOTP;
  - chạy song song hai lần đổi mật khẩu.

## Kiểm chứng (Compliance)

Kiểm tra đăng nhập đồng thời và thay đổi trạng thái tài khoản trong lúc xác thực. Xem [`LoginConcurrencyIntegrationTest`](../../src/test/java/com/example/busbooking/integration/LoginConcurrencyIntegrationTest.java). Khóa TOTP được kiểm tra trong [`AdminSessionHardeningIntegrationTest`](../../src/test/java/com/example/busbooking/integration/AdminSessionHardeningIntegrationTest.java).

[Đối chứng tải đăng nhập](../../load-tests/comparison/README.md#kiểm-chứng-adr-trên-phase-2) đo P95 đăng nhập và ảnh hưởng lên tải High. Hai lượt cùng dùng xác thực hai giai đoạn.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
