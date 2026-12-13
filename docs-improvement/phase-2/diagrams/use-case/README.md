# Use Case Diagram

Ba tác nhân `GUEST`, `USER` và `ADMIN` sử dụng 44 endpoint REST theo [ma trận phân quyền](../../../04-api-design.md#ma-trận-quyền-tổng-quát). `GUEST` là trạng thái chưa đăng nhập. Chỉ `USER` và `ADMIN` được lưu trong DB. `ADMIN` phải bật 2FA và đăng nhập lại trước khi thực hiện các thao tác quản trị.

```mermaid
flowchart LR
    guest["GUEST"]
    user["USER"]
    admin["ADMIN"]

    subgraph system["BusBooking System"]
        locations(("Browse locations"))
        trips(("Search & view trips"))
        register(("Register & verify OTP"))
        reset_pw(("Reset password"))
        login(("Log in"))
        refresh(("Refresh token"))
        logout(("Log out"))
        profile(("Manage profile & password"))
        totp(("Manage 2FA (TOTP)"))
        hold(("Hold seats"))
        history(("View booking history"))
        confirm(("Confirm booking"))
        booking_detail(("View booking details"))
        cancel_booking(("Cancel booking"))
        manage_operators(("Manage operators & vehicles"))
        manage_routes(("Manage locations & routes"))
        manage_trips(("Manage & cancel trips"))
        admin_bookings(("Inspect bookings & refund"))
        dashboard(("View dashboard summary"))
        audit_logs(("Read audit events"))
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
