# ADR-009 — Đăng nhập và đổi mật khẩu hai giai đoạn

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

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

## Hệ quả (Consequences)

- Không giữ kết nối DB trong lúc BCrypt chạy. Khi xác thực JWT ở những yêu cầu tiếp theo, `findActiveVerifiedPrincipal` chỉ đọc các trường cần để [kiểm tra phiên](ADR-011-secure-browser-sessions.md).
- Không có khoảng hở nào cho phép cấp phiên dựa trên trạng thái cũ. Trong hai lần đổi mật khẩu song song, đúng một lần thành công.
- Có thể giới hạn số phép BCrypt chạy đồng thời để dành CPU cho các yêu cầu khác.
- Khóa TOTP dùng chung khóa dòng đã có nên không thêm truy vấn hay độ trễ. Kẻ đã biết mật khẩu có thể cố ý khóa 2FA của ADMIN trong 1 giờ; đổi lại, xác suất dò trúng mã giảm từ khoảng 2%/ngày xuống khoảng 0,04%/ngày.
- Unit test giả lập trạng thái thay đổi giữa hai giai đoạn. Test tích hợp làm ba việc:
  - xen thay đổi thật giữa hai giai đoạn;
  - chạy song song hai lần đăng nhập cùng một mã TOTP;
  - chạy song song hai lần đổi mật khẩu.

## Kiểm chứng (Compliance)

Kiểm tra đăng nhập đồng thời và thay đổi trạng thái tài khoản trong lúc xác thực. Xem [`LoginConcurrencyIntegrationTest`](../../src/test/java/com/example/busbooking/integration/LoginConcurrencyIntegrationTest.java). Khóa TOTP được kiểm tra trong [`AdminSessionHardeningIntegrationTest`](../../src/test/java/com/example/busbooking/integration/AdminSessionHardeningIntegrationTest.java).

**Yêu cầu liên quan** · [ASR-04](../02-architecture-drivers.md#asr-04--hiệu-năng-và-độ-mới-dữ-liệu), [ASR-06](../02-architecture-drivers.md#asr-06--an-ninh-và-kiểm-soát-truy-cập)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
