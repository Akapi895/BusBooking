# V30 / two-role Admin Console verification

> **Tài liệu lịch sử.** Ghi lại kiểm chứng trên nhánh `vyndm/dev` trước khi gộp `dev`. Số migration `V30`, bootstrap ADMIN, refresh token trong `sessionStorage` và các con số test dưới đây không còn đúng với code hiện tại.

Ngày thực hiện: 11/12/2026. Branch giữ nguyên `vyndm/dev`, HEAD ban đầu `c5f5022`. Thay đổi chưa commit/push. Không merge origin/dev và không deploy production/cloud.

## Implementation

- Runtime roles chỉ ADMIN/USER. V30 chuyển legacy privileged accounts sang ADMIN, giữ IDs/relationships/TOTP/password/status và revoke sessions liên quan. V1–V29 không đổi.
- Removed HTTP role assignment/controller/service/repository/DTO/event. Cả ADMIN và USER đều bị deny ở retired route.
- `BootstrapAdminService` provision account mới, dev/test opt-in, chưa verified; không default ADMIN password, không promote/reset/reactivate existing USER/accounts. Fresh seed chỉ có USER demo.
- ADMIN và USER dùng shared session/API/refresh/error client. ADMIN có Dashboard, Locations, Operators, Routes, Vehicles, Trips, Bookings/manual refund và Account/TOTP.
- TOTP status API không trả secret; atomic setup giữ factor đang bật, enable gắn với secret đã verify, mutations có account quota.
- ADMIN booking list giữ array body và bổ sung filtered pagination headers/count snapshot.
- Một Nginx phục vụ cả hai UI; `/admin` alias dùng relative redirect để giữ published port. Cloud routes chỉ cập nhật configuration, không deploy.
- OpenAPI xuất từ image mới, 42 business operations; server base trong checked-in JSON được chuẩn hóa thành relative `/`. Framework `/error` bị loại khỏi business spec.

## Tests đã chạy thực tế

| Check | Kết quả |
|---|---|
| Maven `clean verify`, Java 21 container, PostgreSQL 16 disposable, Redis | **347 tests PASS; 0 failures/errors/skips**, JAR build PASS |
| Explicit `AuthLiveHttpSmokeIT,AdminLiveHttpSmokeIT,SmtpMailpitSmokeIT` | **3 tests PASS**, real HTTP + SMTP/Mailpit |
| `node --test frontend/app.test.cjs frontend/browser.test.cjs frontend/admin.browser.test.cjs` | **68 PASS**: 54 unit + 5 USER Chrome + 9 ADMIN Chrome; 0 skips |
| `frontend/local.e2e.cjs`, Chrome + actual Nginx/backend + disposable DB | **1 PASS**, final backend image giống local runtime |
| Python load-harness unit suite | **35 PASS** trong virtualenv riêng |
| Docker image build | PASS, Java/test compilation và package trong build |
| Compose base + scale + TLS + metrics configuration | PASS parse validation |
| Nginx runtime syntax | PASS; `/admin` giữ port qua relative redirect |
| Python syntax, OpenAPI/harness method–path inventory, YAML files | PASS static checks |
| Diagram source/README Mermaid synchronization và current role consistency | PASS source checks; chưa render mọi định dạng bằng external tools |

Các lần chạy trung gian đã phát hiện stale role-count/OpenAPI assertions, fixture biển số chưa chuẩn hóa và cleanup FK trong tests mới; đã sửa theo behavior/constraints thực tế, không nới lỏng assertions bảo vệ nghiệp vụ. Contract test giữ expected 42 và phát hiện `/error` bị document ngoài business scope; đã sửa source configuration. Browser test ban đầu bị sandbox chặn bind localhost, được chạy lại thành công với quyền phù hợp.

## Real-backend E2E scope

Đã test: ADMIN login/redirect, create catalogue/trip và edit location qua UI; USER registration/OTP/login, bị cấm gọi API ADMIN, giữ chỗ, X, countdown, F5 khôi phục cùng booking, confirm/cancel; ADMIN cancel trip → REFUND_PENDING → recorded REFUNDED. Kiểm tra trip seats restored. Không có console/script/API errors trong browser happy path. Security-negative requests dùng test HTTP client riêng. Không gọi payment provider và không chuyển tiền.

Tất cả mutations của E2E chạy trên database disposable, không phải development database của người dùng. Đây là automated E2E; không đánh dấu Manual E2E PASS thay người dùng.

## Fresh migration và development upgrade

Fresh schema, V16 upgrade và V29→V30 account/session/data conversion được kiểm tra trong Java suite. Fresh dev installation với catalogue/seed được kiểm tra riêng: V30, 32 successful Flyway entries, 13 application tables, ADMIN accounts = 0, USER demo accounts = 151.

Local development target được kiểm tra là `busbooking_dev_fresh` trong Compose PostgreSQL. Đã backup trước upgrade và restore backup vào database disposable để đối chiếu. Không reset/migrate database nào khác.

| Dữ liệu local | Trước | Sau | Kiểm tra |
|---|---:|---:|---|
| Accounts | 153 | 153 | Giữ toàn bộ IDs và immutable fields |
| Bookings | 2.340 | 2.359 | Giữ toàn bộ 2.340 records cũ, IDs, owner/trip references, quantity/price/amount/bookedAt |
| Locations | 16 | 16 | Giữ IDs/data |
| Operators | 12 | 12 | Giữ IDs/data |
| Vehicles | 480 | 480 | Giữ IDs/data |
| Routes | 40 | 40 | Giữ IDs/data |
| Trips | 13.640 | 13.640 | Giữ IDs/route/vehicle/schedule/price |

**19 booking mới là demo records được repeatable dev seed bổ sung khi checksum thay đổi**, không phải Browser E2E ghi vào local DB. Existing records không bị xóa/reset; mutable lifecycle fields có thể tiếp tục được background jobs cập nhật theo nghiệp vụ. Local sau migration: ADMIN 1, USER 152; legacy role và unique index đã bỏ.

Backup và full execution logs được giữ ngoài repository ở thư mục private task `/private/tmp/busbooking-two-role-baseline-20261211/`; backup chứa dữ liệu nên không commit. Kiểm tra preservation không in email/password/hash/token ra báo cáo.

## Local runtime

Backend image đã so khớp với image build cuối: `sha256:a57db8cd31c35dea8ac4eee0ebff256c2eceb1e5029695d10e70014266d07352`. Container backend recreated; không dùng restart để giả định code mới đã nạp. Health `healthy`, management health HTTP 200; USER/ADMIN/shared assets HTTP 200. Read-only Chrome smoke trên local 5173 render 20 chuyến và chuyển GUEST từ /admin tới shared login, không console errors. Database V30, chỉ hai roles.

- USER: http://127.0.0.1:5173/
- ADMIN: http://127.0.0.1:5173/admin.html hoặc `/admin`
- API: http://127.0.0.1:8086/api
- Provisioning/login: [running guide](../06-running-guide.md).

## Bảo toàn working tree và historical evidence

Bốn dirty files ban đầu được snapshot ngoài repo. `frontend/style.css` và `AuthServiceTest.java` giữ nguyên từng byte so với snapshot; `frontend/index.html`/`browser.test.cjs` tích hợp thêm assets/tests mà không bỏ các edits ban đầu. V1–V29 checksums được đối chiếu không đổi. `docs-upstream/`, historical load-result artifacts và Phase 1 baseline không thay đổi. Nội dung gốc của ba Phase 2 historical reports được giữ nguyên, thêm current-context banner riêng.

Danh sách file đầy đủ: [implementation-files.md](implementation-files.md).

## Giới hạn / chưa xác minh

- Full adaptive/load acceptance và benchmarks sau V30 chưa chạy lại; kết quả cũ không đại diện current capacity.
- Postman samples đã cập nhật/parse YAML; chưa claim chạy Postman CLI collection.
- CI workflow đã cập nhật, chưa có GitHub-hosted run vì không push.
- TLS/cloud/scaling runtime, full manual accessibility, Windows/Linux keyboard và thiết bị khác chưa được kiểm thử trong đợt này.
- ADMIN catalogue/trip lists vẫn theo APIs unpaged; dataset lớn có thể cần server pagination trong một thay đổi riêng.
- sessionStorage tokens script-readable; refresh lifecycle còn sliding expiry/multiple adapter transactions; pending TOTP setup chưa có TTL/recovery codes.
- Existing trip create/replacement-time validation chưa yêu cầu mọi departure ở tương lai; USER cancel cutoff hiện áp dụng cả HELD. Lock ordering giữa cancel trip/booking vẫn có retryable-deadlock possibility.
- Bootstrap opt-in chỉ dev/test; production provisioning automation không được triển khai trong scope local này.
