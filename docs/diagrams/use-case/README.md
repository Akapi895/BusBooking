# Sơ đồ ca sử dụng (Use Case Diagram)

Ba tác nhân `GUEST`, `USER` và `ADMIN` sử dụng 44 endpoint REST theo [ma trận phân quyền](../../05-api-design.md#ma-trận-quyền-tổng-quát). `GUEST` là trạng thái chưa đăng nhập. Chỉ `USER` và `ADMIN` được lưu trong DB. `ADMIN` phải bật 2FA và đăng nhập lại trước khi thực hiện các thao tác quản trị.

Các mã LC chỉ ra thành phần trực tiếp phục vụ mỗi ca sử dụng. LC-06 kiểm soát quyền trên các chức năng được bảo vệ. Xem [ma trận FR và BR](../../03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) để tra các tác vụ phối hợp, gửi thư và ghi nhật ký.

```mermaid
flowchart LR
    guest["GUEST"]
    user["USER"]
    admin["ADMIN"]

    subgraph system["BusBooking System"]
        locations(("Browse locations<br/>LC-09"))
        trips(("Search & view trips<br/>LC-10"))
        register(("Register & verify OTP<br/>LC-01, LC-02"))
        reset_pw(("Reset password<br/>LC-08"))
        login(("Log in<br/>LC-04"))
        refresh(("Refresh token<br/>LC-07"))
        logout(("Log out<br/>LC-07"))
        profile(("Manage profile & password<br/>LC-03, LC-04"))
        totp(("Manage 2FA (TOTP)<br/>LC-05"))
        hold(("Hold seats<br/>LC-16, LC-17, LC-18"))
        history(("View booking history<br/>LC-19"))
        confirm(("Confirm booking<br/>LC-18"))
        booking_detail(("View booking details<br/>LC-19, LC-20"))
        cancel_booking(("Cancel booking<br/>LC-21"))
        manage_operators(("Manage operators & vehicles<br/>LC-11"))
        manage_routes(("Manage locations & routes<br/>LC-12"))
        manage_trips(("Manage & cancel trips<br/>LC-13, LC-14, LC-15"))
        admin_bookings(("Inspect bookings & refund<br/>LC-20, LC-22"))
        dashboard(("View dashboard summary<br/>LC-27"))
        audit_logs(("Read audit events<br/>LC-26"))
    end

    guest --> locations
    guest --> trips
    guest --> register
    guest --> reset_pw
    guest --> login

    user --> locations
    user --> trips
    user --> login
    user --> refresh
    user --> logout
    user --> profile
    user --> hold
    user --> history
    user --> confirm
    user --> booking_detail
    user --> cancel_booking

    admin --> locations
    admin --> trips
    admin --> login
    admin --> refresh
    admin --> logout
    admin --> profile
    admin --> totp
    admin --> confirm
    admin --> booking_detail
    admin --> cancel_booking
    admin --> manage_operators
    admin --> manage_routes
    admin --> manage_trips
    admin --> admin_bookings
    admin --> dashboard
    admin --> audit_logs

    hold -.->|includes JWT & USER role| login
    confirm -.->|USER owner or ADMIN with 2FA| login
    cancel_booking -.->|USER owner or ADMIN with 2FA| login
    manage_trips -.->|ADMIN with 2FA| login
    totp -.->|includes ADMIN role| login
    admin_bookings -.->|ADMIN with 2FA| login
    dashboard -.->|ADMIN with 2FA| login
    audit_logs -.->|ADMIN with 2FA| login
```

## Nguồn sơ đồ

- [`use-case.mmd`](use-case.mmd) (Mermaid)
- [`use-case.puml`](use-case.puml) (PlantUML)
