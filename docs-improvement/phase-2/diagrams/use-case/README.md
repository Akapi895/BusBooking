# Use Case Diagram

Sơ đồ ca sử dụng của BusBooking mô tả tương tác giữa 4 tác nhân (Guest, USER, ADMIN, SUPER_ADMIN) với các chức năng tương ứng 42 endpoint API theo `SecurityConfig` và [Thiết kế API](../../../04-api-design.md).

## Trực quan hóa

```mermaid
flowchart LR
    guest["Guest"]
    user["USER (Passenger)"]
    admin["ADMIN"]
    super_admin["SUPER_ADMIN"]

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
        manage_roles(("Manage user roles"))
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

    super_admin -.->|inherits ADMIN| admin
    super_admin --> manage_roles

    hold -.->|includes JWT & USER role| login
    confirm -.->|includes JWT & ownership/admin| login
    cancel_booking -.->|includes JWT & ownership/admin| login
    manage_trips -.->|includes ADMIN role| login
    totp -.->|includes ADMIN role| login
    admin_bookings -.->|includes ADMIN role| login
    manage_roles -.->|includes SUPER_ADMIN role| login
```

## Định dạng có sẵn

- [Mermaid source](use-case.mmd) (`use-case.mmd`)
- [PlantUML source](use-case.puml) (`use-case.puml`)
