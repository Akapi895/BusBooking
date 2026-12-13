# Use Case Diagram

Ba tác nhân `GUEST`, `USER` và `ADMIN` sử dụng 44 endpoint REST theo [ma trận phân quyền](../../05-api-design.md#ma-trận-quyền-tổng-quát). `GUEST` là trạng thái chưa đăng nhập. Chỉ `USER` và `ADMIN` được lưu trong DB. `ADMIN` phải bật 2FA và đăng nhập lại trước khi thực hiện các thao tác quản trị.

Các mã LC chỉ ra thành phần trực tiếp phục vụ mỗi ca sử dụng. LC-05 kiểm soát quyền trên các chức năng được bảo vệ. Xem [ma trận FR và BR](../../03-system-architecture.md#323-ánh-xạ-yêu-cầu-requirements-mapping) để tra các tác vụ phối hợp, gửi thư và ghi nhật ký.

```mermaid
flowchart LR
    guest["GUEST"]
    user["USER"]
    admin["ADMIN"]

    subgraph system["BusBooking System"]
        locations(("Browse locations<br/>LC-08"))
        trips(("Search & view trips<br/>LC-09"))
        register(("Register & verify OTP<br/>LC-01, LC-02"))
        reset_pw(("Reset password<br/>LC-07"))
        login(("Log in<br/>LC-04a"))
        refresh(("Refresh token<br/>LC-06"))
        logout(("Log out<br/>LC-06"))
        profile(("Manage profile & password<br/>LC-03, LC-04a"))
        totp(("Manage 2FA (TOTP)<br/>LC-04b"))
        hold(("Hold seats<br/>LC-26, LC-15, LC-16"))
        history(("View booking history<br/>LC-18a"))
        confirm(("Confirm booking<br/>LC-16"))
        booking_detail(("View booking details<br/>LC-18a, LC-18b"))
        cancel_booking(("Cancel booking<br/>LC-19"))
        manage_operators(("Manage operators & vehicles<br/>LC-11a"))
        manage_routes(("Manage locations & routes<br/>LC-11b"))
        manage_trips(("Manage & cancel trips<br/>LC-12, LC-13, LC-14"))
        admin_bookings(("Inspect bookings & refund<br/>LC-18b, LC-21"))
        dashboard(("View dashboard summary<br/>LC-25"))
        audit_logs(("Read audit events<br/>LC-24"))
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

## Source

- [`use-case.mmd`](use-case.mmd) (Mermaid)
- [`use-case.puml`](use-case.puml) (PlantUML)
