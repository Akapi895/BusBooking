# ADR-001 — Chọn Modular Monolith cho backend BusBooking Phase 2

## Trạng thái (Status)

**Accepted** · Đã áp dụng cho backend Spring Boot.

## Bối cảnh (Context)

Phase 1 chia mã theo lớp kỹ thuật. Ranh giới nghiệp vụ chủ yếu dựa vào quy ước. Chẳng hạn, truy vấn tìm chuyến nối trực tiếp với bảng danh mục, tác vụ gửi email đọc bảng của ba miền khác và bộ xử lý lỗi chung phải biết các ngoại lệ của từng miền. Nhóm cần giới hạn phạm vi ảnh hưởng khi thay đổi một nghiệp vụ.

Trong [luồng giữ chỗ và hủy chuyến](../01-overview-and-requirements.md#135-luồng-nghiệp-vụ-business-workflows), việc ghi vé và cập nhật số ghế phải cùng thành công hoặc cùng hoàn tác. Khi nhiều người tranh những ghế cuối, tăng số tiến trình xử lý vẫn đòi hỏi một nguồn duy nhất quyết định ai được cấp ghế. Khi dịch vụ email gián đoạn, hệ thống phải lưu được cả quyết định hủy chuyến lẫn yêu cầu thông báo.

[Ba động lực thiết kế](../02-architecture-drivers.md#21-ba-động-lực-thiết-kế) gồm **Hotspot Booking**, **Peak Load Handling** và **Architecture Evolution**. Trong [sáu đặc tính ưu tiên](../02-architecture-drivers.md#22-đặc-tính-kiến-trúc-architecture-characteristics), **Data integrity** là điều kiện bắt buộc. Nhóm so sánh các phương án theo Responsiveness, Scalability, Modularity, Fault tolerance và Simplicity. [Security](../01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements) là yêu cầu phi chức năng áp dụng cho mọi phương án.

[AC-01 đến AC-05](../02-architecture-drivers.md#23-ràng-buộc-kiến-trúc-architecture-constraints) quy định PostgreSQL là nguồn dữ liệu chuẩn, bản demo chạy trên một máy nhỏ và chưa yêu cầu phát hành độc lập từng miền.

### Tiêu chí so sánh của FoSA

*Fundamentals of Software Architecture*, ấn bản 2, đánh giá Modular Monolith (hình 11-7), Service-Based (hình 14-8) và Space-Based (hình 16-18) theo ba nhóm dưới đây. Các hình ghi riêng **Overall cost** cho chi phí xây dựng và duy trì hệ thống.

| Nhóm | Tiêu chí chấm sao | Thông tin mô tả |
|---|---|---|
| Structural | Simplicity, Modularity | Partitioning type, Number of quanta |
| Engineering | Maintainability, Testability, Deployability, Evolvability | — |
| Operational | Responsiveness, Scalability, Elasticity, Fault tolerance | — |

**Responsiveness** phản ánh thời gian chờ, còn **Performance** bao gồm cả thông lượng. **Fault tolerance** thể hiện khả năng tiếp tục phục vụ khi xảy ra lỗi. Ba hình không chấm riêng Data integrity, Security, Availability hay Reliability. BusBooking kiểm tra các yêu cầu này qua ASR-01, ASR-04 và ASR-05.

### Các phương án

[Đánh giá Phase 1 theo sáu đặc tính](../02-architecture-drivers.md#22-đặc-tính-kiến-trúc-architecture-characteristics) xác định những điểm cần cải thiện. [Các đánh đổi kiến trúc](../02-architecture-drivers.md#25-đánh-đổi-kiến-trúc-architecture-trade-offs) giải thích thứ tự ưu tiên khi hai mục tiêu xung đột.

| Phương án | Lợi thế cho BusBooking | Chi phí và rủi ro |
|---|---|---|
| **Modular Monolith** | Giao dịch cục bộ cho ghế và vé. Hợp đồng giữa các module giới hạn phụ thuộc. Một đơn vị phát hành phù hợp với quy mô nhóm. | Mọi bản sao đều chạy cả backend. Các module dùng chung tài nguyên và cùng chịu ảnh hưởng nếu tiến trình dừng. |
| **Service-Based** | Có thể mở rộng và phát hành riêng dịch vụ tra cứu. Vẫn giữ được giao dịch cục bộ nếu một dịch vụ sở hữu cả ghế và vé. | Phải quản lý phiên bản hợp đồng, bảo vệ giao tiếp mạng, xử lý lỗi và thử lại giữa dịch vụ. Các yêu cầu cho cùng một chuyến vẫn tranh chấp tại nơi cấp ghế. |
| **Space-Based** | Có thể phân vùng dữ liệu theo chuyến và xử lý trong bộ nhớ để phân tán tải giữa nhiều chuyến. | Một chuyến đông vẫn có thể làm quá tải một phân vùng. Khi chuyển quyền xử lý hoặc mất nút, phải bảo đảm không cấp trùng ghế và không mất vé đã báo thành công. Cần vận hành sao chép và khôi phục trạng thái. |

Đây là phân tích thiết kế. Dự án chưa kiểm tải ba phương án trong cùng điều kiện.

## Quyết định (Decision)

**Dùng Modular Monolith cho Phase 2.** Giữ lịch chuyến, tồn ghế và vé trong `reservation` để thực thi các quy tắc giao dịch tại một nơi. Tách trách nhiệm tra cứu, danh mục và thông báo qua hợp đồng nội bộ. Với ngân sách và quy mô nhóm hiện tại, lợi ích của việc phát hành độc lập chưa đủ bù chi phí vận hành phân tán.

**Ranh giới module.** `reservation` giữ chung lịch chuyến, tồn ghế và vòng đời vé. Tách thành hai module đòi hỏi phối hợp hai chiều khi đổi xe và hủy chuyến, đồng thời làm phức tạp thao tác thu hồi vé hết hạn bằng một câu SQL. `reporting` chỉ đọc số liệu tổng hợp, còn `workflows` điều phối thay đổi liên module.

**Giao dịch và kiểm soát truy cập.** Khi [giữ chỗ](ADR-004-manage-seat-inventory-and-booking-lifecycle.md), `reservation` ghi vé, trừ ghế và liên kết khóa chống trùng nếu có trong cùng giao dịch. Khi truy cập vé, `identity` kiểm tra phiên và quyền quản trị, còn `reservation` kiểm tra quyền trên từng vé theo [BR-05](../01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules). Quyền quản trị yêu cầu [xác thực hai lớp](ADR-007-manage-admin-privileges-externally.md).

| Khía cạnh | Cách áp dụng |
|---|---|
| Component topology | [27 Logical Components](../03-system-architecture.md#321-thành-phần-logic-logical-components) được hiện thực trong chín [module theo trách nhiệm](../03-system-architecture.md#331-phân-chia-module-module-decomposition), mỗi module là một package con của `com.example.busbooking`. Bảy module nghiệp vụ gồm `reservation`, `catalogue`, `discovery`, `identity`, `notification`, `audit` và `reporting`. Hai module hỗ trợ là `workflows` và `platform`. |
| Physical architecture | Backend nguyên khối. Mỗi tiến trình chứa đủ chín module và dùng chung PostgreSQL. |
| Deployment | Một ứng dụng Spring Boot trong một dự án Maven. Có thể chạy nhiều bản sao giống nhau sau bộ cân bằng tải. |
| Communication style | Gọi đồng bộ qua hợp đồng `api/`. Ghi công việc gửi email trong giao dịch và [gửi qua SMTP sau commit](ADR-005-use-transactional-email-outbox.md). |
| Data topology | [Một lịch sử Flyway](ADR-010-manage-data-ownership-and-schema.md) cho hai schema `public` và `audit`. Mỗi bảng có đúng một module sở hữu. SQL chỉ truy cập bảng của module mình. Tham chiếu chéo dùng ID và vẫn giữ khóa ngoại. |

### Kiểm soát ranh giới

- Chỉ công bố các named interface dưới `api/`. Giữ `internal/` riêng tư và khai báo danh sách phụ thuộc cho phép bằng `allowedDependencies` trong `package-info.java`. Cấm phụ thuộc vòng. `platform` cung cấp tiện ích chung và không phụ thuộc module khác. `workflows` điều phối nghiệp vụ liên module, không sở hữu bảng và không có module nào phụ thuộc vào nó.
- Module chủ trì hoặc `workflows` mở [giao dịch](../03-system-architecture.md#342-quản-lý-giao-dịch-transaction-management). Hợp đồng ghi tham gia giao dịch bằng `MANDATORY`. Nhật ký thành công đi cùng thay đổi nghiệp vụ. Riêng [`JdbcAuditRecorder.recordOutcome`](ADR-006-isolate-audit-schema.md#khi-nào-sự-kiện-được-lưu) dùng `REQUIRES_NEW` khi không có đồng bộ giao dịch hoặc trong `afterCompletion`.

## Hệ quả (Consequences)

- **Thay đổi và phát hành.** Nhóm giữ cấu trúc phân lớp với ports và adapters bên trong từng module. CI kiểm tra ranh giới, nhưng mọi thay đổi vẫn cần phát hành lại cả backend. Hợp đồng và quyền sở hữu bảng tạo điểm tách nếu sau này cần dịch vụ riêng.
- **Đọc dữ liệu.** [Ghép dữ liệu qua hợp đồng](ADR-002-compose-trip-read-models.md) có thể tăng số truy vấn. [Bản sao danh mục](ADR-008-cache-catalogue-snapshots.md) giảm chi phí đọc. [Sức chứa chốt trên chuyến](ADR-004-manage-seat-inventory-and-booking-lifecycle.md) cho phép `reservation` kiểm tra tồn ghế độc lập.
- **Chịu lỗi.** Mọi bản sao đều có thể chạy tác vụ gửi email. Các worker phối hợp bằng `SKIP LOCKED` và lease, chưa bầu leader. Cần kiểm chứng riêng khả năng phục hồi khi mất máy chủ PostgreSQL theo ASR-05.
- **Cô lập tải.** Trong [3 cặp đo S2 trên một JVM](../08-verification-and-validation.md#giữ-ghế-trên-chuyến-thường-asr-02), tranh ghế làm tăng độ trễ trên chuyến thường. P95 giữ ghế cao nhất là 391,49 ms, dưới ngưỡng 500 ms của ASR-02. Cần kiểm chứng riêng khi chạy nhiều JVM.

### Khi nào cần xem xét lại?

- Thử **Service-Based** khi một miền cần phát hành hoặc mở rộng độc lập và số liệu cho thấy việc nhân bản toàn bộ backend gây lãng phí hoặc ảnh hưởng đến đặt vé.
- Thử **Space-Based** khi nhiều lần đo xác nhận đường ghi là điểm nghẽn chính. Trước khi thay đổi nguồn dữ liệu chuẩn theo AC-01 và AC-04, cần kiểm chứng tải tập trung trên một chuyến, mất nút và khôi phục vé đã xác nhận.

## Kiểm chứng (Compliance)

- CI chạy [kiểm thử kiến trúc](../../src/test/java/com/example/busbooking/architecture/) qua `mvn verify`. `ModularityTests` gọi `ApplicationModules.verify()` của Spring Modulith. `ArchitectureRulesTest` dùng ArchUnit và kiểm tra SQL tĩnh để phát hiện vi phạm quyền sở hữu bảng, kiểu persistence lộ qua API và controller mở giao dịch. `GateRejectsViolationsTest` xác nhận các mẫu vi phạm bị phát hiện.

Kiểm tra chiều phụ thuộc, API công khai và quyền sở hữu dữ liệu của các module. Xem [`ModularityTests`](../../src/test/java/com/example/busbooking/architecture/ModularityTests.java), [`ArchitectureRulesTest`](../../src/test/java/com/example/busbooking/architecture/ArchitectureRulesTest.java).

**Ràng buộc mở rộng** · [AC-06](../02-architecture-drivers.md#23-ràng-buộc-kiến-trúc-architecture-constraints) yêu cầu các instance dùng chung trạng thái cần thiết để xác thực, thu hồi phiên và chống trùng. Phase 2 chưa yêu cầu triển khai độc lập hoặc tự động co giãn.

**Yêu cầu liên quan** · [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp)

---

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
