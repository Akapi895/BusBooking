# 27 Logical Components trong 8 module

Mỗi mã LC xuất hiện một lần. Ô `core + workflows` biểu diễn hai trách nhiệm chung giữa hai module. `platform` cung cấp các tiện ích kỹ thuật dùng chung. Xem [phụ thuộc giữa các module](../system-architecture/) để biết chiều gọi được phép.

```mermaid
---
config:
  flowchart:
    wrappingWidth: 420
    nodeSpacing: 26
    rankSpacing: 32
---
flowchart TB
    id["<b>identity</b><br/>LC-01 · Account Registration<br/>LC-02 · Account Verification<br/>LC-03 · Account Profile<br/>LC-04a · Authentication<br/>LC-04b · Authenticator Enrollment<br/>LC-05 · Authorization<br/>LC-06 · Session Management<br/>LC-07 · Password Recovery"]
    style id fill:#EAF2FF,stroke:#3366AA,color:#132C43
    co["<b>core</b><br/>LC-26 · Booking Admission Control<br/>LC-15 · Seat Inventory<br/>LC-16 · Booking Hold Lifecycle<br/>LC-18a · Personal Booking Inquiry<br/>LC-18b · Administrative Booking Inquiry<br/>LC-19 · Booking Cancellation<br/>LC-21 · Refund Tracking<br/>LC-14 · Trip Lifecycle"]
    style co fill:#EAF2FF,stroke:#3366AA,color:#132C43
    ca["<b>catalogue</b><br/>LC-08 · Location Lookup<br/>LC-11a · Fleet Administration<br/>LC-11b · Route Network Administration"]
    style ca fill:#EAF2FF,stroke:#3366AA,color:#132C43
    nt["<b>notification</b><br/>LC-22a · OTP Email Delivery<br/>LC-22b · Event Email Delivery"]
    style nt fill:#E6F6F1,stroke:#147462,color:#132C43
    cw["<b>core + workflows</b><br/>LC-12 · Trip Scheduling<br/>LC-13 · Trip Cancellation"]
    style cw fill:#FFF3D9,stroke:#AD6A00,color:#132C43
    di["<b>discovery</b><br/>LC-09 · Trip Discovery"]
    style di fill:#E6F6F1,stroke:#147462,color:#132C43
    au["<b>audit</b><br/>LC-23 · Audit Logging<br/>LC-24 · Audit Inquiry"]
    style au fill:#E6F6F1,stroke:#147462,color:#132C43
    wf["<b>workflows</b><br/>LC-25 · Dashboard Reporting"]
    style wf fill:#E6F6F1,stroke:#147462,color:#132C43
    pl["<b>platform</b><br/>Thời gian · Mã hóa<br/>Phân trang · Xử lý lỗi"]
    style pl fill:#F2F4F7,stroke:#64748B,color:#132C43
    id ~~~ nt ~~~ au
    co ~~~ cw ~~~ wf
    ca ~~~ di ~~~ pl
```

## Cách đọc theo luồng

| Luồng | Phân công |
|---|---|
| Tìm chuyến | LC-08 cung cấp địa điểm. LC-09 kết hợp dữ liệu danh mục và lịch chuyến để trả kết quả. |
| Đặt vé | LC-26 kiểm soát tải trước giao dịch. LC-15 và LC-16 cùng bảo đảm số ghế và trạng thái vé nhất quán. |
| Hủy chuyến | LC-13 phối hợp đổi trạng thái và xếp thư. LC-22b xử lý thư sau commit. LC-21 ghi nhận hoàn tiền khi ADMIN xác nhận. |
| Quên mật khẩu | LC-07 quản lý mã, LC-22a gửi mã và LC-06 thu hồi phiên sau khi đặt mật khẩu mới. |

[Trách nhiệm của từng LC](../../03-system-architecture.md#321-thành-phần-logic-logical-components) · [26 FR và 20 BR](../../03-system-architecture.md#323-ánh-xạ-yêu-cầu-requirements-mapping) · [Lớp Java](../../06-code-organization.md#tra-cứu-theo-logical-component)

## Nguồn sơ đồ

[Mermaid](logical-components.mmd) · [PlantUML](logical-components.puml)
