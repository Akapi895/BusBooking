# 5. Index và hiệu năng truy vấn

Mỗi index Phase 2 phục vụ truy vấn nào, nhanh hơn bao nhiêu khi đo thật, đánh đổi gì khi ghi, và những truy vấn còn lại (trang quản trị, kiểm tra khóa ngoại) có cần thêm index không.

## 5.1. Danh mục index

**Upstream (V1–V16)** chỉ có index do PK/UNIQUE sinh ra: các `*_pkey`, `uk_users_email`, `uk_users_single_super_admin` (partial), `uk_locations_normalized_identity`, `uk_bus_operators_normalized_name/email`, `uk_vehicles_license_plate`, `uk_routes_origin_destination`, `uk_bookings_code`, `uk_roles_name`. V14/V15 từng thêm bốn index FK (`routes.destination_id`, `trips.route_id`, `vehicles.operator_id`, `trips.vehicle_id`) nhưng V16 bỏ cả bốn. Mọi truy vấn lọc `trips` hoặc `bookings` theo cột không thuộc khóa đều quét toàn bảng.

**Hiện tại** thêm 13 index trong V19, mỗi index gắn với một truy vấn của ứng dụng:

| Index | Định nghĩa | Truy vấn dùng nó | Yêu cầu |
|---|---|---|---|
| `idx_trips_bookable_departure` | `trips (departure_time, id) WHERE status = 'SCHEDULED' AND available_seats > 0` | Danh sách chuyến công khai không lọc tuyến (`SpringDataTripRepository.searchFiltered`) | FR-12 |
| `idx_trips_bookable_route_departure` | `trips (route_id, departure_time, id)`, cùng điều kiện | Tìm chuyến theo điểm đi, điểm đến và ngày | FR-12 |
| `idx_trips_scheduled_departure` | `trips (departure_time) WHERE status = 'SCHEDULED'` | Job vòng đời (`advanceLifecycle`, 30 giây/lần): chuyến tới giờ chạy | FR-23 |
| `idx_trips_in_progress_arrival` | `trips (arrival_time) WHERE status = 'IN_PROGRESS'` | Job vòng đời: chuyến tới giờ đến | FR-23 |
| `idx_bookings_user_booked_at` | `bookings (user_id, booked_at DESC, id DESC)` | "Vé của tôi", mới nhất trước, phân trang; admin lọc theo user | FR-17, FR-24 |
| `idx_bookings_trip_status` | `bookings (trip_id, status)` | Đếm ghế đã bán (`countSeats`, `countUserSeats`) khi đặt vé, sửa xe, hủy chuyến; `cancelTripHolds`; `markTripRefundPending`; admin lọc theo chuyến | FR-14, FR-15, FR-23, FR-24 |
| `idx_bookings_hold_expiry` | `bookings (hold_expires_at) WHERE status = 'HELD'` | Job hết hạn giữ ghế (`expireHolds`, 15 giây/lần) | FR-16, BR-18 |
| `idx_bookings_notice_due` | `bookings (notice_due_at) WHERE notice_due_at IS NOT NULL` | Worker email hủy chuyến (`TripCancellationNotices`, `FOR UPDATE SKIP LOCKED`) | BR-13 |
| `idx_booking_idempotency_expiry` | `booking_idempotency (expires_at)` | Dọn key hết hạn | BR-16 |
| `idx_verification_outbox_due` | `verification_outbox (next_attempt_at, id) WHERE finished_at IS NULL` | Worker gửi OTP: lấy việc tới hạn chưa xong | FR-02, FR-03 |
| `idx_verification_outbox_user_created` | `verification_outbox (user_id, created_at DESC)` | Kiểm tra thời gian chờ 60 giây khi gửi lại mã | BR-03 |
| `idx_refresh_tokens_user_id` | `refresh_tokens (user_id)` | Thu hồi mọi refresh token của một user | BR-19 |
| `idx_refresh_tokens_expires_at` | `refresh_tokens (expires_at)` | Dọn token hết hạn | |

Exclusion constraint `trips_vehicle_schedule_no_overlap` tạo thêm một index GiST trên `(vehicle_id, tsrange(departure_time, arrival_time)) WHERE status <> 'CANCELLED'`. Kiểm tra trùng lịch trước khi lưu chuyến (`hasOverlappingTrip`) cũng dùng index này.

### Ba kỹ thuật

1. **Partial index.** Index chỉ chứa những dòng truy vấn cần (`WHERE status = 'HELD'`, `WHERE notice_due_at IS NOT NULL`…). Trên DB đo ở mục 5.2, `idx_bookings_hold_expiry` chỉ 144 kB và `idx_bookings_notice_due` 16 kB, trong khi bảng `bookings` nặng 29 MB. Điều kiện của index phải khớp điều kiện trong truy vấn thì PostgreSQL mới dùng được.
2. **Thứ tự cột trùng `ORDER BY`.** `(…, departure_time, id)` và `(user_id, booked_at DESC, id DESC)` đã sắp sẵn đúng thứ tự trang cần trả về. PostgreSQL đọc 20 dòng đầu rồi dừng (`Limit` → `Index Scan`), không phải đọc mọi dòng khớp rồi sắp xếp.
3. **Cột lọc bằng đứng trước cột khoảng.** Trong `(route_id, departure_time, id)`, `route_id` lọc bằng nên đứng trước, còn `departure_time` lọc theo khoảng ngày nên đứng sau. Tương tự cho `(trip_id, status)`.

## 5.2. Truy vấn của khách và job nền: có và không có index Phase 2

**Môi trường:** PostgreSQL 16 trong Docker trên một máy Windows. DB scratch dựng từ V1–V20, nạp dữ liệu demo và [`load-tests/sql/scale-explain-data.sql`](../../../load-tests/sql/scale-explain-data.sql): 49.640 chuyến (38.868 còn bán), khoảng 202.000 vé, trong đó 3.973 vé `HELD` (khoảng 2.240 đã quá hạn). Bảng `trips` 4,9 MB, `bookings` 29 MB. Mức dữ liệu này tương đương fixture nghiệm thu (`acceptance.yaml`: 50.000 chuyến).

**Cách đo:** [`explain-phase2-indexes.sql`](../../../load-tests/sql/explain-phase2-indexes.sql) chạy các truy vấn bằng `EXPLAIN (ANALYZE, BUFFERS)`, viết lại đúng như SQL ứng dụng sinh ra. Mỗi lượt gồm một lần có index Phase 2 và một lần `DROP INDEX` các index đó trong cùng transaction (tức bộ index upstream) rồi `ROLLBACK`; có lượt làm nóng cache trước. 4 lượt, ghi trung vị (thấp nhất–cao nhất).

| Truy vấn | Có index Phase 2 | Chỉ index upstream | Nhanh hơn | Page đọc (lượt 3) |
|---|---:|---:|---:|---:|
| Q1 tìm chuyến theo tuyến và ngày | 0,35 ms (0,33–0,50) | 6,4 ms (5,7–7,6) | ~18× | 72 → 955 |
| Q2 danh sách chuyến, trang đầu | 0,57 ms (0,53–0,62) | 80 ms (64–102) | ~140× | 192 → 925 |
| Q3 vé của tôi, trang đầu | 0,08 ms (0,07–0,13) | 19 ms (18–19,5) | ~230× | 12 → 4.247 |
| Q4 đếm ghế đã bán của một chuyến | 0,16 ms (0,12–0,33) | 27 ms (26–29) | ~170× | 19 → 4.163 |
| Q5 job vòng đời chuyến | 0,6 ms (0,13–0,71) | 9,1 ms (8,2–9,7) | ~15× | 145 → 1.044 |
| Q7 worker email hủy chuyến | 0,98 ms (0,86–1,09) | 33 ms (31–35) | ~33× | 540 → 4.200 |
| Q6 job hết hạn giữ ghế (2.240 hold cùng hết hạn) | 364 ms (279–1.209) | 164 ms (159–169) | chậm hơn ~2× | xem 5.3 |

**Kế hoạch thực thi thay đổi thế nào**

- **Q2.** Không có index: `Seq Scan` cả 49.640 chuyến, rồi `top-N heapsort` 38.868 dòng chỉ để lấy 20. Có index: `Index Scan using idx_trips_bookable_departure` đọc đúng 20 dòng rồi dừng.
- **Q3, Q4, Q7.** Không có index: `Parallel Seq Scan` trên 200.000 vé. Có index: đọc thẳng các dòng của user hoặc chuyến đó (12–19 page so với hơn 4.000 page).
- **Q1.** Không có index: `Seq Scan` trên `trips` để lấy 396 chuyến của tuyến. Có index: `Bitmap Index Scan` trên `idx_trips_bookable_route_departure`. Vẫn còn bước `Sort` vì kết quả ít dòng nên planner chọn bitmap.
- **Q5.** Không có index: quét 49.640 chuyến mỗi 30 giây. Có index: `BitmapOr` của hai partial index, gần như không đọc gì khi không có chuyến nào tới mốc.

## 5.3. Chi phí khi ghi (Q6)

Index không miễn phí. Bước *tìm* hold quá hạn của Q6 nhanh hơn rõ (`Bitmap Index Scan` khoảng 3 ms so với `Seq Scan` 34 ms), nhưng Q6 còn sửa 2.240 vé và cộng ghế cho 2.171 chuyến:

- Đổi `status` của vé phải cập nhật mọi index trên `bookings`, vì `status` nằm trong `idx_bookings_trip_status`.
- Đổi `available_seats` của chuyến phải cập nhật các index của `trips`, vì cột này nằm trong điều kiện của hai partial index tìm chuyến; khi đó PostgreSQL không dùng được HOT update.

| Thao tác trên 2.000 dòng | Có index | Không có index |
|---|---:|---:|
| Đổi trạng thái vé | 59–100 ms | 40–51 ms |
| Cộng ghế cho chuyến | 129–237 ms | 85–104 ms (bỏ hai partial index tìm chuyến) |

Khi chạy thật, job hết hạn chạy mỗi 15 giây và mỗi lần chỉ gặp vài hold; 2.240 hold cùng hết hạn chỉ là trường hợp dồn của dữ liệu thử. Phần ghi thêm này nhỏ so với lợi ích ở các truy vấn đọc chạy liên tục (Q1–Q4). Đánh đổi này là lý do không thêm index cho truy vấn hiếm (mục 5.4).

## 5.4. Truy vấn quản trị và kiểm tra khóa ngoại

Những truy vấn này không có index Phase 2 riêng. Đo để quyết định có cần migration V21 không.

**Ngưỡng:** thêm index nếu một truy vấn quá **50 ms** ở mức dữ liệu nghiệm thu (khoảng 1/6 ngân sách p95 đọc 300 ms), hoặc nằm trong job hay giao dịch ghi chạy thường xuyên.

**Cách đo:** [`explain-admin-and-fk-queries.sql`](../../../load-tests/sql/explain-admin-and-fk-queries.sql) trên cùng DB scratch. Mỗi truy vấn được `PREPARE` (ứng dụng dùng prepared statement) và chạy với *custom plan* (planner biết tham số) lẫn *generic plan* (kế hoạch dùng chung PostgreSQL có thể chuyển sang sau vài lần gọi). 3 lượt, ghi trung vị. Với `EXISTS`, đo trường hợp xấu nhất là không có dòng nào khớp.

| # | Truy vấn | Custom plan | Generic plan | Kế hoạch |
|---|---|---:|---:|---|
| A1 | Admin xem booking, không lọc, trang đầu | 46 ms | 43 ms | `Parallel Seq Scan` + `top-N heapsort` trên 200.000 vé |
| A2 | Admin lọc booking theo trạng thái | 19 ms | 23 ms | `Parallel Seq Scan` + sort |
| A3 | Admin lọc booking theo chuyến | 0,17 ms | 20 ms | Custom: `idx_bookings_trip_status`; generic: quét bảng |
| A4 | Admin lọc booking theo user | 0,07 ms | 19 ms | Custom: `idx_bookings_user_booked_at`; generic: quét bảng |
| A5 | Admin xem chuyến của một tuyến (mọi trạng thái, 1.234 dòng) | 6,2 ms | 7,8 ms | `Seq Scan trips` + sort |
| A6 | Admin xem chuyến trong một ngày (480 dòng) | 5,1 ms | 7,2 ms | `Seq Scan trips` + sort |
| A7 | Admin lọc chuyến `CANCELLED` (1.506 dòng) | 9,4 ms | 13 ms | `Seq Scan trips` + sort |
| F1 | Tuyến có chuyến nào không (khi sửa tuyến) | 2,8 ms | 3,1 ms | `Seq Scan trips` |
| F2 | Tuyến có chuyến đang hoạt động không | 6,8 ms | 7,9 ms | `Seq Scan trips` |
| F3 | Xe có chuyến nào không (khi sửa xe) | 3,1 ms | 3,6 ms | `Seq Scan trips` (không dùng được index GiST partial vì không lọc `status`) |
| F4 | Xe có chuyến đang hoạt động không | 0,07 ms | 0,09 ms | Index GiST của exclusion constraint |
| F5 | Nhà xe còn xe hoặc chuyến đang hoạt động không | 0,18 ms | 23 ms | Custom: GiST; generic: quét `trips` |
| F6 | Kiểm tra trùng lịch xe khi lưu chuyến | 0,26 ms | 0,23 ms | Index GiST của exclusion constraint |

**Quyết định: không thêm V21.** Không truy vấn nào vượt 50 ms, và chúng chỉ chạy khi admin mở trang hoặc sửa danh mục, không nằm trong luồng của khách hay job nền. Thêm index cho chúng sẽ làm mọi lần đặt vé, hủy vé và job hết hạn ghi thêm index (mục 5.3) để đổi lấy vài chục mili giây ở thao tác hiếm.

**Theo dõi:**

- **A1** (46 ms) tăng tuyến tính theo số vé: khoảng 230 ms ở 1 triệu vé. Nếu bảng `bookings` lớn tới mức đó, cân nhắc index `bookings (booked_at DESC, id DESC)` và đo lại chi phí ghi.
- **Generic plan** của A3, A4, F5 mất index vì bộ lọc dạng `(:skip = true OR cột = :giá_trị)` chỉ được rút gọn khi planner biết tham số. Ở chế độ mặc định (`plan_cache_mode = auto`), PostgreSQL chỉ chuyển sang generic plan khi nó không đắt hơn custom plan, nên các truy vấn này thường giữ custom plan. Trường hợp xấu nhất vẫn dưới 25 ms.
- **`GET /api/admin/trips` không lọc không phân trang:** trả cả 49.640 chuyến; riêng DB mất khoảng 153 ms (sort tràn ra đĩa 24 MB), chưa kể dựng JSON khoảng 23 MB như danh sách công khai trước Phase 2. Index không sửa được việc này; cần phân trang API (thay đổi hợp đồng API), nên chưa làm trong đợt này.

## 5.5. Giới hạn của phép đo

- Một máy, 3–4 lượt; thời gian dưới 1 ms dao động theo lần chạy.
- Các bảng `verification_outbox`, `refresh_tokens`, `booking_idempotency` gần như rỗng trong DB scratch nên không đo; truy vấn của chúng đều đi theo PK hoặc index V19 (xem [03](03-code-schema-sync.md)).
- Neon chạy PostgreSQL 18 và có độ trễ mạng; số ở đây chỉ so các bộ index trên cùng một máy.
