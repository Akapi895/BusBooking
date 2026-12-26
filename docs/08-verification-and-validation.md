# 8. Kiểm chứng và đánh giá (Verification and Validation)

- [8.1. Chiến lược kiểm chứng (Verification Strategy)](#81-chiến-lược-kiểm-chứng-verification-strategy)
- [8.2. Kiểm chứng kiến trúc (Architecture Verification)](#82-kiểm-chứng-kiến-trúc-architecture-verification)
- [8.3. Đánh giá hiệu năng (Performance Evaluation)](#83-đánh-giá-hiệu-năng-performance-evaluation)
- [8.4. Ma trận nghiệm thu ASR (ASR Acceptance Matrix)](#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
- [8.5. Giới hạn đánh giá (Evaluation Limitations)](#85-giới-hạn-đánh-giá-evaluation-limitations)

## 8.1. Chiến lược kiểm chứng (Verification Strategy)

**8/8 ASR đạt trong phạm vi đo.** Bằng chứng đến từ kiểm thử tự động, diễn tập sự cố và kiểm tải trên nhiều phiên bản và môi trường.

| Phương pháp | Câu hỏi kiểm chứng | Bằng chứng |
|---|---|---|
| Kiểm thử tự động | API, nghiệp vụ và dữ liệu có tuân thủ hợp đồng? | [CI tại `1d45844`](../src/test/README.md#ci-trên-nhánh-dev) đạt 3/3 tác vụ. [Hướng dẫn chạy lại](../src/test/README.md#chạy-lại-các-kiểm-tra-tự-động). |
| Kiểm tra cấu trúc | Các phụ thuộc giữa module có đúng quy định? | [Spring Modulith, ArchUnit và kiểm tra JAR](../src/test/README.md#kiểm-tra-ranh-giới-9-module). |
| Diễn tập local | Mất kết nối hoặc dừng một JVM có làm sai dữ liệu? | [Phiên và phục hồi](../src/test/README.md#kiểm-thử-phục-hồi-và-phiên-đăng-nhập-cục-bộ), [chuyển phiên bản](../src/test/README.md#chuyển-phiên-bản-và-phục-hồi-cục-bộ). |
| Kiểm tải trên Kaggle | Phase 2 đáp ứng SLO nào và thay đổi ra sao so với Phase 1? | [Kế hoạch và SLO](../load-tests/TEST-PLAN.md) · [Kết quả S1–S8](../load-tests/RESULTS.md). |

### Quy tắc nghiệm thu

| Trạng thái tiêu chí | Quy tắc chấm |
|---|---|
| Đạt | Có phép kiểm chứng đúng điều kiện và kết quả đạt yêu cầu. |
| Không đạt | Đã chạy đúng điều kiện và quan sát thấy vi phạm. |
| Chưa kiểm chứng | Chưa đo, thiếu đối chứng cần thiết hoặc chưa đủ phạm vi. |
| Không áp dụng | Nằm ngoài phạm vi đã thống nhất. Phải ghi lý do và loại khỏi kết luận. |

**Kết luận theo ASR.** Tất cả tiêu chí áp dụng phải đạt để kết luận **Đạt trong phạm vi đo**. Một tiêu chí không đạt làm ASR không đạt. Nếu chỉ còn thiếu bằng chứng, kết luận **Một phần**. Không cộng điểm giữa các tiêu chí hoặc ghép kết quả nhiều JAR thành chứng nhận cho một bản phát hành.

## 8.2. Kiểm chứng kiến trúc (Architecture Verification)

| [Động lực thiết kế](02-architecture-drivers.md#21-ba-động-lực-thiết-kế-design-drivers) | Bằng chứng chính | Giới hạn kết luận |
|---|---|---|
| Hotspot Booking | ASR-01, ASR-02 · Đối soát ghế và vé, đo độ trễ chuyến thường trong S2. | S2 đánh giá tranh chấp trên một chuyến sau khi làm nóng. |
| Peak Load Handling | ASR-03, ASR-05 · S1 đo tải cố định, S8 đo khả năng mở rộng, S7 đo phục hồi. | S7 vượt SLO đọc tại đỉnh, phục hồi trong 7–9 giây. S6 đạt ở 264 VU và vượt SLO ở 277 VU. |
| Architecture Evolution | ASR-07 · Kiểm tra ranh giới module và phạm vi thay đổi mã nguồn. | Kết quả chỉ áp dụng cho các thay đổi đã kiểm thử. |

[Security](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements) được kiểm chứng qua ASR-04 và ASR-08. ASR-06 đánh giá riêng độ tin cậy của thông báo.

### Bằng chứng theo cơ chế

| Cơ chế | Kết quả quan sát |
|---|---|
| [Ranh giới module](../src/test/README.md#kiểm-tra-ranh-giới-9-module) | Nhận diện đủ 9 module. Kiểm tra 375 lớp trong JAR `9a6b0ab6` không phát hiện tham chiếu trái phép. |
| [Hợp đồng API](../src/test/README.md#hợp-đồng-openapi-của-luồng-xác-thực) | Đối chiếu 5 luồng xác thực với OpenAPI. Kiểm tra riêng [giới hạn thân yêu cầu HTTP](../src/test/README.md#giới-hạn-thân-yêu-cầu-http). |
| [Giao dịch đặt vé](../src/test/README.md#đặt-vé-và-quản-lý-chuyến) | Kiểm tra giữ ghế, gửi lại yêu cầu và hủy chuyến. [Truy vết 26 FR và 20 BR](../src/test/README.md#truy-vết-yêu-cầu-đến-dữ-liệu) đến dữ liệu và [ràng buộc schema](../src/test/README.md#đối-chiếu-java-với-schema). |
| [Phiên và hạn mức](../src/test/README.md#email-xác-thực-và-giới-hạn-tần-suất) | Hai JVM cùng từ chối phiên đã thu hồi. Hai backend dùng chung hạn mức Redis trả 429 khi vượt ngưỡng. |
| [Mất kết nối PostgreSQL](../src/test/README.md#kiểm-thử-phục-hồi-và-phiên-đăng-nhập-cục-bộ) | 13/13 yêu cầu trả 503 kèm `Retry-After: 1`. Đối soát sau phục hồi không ghi nhận mất vé hay trừ ghế hai lần. |
| [Mất một instance](../src/test/README.md#mất-một-instance-khi-hai-jvm-đang-phục-vụ) | JVM còn lại tiếp tục nhận đặt vé trong 3/3 lượt thử. Bộ kiểm thử gọi trực tiếp từng JVM. |
| [Hàng đợi email](../src/test/README.md#xử-lý-bất-đồng-bộ-và-phục-hồi) | Mailpit nhận đủ 60 thư sau khi gửi lại 10 thư. Tác vụ chưa rõ kết quả SMTP cần đối soát. |
| [Chuyển phiên bản](../src/test/README.md#chuyển-phiên-bản-và-phục-hồi-cục-bộ) | Khôi phục theo cặp ứng dụng và DB bảo toàn giao dịch. [Quay lui riêng JAR](../src/test/README.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) gặp lỗi checksum Flyway. |
| [Nhật ký kiểm toán](../src/test/README.md#tính-toàn-vẹn-của-nhật-ký-kiểm-toán) | Kiểm tra quyền truy cập, thời hạn lưu 90 ngày và tính toàn vẹn sau phục hồi. |

## 8.3. Đánh giá hiệu năng (Performance Evaluation)

[So sánh Phase 1 `97886a6` và Phase 2 `370ee33`](../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) có **50/60 cặp hợp lệ**, đối soát DB đạt **140/140**. Phase 1 dừng sớm ở cả 10 vòng Peak.

- So sánh đặt vé giữa hai phiên bản đo đến `CONFIRMED`. Nghiệm thu giữ ghế trên Phase 2 đo đến `HELD`.
- Tỷ lệ thay đổi P95 dưới đây là trung bình theo cặp. [Báo cáo chi tiết](../load-tests/RESULTS.md) ghi độ lệch chuẩn mẫu, phiên bản và dữ liệu từng lượt.

| Kịch bản | Kết luận chính |
|---|---|
| [S1 · Tải cố định](../load-tests/RESULTS.md#tải-cố-định-trên-phase-2) | P95 đặt vé giảm 23,2% ở High nhưng tăng 11,1% ở Normal. Peak thiếu đối chứng. |
| [S2 · Tranh ghế](../load-tests/RESULTS.md#giữ-ghế-trên-chuyến-thường-asr-02) | P95 đặt vé chuyến thường giảm 84,4%. Đo riêng bước giữ ghế đạt 3/3 cặp ASR-02. |
| [S3 · Đọc và ghi hỗn hợp](../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) | P95 tìm chuyến giảm 76,8%, đặt vé giảm 25,2%. Không phát hiện dữ liệu cũ trong mẫu đọc sau xác nhận. |
| [S4 · Hành trình USER](../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) | P95 toàn hành trình ở High giảm 37,5%. |
| [S5 · Độ bền](../load-tests/RESULTS.md#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) | 60 phút ở 171 người dùng ảo (VU), không ghi nhận lỗi ngoài dự kiến. |
| [S6 · Ngưỡng tải](../load-tests/RESULTS.md#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) | 264 VU đạt 3/3 lượt. 277 VU vượt SLO cả 3 lượt. |
| [S7 · Tải đột biến](../load-tests/RESULTS.md#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) | P95 đọc vượt SLO tại đỉnh. Cả 3 lượt phục hồi trong 7–9 giây. |
| [S8 · Khả năng mở rộng](../load-tests/RESULTS.md#s8--khả-năng-mở-rộng) | Phiên đầy đủ đạt 23/24 lượt, có 130 phản hồi 503 trước cửa sổ đo. [Chạy riêng 20 lượt giữ ghế/s](../load-tests/RESULTS.md#khả-năng-mở-rộng-theo-giao-dịch-transaction-scalability-ở-20-lượt-giữ-ghếs) đạt 3/3. |

**ASR-03.4** đủ bằng chứng theo từng mức tải trên cùng JAR. Phiên S8 đầy đủ vẫn chưa đạt `SCALABILITY_PASS`.

<details>
<summary>Sáu tài liệu tham chiếu về kiểm tải</summary>

**[Nguồn tham chiếu kiểm tải](../load-tests/TEST-PLAN.md#1-tổng-quan)**

- **Quy trình và thiết kế** · [ISO/IEC/IEEE 29119-2:2021](https://www.iso.org/standard/79428.html) · [ISO/IEC/IEEE 29119-3:2021](https://www.iso.org/standard/79429.html) · [ISTQB CT-PT v1.0](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=33)
- **Đo lường và so sánh** · [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html) · [ISO/IEC 25023:2016](https://www.iso.org/standard/35747.html) · [ISO/IEC 14756:1999](https://www.iso.org/standard/25492.html)

</details>

## 8.4. Ma trận nghiệm thu ASR (ASR Acceptance Matrix)

**30/30 tiêu chí đạt trong phạm vi đo.** Mã `01.2` là tiêu chí thứ hai của ASR-01.

| Yêu cầu | Đạt | Phạm vi kiểm chứng |
|---|:---:|---|
| [`ASR-01`](02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch) · Toàn vẹn giao dịch | 4/4 | PostgreSQL khởi động lại với dữ liệu còn nguyên. Mất lưu trữ thuộc ASR-05. |
| [`ASR-02`](02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) · Cô lập chuyến nóng | 2/2 | Một JVM sau 30 giây tải Normal. |
| [`ASR-03`](02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) · Đáp ứng và mở rộng | 4/4 | S8 trên `370ee33` đạt 23/24 lượt. Mức 20 lượt giữ ghế/s đạt 3/3 trong phiên riêng. |
| [`ASR-04`](02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) · Xác thực và truy cập | 4/4 | Phiên trên hai JVM và hạn mức Redis được kiểm tra riêng. |
| [`ASR-05`](02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi) · Chịu lỗi và phục hồi | 5/5 | Hai JVM dùng chung PostgreSQL trên một máy. Chưa đo chuyển hướng tự động qua bộ cân bằng tải. |
| [`ASR-06`](02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo) · Độ tin cậy của thông báo | 4/4 | Đến khi SMTP thử nghiệm nhận thư. |
| [`ASR-07`](02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) · Thay đổi và tích hợp | 4/4 | Đổi cấu hình và SMTP, chuyển dữ liệu giữa hai lịch sử Flyway. |
| [`ASR-08`](02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) · Kiểm toán và bảo vệ dữ liệu | 3/3 | Quyền audit và bản sao mã hóa trong môi trường thử nghiệm local. |

**Phạm vi AC-06** — S8 đo từng JVM. Các ca 04.3 và 05.4 dùng hai JVM để kiểm tra hiệu lực phiên và tính toàn vẹn giao dịch khi mất một instance. Chưa đo thông lượng khi tăng số instance.

<details>
<summary>ASR-01 đến ASR-03 · Giao dịch và hiệu năng</summary>

| Mã | Tiêu chí nghiệm thu | Kết quả | Bằng chứng và giới hạn |
|---|---|---|---|
| 01.1 | Không bán vượt ghế hoặc tạo vé trùng. Vé, tồn ghế và khóa chống trùng cùng ghi hoặc cùng hoàn tác. | Đạt | [42/42 lượt đối soát](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/reconciliation.csv). [Chờ khóa và mất phản hồi](../src/test/README.md#đặt-vé-và-quản-lý-chuyến) cho hai kết quả khác nhau trước và sau commit. |
| 01.2 | Giữ giá và điều kiện hủy đã chốt. Hết hạn hoặc hủy chỉ trả ghế một lần. Từ chối xác nhận quá hạn kể cả khi worker chưa chạy. | Đạt | [TripBookingIntegrationTest](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) kiểm tra xác nhận, hủy lặp và tranh chấp với job hết hạn. |
| 01.3 | Hủy chuyến cập nhật vé, ghế và trạng thái hoàn tiền trong cùng giao dịch. | Đạt | [Quản lý chuyến](../src/test/README.md#đặt-vé-và-quản-lý-chuyến), [AdminManagementIntegrationTest](../src/test/java/com/example/busbooking/integration/AdminManagementIntegrationTest.java) và [hoàn tác khi ghi thông báo lỗi](../src/test/README.md#kiểm-thử-phục-hồi-và-phiên-đăng-nhập-cục-bộ). |
| 01.4 | Khởi động lại API hoặc PostgreSQL vẫn giữ vé đã xác nhận. Thử lại trong 24 giờ trả vé cũ. | Đạt | [Thử nghiệm phục hồi local](../src/test/README.md#kiểm-thử-phục-hồi-và-phiên-đăng-nhập-cục-bộ) đối soát mã vé, chủ vé, giá, số ghế và khóa trước và sau mỗi lần khởi động lại. |
| 02.1 | Cả 3 cặp giữ đủ 20/20 ghế thường ở từng nhóm, P95 đến HELD ≤ 500 ms, lỗi ngoài dự kiến ≤ 0,1%. | Đạt | [S2](../load-tests/RESULTS.md#giữ-ghế-trên-chuyến-thường-asr-02) có P95 cao nhất 391,49 ms khi thêm 160 yêu cầu tranh 40 ghế. |
| 02.2 | Phân biệt hết ghế với quá tải tạm thời, cho phép thử lại và đối soát tồn ghế. | Đạt | [S2 theo cặp](../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) bán đủ 40 ghế, 120 kết quả hết ghế. [Từ chối tạm thời](../src/test/README.md#đặt-vé-và-quản-lý-chuyến) trả 503 và Retry-After. |
| 03.1 | P95 tìm chuyến, chi tiết và địa điểm ≤ 300 ms, giữ ghế thường ≤ 500 ms, lỗi ngoài dự kiến ≤ 0,1% từng thao tác. | Đạt | [Tải cố định](../load-tests/RESULTS.md#tải-cố-định-trên-phase-2) đạt 12/12 lượt S1 và S2. |
| 03.2 | P95 đăng nhập, xác nhận và hủy ≤ 500 ms, lỗi ngoài dự kiến ≤ 0,1% từng thao tác. | Đạt | [720/720 đăng nhập](../load-tests/RESULTS.md#kiểm-chứng-quyết-định-kiến-trúc). [S4 High](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/phase2.csv) hoàn tất 1.000/1.000 hành trình, P95 cao nhất trong 10 vòng khi xác nhận 13,09 ms, khi hủy 15,19 ms. |
| 03.3 | Đọc lại đúng vé, lịch sử và tồn ghế sau xác nhận hoặc hủy. | Đạt | [S3 và S4](../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) không ghi nhận mẫu sai trong phạm vi đo. |
| 03.4 | Kiểm tra tải thực phát và SLO theo User, Transaction và Data trên cùng bản. | Đạt | [S8](../load-tests/RESULTS.md#s8--khả-năng-mở-rộng) đạt 23/24. [Phiên riêng](../load-tests/RESULTS.md#khả-năng-mở-rộng-theo-giao-dịch-transaction-scalability-ở-20-lượt-giữ-ghếs) đạt 3/3 cùng JAR, đủ tải và đối soát khớp. Lỗi khởi động được báo riêng. |

</details>

<details>
<summary>ASR-04 đến ASR-06 · Xác thực, phục hồi và thông báo</summary>

| Mã | Tiêu chí nghiệm thu | Kết quả | Bằng chứng và giới hạn |
|---|---|---|---|
| 04.1 | Chặn truy cập sai vai trò, sai chủ vé và ADMIN chưa bật 2FA. Phiên cũ mất hiệu lực sau khôi phục 2FA. | Đạt | [Phân quyền và thiết lập ADMIN](../src/test/README.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị), [ma trận API](05-api-design.md#ma-trận-quyền-tổng-quát) và kiểm thử quyền trên từng vé. |
| 04.2 | OTP chỉ dùng một lần. Không dùng lại refresh token đã xoay. Kiểm tra CSRF khi dùng cookie. | Đạt | [OTP đồng thời](../src/test/README.md#email-xác-thực-và-giới-hạn-tần-suất), [hợp đồng phiên](../src/test/README.md#hợp-đồng-openapi-của-luồng-xác-thực) và ca dùng lại token trên hai JVM. |
| 04.3 | Đăng xuất, đổi hoặc đặt lại mật khẩu và thu hồi quyền ADMIN vô hiệu hóa phiên cũ trên cả hai instance. | Đạt | [Kiểm thử hai JVM](../src/test/README.md#kiểm-thử-phục-hồi-và-phiên-đăng-nhập-cục-bộ) kiểm tra cả access token và refresh cookie. |
| 04.4 | Dùng chung hạn mức xác thực khi chạy nhiều instance. | Đạt | [Hai backend dùng Redis](../src/test/README.md#email-xác-thực-và-giới-hạn-tần-suất) trả 429 ở lần thứ ba với hạn mức 2. Bằng chứng từ lần đo trước, chưa bao phủ Redis đầy bộ nhớ. |
| 05.1 | Khi không xác minh được tồn ghế, không bán vé. Đối soát trước khi thử đặt lại. | Đạt | [Dừng DB và ngắt kết nối giữa giao dịch](../src/test/README.md#kiểm-thử-phục-hồi-và-phiên-đăng-nhập-cục-bộ) cho 13/13 phản hồi 503 kèm `Retry-After: 1`. Không mất vé hoặc trừ ghế hai lần. Bộ kiểm thử chủ động đối soát trước khi gửi lại. |
| 05.2 | Dịch vụ phụ trợ gián đoạn chỉ làm dừng chức năng không còn an toàn. | Đạt | [Redis lỗi](../src/test/README.md#email-xác-thực-và-giới-hạn-tần-suất) chặn xác thực nhưng API công khai vẫn trả 200. SMTP lỗi vẫn lưu yêu cầu gửi theo ASR-06. |
| 05.3 | Phục hồi sau đỉnh tải trên cùng JVM. | Đạt | [S7](../load-tests/RESULTS.md#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) đạt 3/3 lượt xác nhận trực tiếp. Phục hồi trong 7–9 giây, hậu kiểm API đạt 5/5 mỗi lượt. Chưa đo thời gian xử lý hết hàng đợi. |
| 05.4 | Mất một instance khi đang phục vụ, các yêu cầu còn lại tiếp tục an toàn. | Đạt | [Dừng đột ngột một JVM](../src/test/README.md#mất-một-instance-khi-hai-jvm-đang-phục-vụ) khi cả hai đang giữ ghế. JVM còn lại trả 201. Không mất vé đã ghi, không trừ ghế hai lần khi thử lại. |
| 05.5 | Khôi phục bản sao lưu và quay lui API, worker, DB tương thích. Đối soát giao dịch phát sinh trước khi mở bán lại. | Đạt | [Diễn tập local](../src/test/README.md#chuyển-phiên-bản-và-phục-hồi-cục-bộ) bảo toàn cả giao dịch sau chuyển đổi. Đối soát dữ liệu trước khi chạy lại API và worker. |
| 06.1 | Ghi outbox cùng nghiệp vụ, giữ tác vụ hợp lệ qua lần khởi động lại. | Đạt | [Kiểm thử hàng đợi](../src/test/README.md#xử-lý-bất-đồng-bộ-và-phục-hồi) kiểm tra rollback và nhận lại việc sau khi hết lease. Lần dừng JVM trước ghi nhận một OTP sau khi chạy lại. |
| 06.2 | Giữ thông báo hủy chuyến ít nhất 7 ngày khi SMTP lỗi. Gửi bù đúng người nhận. | Đạt | [NotificationQueueIntegrationTest](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) mô phỏng 7 ngày. [Mailpit](../src/test/README.md#xử-lý-bất-đồng-bộ-và-phục-hồi) nhận đủ 60 thư sau khi thử lại 10 thư. |
| 06.3 | Bỏ OTP hết hạn hoặc bị thay thế. Chuyển tác vụ chưa rõ kết quả SMTP sang đối soát. | Đạt | Kiểm thử hàng đợi và [mất phản hồi SMTP](../src/test/README.md#xử-lý-bất-đồng-bộ-và-phục-hồi). Không cam kết gửi đúng một lần khi mất xác nhận. |
| 06.4 | Khi SMTP hoạt động, P95 từ đăng ký đến SMTP chấp nhận OTP ≤ 60 giây. | Đạt | [HTTP và Mailpit](../src/test/README.md#xử-lý-bất-đồng-bộ-và-phục-hồi) ghi nhận P95 1,035 giây với 20 yêu cầu tuần tự. Không đo thời gian đến hộp thư thật. |

</details>

<details>
<summary>ASR-07 và ASR-08 · Thay đổi, tích hợp và kiểm toán</summary>

| Mã | Tiêu chí nghiệm thu | Kết quả | Bằng chứng và giới hạn |
|---|---|---|---|
| 07.1 | Duy trì ranh giới 9 module và hợp đồng API hiện hành. | Đạt | [Spring Modulith và ArchUnit](../src/test/README.md#kiểm-tra-ranh-giới-9-module), [OpenAPI](../src/test/README.md#hợp-đồng-openapi-của-luồng-xác-thực). |
| 07.2 | Thay đổi chính sách không sửa điều kiện đã chốt trên vé cũ. | Đạt | [Hai vé cùng chuyến](../src/test/README.md#đặt-vé-và-quản-lý-chuyến) áp dụng đúng mốc hủy 30 và 60 phút. |
| 07.3 | Đổi thời hạn giữ qua cấu hình và thay nhà cung cấp email mà không sửa controller hay nghiệp vụ đặt vé. | Đạt | [Cùng JAR](../src/test/README.md#chuyển-phiên-bản-và-phục-hồi-cục-bộ), đổi hạn giữ từ 10 lên 15 phút và thay SMTP độc lập. Vé cũ giữ nguyên hạn. |
| 07.4 | Kiểm tra tương thích API, schema và worker với dữ liệu cũ hoặc chứng minh phương án chuyển đổi. | Đạt | [Chuyển ứng dụng và DB theo cặp](../src/test/README.md#chuyển-phiên-bản-và-phục-hồi-cục-bộ) giữ nguyên hợp đồng, vé và thư đang chờ. [Quay lui riêng JAR](../src/test/README.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) vẫn lỗi checksum. |
| 08.1 | Truy vết tác nhân, thời điểm, kết quả và bảo vệ dữ liệu nhạy cảm trong các luồng đã kiểm tra. | Đạt | [Nhật ký kiểm toán](../src/test/README.md#tính-toàn-vẹn-của-nhật-ký-kiểm-toán) và kiểm thử đăng nhập thất bại không ghi email thô. |
| 08.2 | Không xóa audit trước 90 ngày. Chỉ cho phép đọc và dọn theo quyền. | Đạt | [MigrationPreflightIntegrationTest](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) giữ bản ghi 89 ngày, dọn 1.001 bản ghi 91 ngày theo lô. Quyền đọc theo 04.1, quyền ghi và xóa theo [V5](../src/main/resources/db/migration/V5__audit.sql). |
| 08.3 | Bảo vệ dữ liệu cá nhân và audit trong bản sao lưu. | Đạt | [Bản sao local](../src/test/README.md#chuyển-phiên-bản-và-phục-hồi-cục-bộ) được mã hóa, phân quyền đọc và kiểm tra toàn vẹn. Dữ liệu cá nhân và audit khớp sau phục hồi. |

</details>

## 8.5. Giới hạn đánh giá (Evaluation Limitations)

[Đối chiếu tiêu chuẩn](../src/test/README.md#đối-chiếu-tiêu-chuẩn) có phạm vi rộng hơn ma trận ASR. Trong 54 tiêu chí tự đánh giá, 45 đáp ứng, 4 đáp ứng một phần và 5 không áp dụng. Kết quả này chưa được chứng nhận độc lập.

| Ưu tiên kiểm chứng | Điều kiện để kết luận |
|---|---|
| Phát hành và quay lui | Đo thời gian CI, phát hiện lỗi và quay lui. Các mốc tham khảo 15, 5 và 5 phút chỉ dùng theo dõi. Kiểm tra quyền backup và [quay lui phiên bản](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) trên môi trường tương đương production. |
| Khởi động và khả năng mở rộng | Đối chiếu thời gian giữ kết nối và mức sử dụng pool trong lúc làm nóng ở 200 VU để giải thích [lỗi 503 ở lượt 14](../load-tests/RESULTS.md#khả-năng-mở-rộng-theo-người-dùng-user-scalability-ở-200-vu). |
| Đối chứng Peak | Cần hai phiên bản cùng hoàn tất lịch tải. Tách ảnh hưởng của bộ phát, JVM và DB trước khi giải thích chênh lệch. |
| Ngưỡng tải và độ bền | Xác nhận lại S6 khi đổi cấu hình trước khi dùng ngưỡng mới cho S5 và S7. |
| Tính đúng đắn và phục hồi | Đo thời gian bộ cân bằng tải phát hiện và loại instance lỗi. Chạy lại [các ca đã tách](../load-tests/RESULTS.md#đối-chiếu-kiểm-tra-trên-kaggle-và-môi-trường-cục-bộ) trên Kaggle và đối soát trạng thái DB, số thư và phản hồi HTTP. |
| Triển khai tự quản lý | Kết quả Kaggle và cục bộ chưa đo hiệu năng của một môi trường tự quản lý. Xem phạm vi [kiểm tra giới hạn thân yêu cầu](../src/test/README.md#giới-hạn-thân-yêu-cầu-http). |

<details>
<summary>Chỉ số theo dõi và mục tiêu đề xuất ngoài tiêu chí nghiệm thu</summary>

| Phạm vi | Nội dung |
|---|---|
| ASR-01, ASR-02 | Độ trễ trả ghế hết hạn, P99 chuyến nóng, thời gian giữ đủ ghế và mức tăng P95 theo cặp. Mốc tăng 20% và P99 nóng 2 giây chỉ dùng để so sánh. |
| ASR-03 | Theo dõi P99 từng thao tác. Đề xuất độ trễ hiển thị tồn ghế tối đa 30 giây ở Normal và 60 giây ở High, Peak. Giá và thống kê ADMIN tối đa 60 giây, trạng thái hủy chuyến tối đa 30 giây. |
| ASR-05 | Khi mất máy chủ dữ liệu, đề xuất RPO ≤ 1 phút cho vé, ≤ 5 phút cho dữ liệu khác và RTO ≤ 1 giờ. Cần xác nhận qua diễn tập. Theo dõi tính sẵn sàng theo chức năng. Chưa cam kết tỷ lệ sẵn sàng ở production. |
| ASR-06 | Đo tỷ lệ gửi trùng, số công việc tồn và số thư chưa rõ kết quả. Kiểm tra [gửi bù thủ công](07-deployment-and-operations.md#đối-soát-thư-hủy-chuyến) khi SMTP mất xác nhận. |
| ASR-08 | Chưa xác nhận thời hạn tra cứu và lưu trữ booking hay chính sách xóa tài khoản. Mốc 90 ngày chỉ áp dụng cho nhật ký kiểm toán. |

</details>

---

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 09 · Kiến trúc bảo mật](09-security-architecture.md)
