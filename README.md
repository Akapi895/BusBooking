# BusBooking

Nền tảng đặt vé xe khách: Java 21 / Spring Boot 4.0.8, PostgreSQL 16, Flyway V1–V30 và static HTML/CSS/JavaScript. Runtime chỉ có **ADMIN** và **USER**; Guest là trạng thái chưa đăng nhập.

## Chạy local

Copy `.env.docker.example` thành `.env`, chọn DB password và ba Base64 secrets độc lập đúng yêu cầu. Sau đó:

```sh
docker compose up -d --build
```

- USER/shared login: http://127.0.0.1:5173/
- ADMIN: http://127.0.0.1:5173/admin.html hoặc `/admin`
- API: http://127.0.0.1:8086/api
- Mailpit: http://127.0.0.1:8026/

ADMIN login tự chuyển dashboard; USER vào tìm chuyến. Cả hai UI dùng một Nginx, shared auth/API client và backend. Fresh dev seed không tạo ADMIN password cố định. Provisioning cần operator opt-in, account mới và OTP; xem [Running Guide](docs-improvement/06-running-guide.md). Không có API cấp quyền ADMIN.

Dev profile có legacy USER demo account `demo@busbooking.local` với password `matkhau123`, chỉ dùng trên development stack cô lập. Existing accounts/credentials không bị migration reset. Không đưa cấu hình dev ra máy công khai.

## Chức năng

USER: tìm chuyến, giữ ghế, đóng/mở modal mà không hủy hold, reload khôi phục hold, xác nhận/hủy booking, Vé của tôi, account/password/OTP flows.

ADMIN: dashboard từ dữ liệu thực, Locations/Operators/Routes/Vehicles CRUD theo APIs, Trips create/edit/cancel, booking filtering/pagination/details/cancel và ghi nhận refund; account/password/TOTP.

Hệ thống không có payment gateway; REFUNDED chỉ ghi nhận thanh toán hoàn tiền đã thực hiện bên ngoài. Catalogue/trip admin lists chưa có server pagination. Không có cloud/capacity/accessibility certification claim.

## Code và tests

Backend theo layers và Ports & Adapters; frontend gồm `app.js` cho USER, `admin/` cho ADMIN và `shared/` cho session/API/UI utilities. Database có 13 application tables, 30 versioned migrations và hai optional repeatables. V1–V29 giữ nguyên; V30 nâng cấp legacy role/accounts và thu hồi sessions liên quan.

```sh
./mvnw -B clean verify
node --test frontend/app.test.cjs
```

Backend tests cần database disposable, không dùng development database. Browser/live smoke/harness setup và kết quả kiểm thử: [Running Guide](docs-improvement/06-running-guide.md), [Admin verification](docs-improvement/phase-2/admin-console-verification.md).

## Tài liệu

[Overview](docs-improvement/01-overview-and-requirements.md) · [Database](docs-improvement/02-database-design.md) · [Architecture](docs-improvement/03-system-architecture.md) · [API/OpenAPI](docs-improvement/04-api-design.md) · [Source design](docs-improvement/05-source-code-design.md) · [Diagrams](docs-improvement/phase-2/diagrams/README.md).

`docs-upstream/` là frozen baseline. Historical benchmark artifacts được giữ nguyên; không dùng số liệu cũ để tuyên bố hiệu năng current HEAD.
