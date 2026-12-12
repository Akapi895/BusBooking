# 4. Truy vết yêu cầu ↔ database

Mỗi yêu cầu chức năng (FR) và quy tắc nghiệp vụ (BR) trong [`01-overview-and-requirements.md`](../../01-overview-and-requirements.md) có phần nào do database bảo đảm, phần nào do code, và test nào chứng minh. Phần cuối đối chiếu SLO hiệu năng trong [`load-tests/config/acceptance.yaml`](../../../load-tests/config/acceptance.yaml).

Ký hiệu: ✅ đáp ứng, có bằng chứng · 🟡 đáp ứng một phần hoặc còn điểm cần theo dõi. Tên test là class trong `src/test/java/com/example/busbooking/`.

## 4.1. Nghiệp vụ

### Tài khoản và xác thực

| Yêu cầu | Database | Code / test | |
|---|---|---|---|
| FR-01, BR-01 đăng ký, email duy nhất, mật khẩu không lưu thô | `uk_users_email`, CHECK email chuẩn hóa (V2); `password` lưu hash | `AuthService`, `BCryptPasswordHasher`; `AuthServiceIntegrationTest.concurrentRegistrationCreatesExactlyOneAccountAndOneMail` | ✅ |
| FR-02, FR-03, BR-03 OTP 6 số, 10 phút, 5 lần sai, chờ 60 giây | `email_verifications` (`code_hash`, `failed_attempts >= 0`, `expires_at > sent_at`); `verification_outbox` (V18); `idx_verification_outbox_due`, `idx_verification_outbox_user_created` (V19) | `AuthServiceIntegrationTest` (`wrongAttemptsPersistAndFiveFailuresBlockEvenCorrectCode`, `expiresExactlyAtTenMinutesWithoutSleeping`, `resendingHasCooldownAndInvalidatesPreviousChallenge`); `VerificationOutboxIntegrationTest` | ✅ |
| FR-04, BR-02 chỉ tài khoản `ACTIVE` đã xác minh được đăng nhập; refresh token; 2FA admin | CHECK `users.status`; `email_verified`; `refresh_tokens` và cột TOTP (V18) | `JwtAuthIntegrationTest`, `AuthServiceTest`, `TotpServiceTest` | ✅ |
| FR-05, FR-08, BR-19 đăng xuất / đổi / đặt lại mật khẩu thu hồi mọi JWT | `users.token_version` (V18, `>= 0`); `refresh_tokens.token_version`, `revoked_at`; `idx_refresh_tokens_user_id` | `CurrentUserLoader`; `JwtAuthIntegrationTest.logoutRevokesEarlierTokensButNotLaterLogins`; `PasswordResetIntegrationTest.codeResetsPasswordOnceAndRevokesEarlierTokens` | ✅ |
| FR-06 quên và đặt lại mật khẩu | `password_resets` (V18), một yêu cầu mỗi user (PK `user_id`) | `PasswordResetIntegrationTest` | ✅ |
| FR-07 xem/cập nhật hồ sơ | Cột `users` (V2) | `ProfileAndRolesIntegrationTest` | ✅ |
| FR-09 kiểm tra quyền, ownership booking | FK `bookings.user_id` | `BookingService.verifyAccess`; `AdminManagementIntegrationTest.bothAdminRolesUseExistingBookingDetailAndCancellationWhileUserOwnershipRemainsEnforced` | ✅ |
| FR-10, BR-04, BR-15 chỉ một `SUPER_ADMIN` | `uk_users_single_super_admin` (V11), CHECK `roles.name` | `ProfileAndRolesIntegrationTest`, `SuperAdminStartupIntegrationTest` | ✅ |

### Tra cứu và đặt vé

| Yêu cầu | Database | Code / test | |
|---|---|---|---|
| FR-11, FR-20 địa điểm | `uk_locations_normalized_identity`, CHECK chuẩn hóa (V12) | `LocationManagementIntegrationTest` | ✅ |
| FR-12 tìm chuyến `SCHEDULED`, còn ghế, chưa khởi hành, phân trang | `idx_trips_bookable_departure`, `idx_trips_bookable_route_departure` (V19), điều kiện partial trùng điều kiện truy vấn | `TripBookingIntegrationTest.tripSearchSupportsFiltersWholeDateAndDetailedResponse`, `pastTripsAreHiddenAndCannotBeBooked`; số đo Q1, Q2 ở [05](05-index-performance.md) | ✅ |
| FR-13 chi tiết chuyến | Chuỗi FK trips → routes → locations, trips → vehicles → bus_operators | `TripBookingIntegrationTest` | ✅ |
| FR-14, BR-11 giữ chỗ `HELD`, lưu giá lúc đặt | `bookings.unit_price`, `total_amount NUMERIC(22,2)` (V17), CHECK `quantity > 0`, `ck_bookings_hold_expiry` | `TripBookingIntegrationTest.bookingLifecyclePersistsValuesProtectsOwnershipAndRestoresSeats` | ✅ |
| FR-15, BR-09, BR-10 không bán vượt ghế, kể cả đồng thời | `chk_trips_available_seats >= 0`; trừ ghế bằng một câu `UPDATE … WHERE available_seats >= ? RETURNING`; `idx_bookings_trip_status` cho đếm ghế | `TripBookingIntegrationTest.concurrentRequestsCannotOversellSeats`, `bookingInsertFailureRollsBackSeatReservation`; `AdminManagementIntegrationTest.twoDifferentUsersCannotBookTheFinalSeat` | ✅ |
| BR-16 `Idempotency-Key` 24 giờ | `booking_idempotency` PK `(user_id, request_key)`, `request_hash`, `expires_at` (V17); `idx_booking_idempotency_expiry` | `TripBookingIntegrationTest.concurrentRetriesReturnTheOriginalBookingAndRejectDifferentPayload` | ✅ |
| FR-16, BR-18 xác nhận trước hạn; hold quá hạn thành `EXPIRED`, trả ghế | Trạng thái `HELD`/`EXPIRED`, `hold_expires_at` (V17); `idx_bookings_hold_expiry` | `TripBookingIntegrationTest.lapsedHoldExpiresReturnsSeatsAndCannotBeConfirmed` | ✅ |
| FR-17 xem booking của mình | `idx_bookings_user_booked_at` (V19), thứ tự trùng `ORDER BY` | Số đo Q3 ở [05](05-index-performance.md) | ✅ |
| FR-18, BR-12 hủy booking, hủy lặp không hoàn ghế lần nữa | CHECK trạng thái; hoàn ghế trong cùng transaction | `TripBookingIntegrationTest.simultaneousCancellationRetriesRestoreSeatsOnlyOnce`, `cancellingAHoldClearsItsExpiry` (M3) | ✅ |
| BR-20 giờ Việt Nam | V20 (dịch dữ liệu cũ, múi giờ mặc định DB); `SET TIME ZONE` mỗi connection | `TripBookingIntegrationTest.tripDepartingWithinTheHourCanBeBookedAndKeepsItsVietnamTime`; `createdVehicleTimestampIsVietnamTime`, `createdOperatorTimestampIsVietnamTime` (M4) | ✅ |

### Quản trị

| Yêu cầu | Database | Code / test | |
|---|---|---|---|
| FR-19, FR-21, FR-22, BR-06, BR-07, BR-08, BR-14 nhà xe, xe, tuyến | `uk_bus_operators_normalized_*`, `uk_vehicles_license_plate`, `uk_routes_origin_destination`, `chk_routes_different_locations`, `chk_vehicles_seat_capacity`; FK không cascade (không xóa vật lý) | `OperatorManagementIntegrationTest`, `VehicleManagementIntegrationTest`, `RouteManagementIntegrationTest`; vi phạm CHECK không còn bị báo là trùng (M2) | ✅ |
| FR-23, BR-17 không xếp một xe chạy hai chuyến trùng giờ | `trips_vehicle_schedule_no_overlap` (GiST, V17) chặn cả khi hai admin lưu đồng thời | `AdminManagementIntegrationTest.sameVehicleCannotRunOverlappingTripsButMayRunBackToBack`; khi chỉ DB chặn được, trả `409` thay vì `500` (`databaseOverlapGuardIsReportedAsATripConflict`, M1) | ✅ |
| FR-23, BR-13 hủy chuyến: `HELD` → `CANCELLED`, `CONFIRMED` → `REFUND_PENDING`, gửi email | Trạng thái và cột `notice_due_at`, `notice_attempts` (V17); `idx_bookings_notice_due`, `idx_bookings_trip_status` | `AdminManagementIntegrationTest.cancellingTripWithBookingsQueuesNoticesAndTracksManualRefunds`; vé thử gửi đủ 8 lần vẫn nằm trong index (xem [03 §3.5](03-code-schema-sync.md#35-ghi-nhận-chưa-sửa)) | 🟡 |
| FR-23 job vòng đời `SCHEDULED → IN_PROGRESS → COMPLETED` | `idx_trips_scheduled_departure`, `idx_trips_in_progress_arrival` | `AdminManagementIntegrationTest.lifecycleCatchesUpAfterMissedDepartureAndArrival`; số đo Q5 | ✅ |
| FR-24 admin xem booking, ghi nhận hoàn tiền | `refunded_at`; lọc theo user/chuyến dùng index V19 | `AdminManagementIntegrationTest.adminBookingListIncludesMultipleUsersAndCombinesFiltersWithoutSecrets`; không lọc hoặc lọc theo trạng thái quét bảng (A1 46 ms, A2 19 ms), dưới ngưỡng | 🟡 |
| FR-23 admin xem danh sách chuyến | Không có index riêng; lọc theo tuyến/ngày/trạng thái 5–13 ms | `GET /api/admin/trips` không lọc không phân trang: trả toàn bộ chuyến (xem [05 §5.4](05-index-performance.md#54-truy-vấn-quản-trị-và-kiểm-tra-khóa-ngoại)) | 🟡 |

## 4.2. Hiệu năng

SLO trong `acceptance.yaml`: p95 mỗi endpoint đọc ≤ **300 ms**, p95 ghi ≤ **500 ms**, tỉ lệ lỗi ngoài dự kiến ≤ **0,1%**, không vi phạm dữ liệu. `01-overview-and-requirements.md` mục 1.7 không đặt con số riêng.

**Ở mức truy vấn** ([05](05-index-performance.md)): mọi truy vấn trong luồng khách và job nền chạy dưới 1 ms với index V19 ở 50.000 chuyến/200.000 vé, trừ job hết hạn giữ ghế khi 2.240 hold hết hạn cùng lúc (364 ms, một lần mỗi 15 giây). Truy vấn quản trị và kiểm tra khóa ngoại dưới 50 ms.

**Ở mức API (Locust ngắn):** xem mục 4.3. Ở 40 user đạt; ở 100 user vượt SLO vì độ trễ `fsync` của volume Docker Desktop: 🟡.

## 4.3. Lượt tải ngắn so với SLO

Ngày 09/12/2026, một backend từ `compose.yaml` (profile `dev`, DB seed mới V1–V20, khoảng 2.300 booking), Locust qua [`run_soak.py`](../../../load-tests/scripts/run_soak.py) (tìm chuyến, xem vé, giữ → xác nhận → hủy; nghỉ 0,2–0,6 giây). Generator, backend và PostgreSQL chạy chung một máy Windows; không chạy Prometheus. Đây là **smoke so với SLO**, không thay bộ nghiệm thu đầy đủ (50.000 chuyến, nhiều backend).

| Endpoint, p95 | 40 user, 3 phút | 100 user, 5 phút | SLO |
|---|---:|---:|---:|
| `GET /api/trips?filter` | 99 ms | 470 ms | ≤ 300 ms |
| `GET /api/users/me/bookings` | 94 ms | 460 ms | ≤ 300 ms |
| `POST /api/bookings` | 420 ms | 690 ms | ≤ 500 ms |
| `POST /api/bookings/{id}/confirm` | 440 ms | 700 ms | ≤ 500 ms |
| `DELETE /api/bookings/{id}` | 450 ms | — | ≤ 500 ms |
| Thông lượng | 88 req/s | 172 req/s | |
| Lỗi ngoài dự kiến | 0 / 15.844 | 0 / 51.520 | ≤ 0,1% |
| Đối soát ghế, tiền, hold quá hạn | PASS | PASS | PASS |

`POST /api/bookings` trả `503` cho khoảng 2.100 request ở lượt 100 user: đó là giới hạn số request đặt vé đồng thời của backend, nằm trong mã trạng thái dự kiến của harness.

**Kết luận:**

- Ở 40 user mọi endpoint đạt SLO.
- Ở 100 user cả đọc lẫn ghi vượt SLO, nhưng nguyên nhân là môi trường, không phải schema:
  - Một lần commit trên volume Docker Desktop (WSL2) mất khoảng **140 ms** vì `fsync`. Đo trực tiếp bằng `INSERT` một dòng: 135–144 ms; cùng lệnh với `synchronous_commit = off` chỉ 0,2–0,4 ms.
  - Mỗi lượt đặt vé có hai commit (giữ chỗ, xác nhận), nên giữ connection lâu. Pool Hikari 10 connection vì vậy thành nút cổ chai, và request đọc phải xếp hàng chờ connection.
  - Lúc tải, CPU của máy chỉ ở mức 10–20%. Lúc rảnh, tìm chuyến mất khoảng 6 ms và đặt vé khoảng 160 ms.
- Truy vấn SQL vẫn dưới 1 ms (mục 5.2), nên ở tầng DB không có gì để thêm index. Muốn kết luận về SLO ở 100 user cần chạy lại bộ nghiệm thu trên PostgreSQL có đĩa thật (Neon hoặc máy Linux), không phải volume Docker Desktop.
