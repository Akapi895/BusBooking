# Sơ đồ 27 thành phần logic (Logical Components)

Mỗi mã LC xuất hiện một lần. Trong ô `reservation + workflows`, `reservation` chủ trì LC-13 và LC-14, còn `workflows` điều phối các bước liên module. `platform` cung cấp các tiện ích kỹ thuật dùng chung. Xem [sơ đồ phụ thuộc module](../../03-system-architecture.md#sơ-đồ-phụ-thuộc-module-module-dependency-diagram) để tra chiều phụ thuộc mã nguồn.

```mermaid
---
config:
  flowchart:
    wrappingWidth: 420
    nodeSpacing: 26
    rankSpacing: 32
---
flowchart TB
    id["<b>identity</b><br/>LC-01 · Account Registration<br/>LC-02 · Account Verification<br/>LC-03 · Account Profile<br/>LC-04 · Authentication<br/>LC-05 · Authenticator Enrollment<br/>LC-06 · Authorization<br/>LC-07 · Session Management<br/>LC-08 · Password Recovery"]
    style id fill:#EAF2FF,stroke:#3366AA,color:#132C43
    co["<b>reservation</b><br/>LC-15 · Trip Lifecycle<br/>LC-16 · Booking Admission Control<br/>LC-17 · Seat Inventory<br/>LC-18 · Booking Hold Lifecycle<br/>LC-19 · Personal Booking Inquiry<br/>LC-20 · Administrative Booking Inquiry<br/>LC-21 · Booking Cancellation<br/>LC-22 · Refund Tracking"]
    style co fill:#EAF2FF,stroke:#3366AA,color:#132C43
    ca["<b>catalogue</b><br/>LC-09 · Location Lookup<br/>LC-11 · Fleet Administration<br/>LC-12 · Route Network Administration"]
    style ca fill:#EAF2FF,stroke:#3366AA,color:#132C43
    nt["<b>notification</b><br/>LC-23 · OTP Email Delivery<br/>LC-24 · Event Email Delivery"]
    style nt fill:#E6F6F1,stroke:#147462,color:#132C43
    cw["<b>reservation + workflows</b><br/>LC-13 · Trip Scheduling<br/>LC-14 · Trip Cancellation"]
    style cw fill:#FFF3D9,stroke:#AD6A00,color:#132C43
    di["<b>discovery</b><br/>LC-10 · Trip Discovery"]
    style di fill:#E6F6F1,stroke:#147462,color:#132C43
    au["<b>audit</b><br/>LC-25 · Audit Logging<br/>LC-26 · Audit Inquiry"]
    style au fill:#E6F6F1,stroke:#147462,color:#132C43
    rp["<b>reporting</b><br/>LC-27 · Dashboard Reporting"]
    style rp fill:#E6F6F1,stroke:#147462,color:#132C43
    pl["<b>platform</b><br/>Thời gian · Mã hóa<br/>Phân trang · Xử lý lỗi"]
    style pl fill:#F2F4F7,stroke:#64748B,color:#132C43
    id ~~~ nt ~~~ au
    co ~~~ cw ~~~ rp
    ca ~~~ di ~~~ pl
```

## Cách đọc theo luồng

| Luồng | Phân công |
|---|---|
| Tìm chuyến | LC-09 cung cấp địa điểm. LC-10 kết hợp dữ liệu danh mục và lịch chuyến để trả kết quả. |
| Đặt vé | LC-16 kiểm soát tải trước giao dịch. LC-17 và LC-18 cùng bảo đảm số ghế và trạng thái vé nhất quán. |
| Hủy chuyến | LC-14 phối hợp đổi trạng thái và xếp thư. LC-24 xử lý thư sau commit. LC-22 ghi nhận hoàn tiền khi ADMIN xác nhận. |
| Quên mật khẩu | LC-08 quản lý mã, LC-23 gửi mã. Sau khi đặt lại mật khẩu, LC-07 thu hồi phiên và LC-24 gửi cảnh báo. |
| Cảnh báo bảo mật | LC-24 gửi `SECURITY_ALERT` khi đổi hoặc đặt lại mật khẩu, bật TOTP hoặc bị khóa đăng nhập bằng TOTP. |
| Xác nhận vé | LC-18 xác nhận vé còn hạn. LC-25 ghi `booking.confirmed` khi vé chuyển sang `CONFIRMED`. |

- [Trách nhiệm của từng LC](../../03-system-architecture.md#321-thành-phần-logic-logical-components)
- [26 FR và 20 BR](../../03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping)
- [Lớp Java](../../06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping)

## Nguồn sơ đồ

- [Mermaid](logical-components.mmd)
- [PlantUML](logical-components.puml)
