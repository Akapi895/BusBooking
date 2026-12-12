# ADR-009 — Đăng nhập và đổi mật khẩu hai giai đoạn

## Bối cảnh

So khớp BCrypt (cost 10) chủ ý tốn nhiều CPU, khoảng vài chục mili giây cho mỗi lần đăng nhập, và lâu hơn nhiều khi CPU bị tranh chấp. Nếu đặt toàn bộ đăng nhập trong một transaction, mỗi request giữ một connection của pool trong suốt thời gian BCrypt chạy. Khi nhiều người đăng nhập cùng lúc, pool cạn dần:

- Request đọc (tìm chuyến) phải xếp hàng chờ connection.
- Một phần request lỗi vì hết thời gian chờ.

Ngược lại, nếu chỉ đưa BCrypt ra ngoài transaction thì có khoảng hở giữa lúc kiểm tra mật khẩu và lúc cấp phiên. Trong khoảng đó, mật khẩu có thể vừa bị đổi, tài khoản vừa bị khóa, hoặc người dùng vừa đăng xuất mọi nơi. Đổi mật khẩu có cùng vấn đề: hai lần đổi song song cùng biết mật khẩu cũ có thể đều thành công.

## Quyết định

**Đăng nhập** (`AuthService.login`) chia hai giai đoạn:

1. **Giai đoạn 1, không transaction.** Đọc tài khoản theo email (connection được trả lại ngay sau câu đọc), rồi so mật khẩu bằng BCrypt. Email không tồn tại vẫn so với một hash giả, để thời gian phản hồi như nhau. Sai thông tin đăng nhập bị từ chối trước khi báo email chưa xác minh.
2. **Giai đoạn 2, một transaction ngắn:**
   - Khóa dòng tài khoản (`SELECT … FOR NO KEY UPDATE`) rồi đọc lại bản đã commit mới nhất.
   - Yêu cầu trạng thái bảo mật vẫn y như lúc kiểm tra mật khẩu: còn hoạt động, đã xác minh email, cùng vai trò, cùng `token_version`, cùng hash mật khẩu. Khác thì từ chối bằng cùng lỗi 401 và ghi audit lý do `security_state_changed`.
   - Kiểm tra mã TOTP ngay dưới khóa, nên một mã chỉ thành công một lần kể cả khi có hai request đồng thời.
   - Cấp phiên (refresh token) và ghi sự kiện audit trong cùng transaction. Token chỉ trả về sau khi commit.

**Đổi mật khẩu** (`UserService.changePassword`) theo cùng mô hình:
- So mật khẩu hiện tại và băm mật khẩu mới bên ngoài transaction.
- Transaction khóa dòng tài khoản, chỉ lưu khi hash và `token_version` vẫn là bản vừa kiểm tra, rồi tăng `token_version` và ghi audit.

## Hệ quả

- Không connection nào bị giữ trong lúc BCrypt chạy.
- Không có khoảng hở nào cho phép cấp phiên dựa trên trạng thái cũ. Trong hai lần đổi mật khẩu song song, đúng một lần thành công.
- Đo trong container 2 CPU, 40 người đăng nhập liên tục cùng 20 người đọc:

  | Phiên bản | p95 đọc | Lỗi | Request chờ connection (trung bình) |
  |---|---|---|---|
  | Bản phân lớp trước tái cấu trúc | khoảng 1 s | 0 | 10 |
  | Một transaction cho cả đăng nhập | 7,5 s | có | 47 |
  | Hai giai đoạn | 2,5 s | 0 | 22 |
  | Hai giai đoạn + bản sao danh mục (ADR-008) | 1,3 s | 0 | 17 |

- Phần trễ còn lại đến từ việc BCrypt chiếm hết CPU của backend. Đọc trong lúc bão đăng nhập vẫn chậm hơn bản trước tái cấu trúc. Giới hạn số phép BCrypt chạy đồng thời là hướng tối ưu tiếp theo, không làm giảm độ an toàn.
- Unit test giả lập trạng thái thay đổi giữa hai giai đoạn. Test tích hợp làm ba việc:
  - xen thay đổi thật giữa hai giai đoạn;
  - chạy song song hai lần đăng nhập cùng một mã TOTP;
  - chạy song song hai lần đổi mật khẩu.
