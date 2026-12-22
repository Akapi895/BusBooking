# System Diagrams

BusBooking có bảy nhóm sơ đồ. Mỗi nhóm có các tệp sau.

- `README.md`: nhúng Mermaid để xem trực tiếp trên GitHub.
- `.mmd`: nguồn Mermaid.
- `.puml`: nguồn PlantUML.
- `.dbml`: schema cho [dbdiagram.io](https://dbdiagram.io) (chỉ có trong `erd/`).

| # | Biểu đồ | Thư mục | Định dạng | Phạm vi |
|---:|---|---|---|---|
| 1 | Use Case | [use-case/](use-case/) | `.mmd`, `.puml`, `README.md` | Các ca sử dụng của `GUEST`, `USER`, `ADMIN` và thành phần xử lý chính |
| 2 | Logical Components | [logical-components/](logical-components/) | `.mmd`, `.puml`, `README.md` | 27 thành phần, 9 module và [phân bổ FR, BR](../03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) |
| 3 | System Architecture | [system-architecture/](system-architecture/) | `.mmd`, `.puml`, `README.md` | Static frontend, Nginx, backend modular monolith và [phụ thuộc giữa 9 module](../03-system-architecture.md#sơ-đồ-phụ-thuộc-module-module-dependency-diagram), PostgreSQL (public và audit), Redis, SMTP |
| 4 | Entity Relationship (ERD) | [erd/](erd/) | `.mmd`, `.puml`, `.dbml`, `README.md` | 15 bảng PostgreSQL (Flyway `V1`–`V5`), khóa ngoại và ràng buộc |
| 5 | API Sequence | [sequence/](sequence/) | `.mmd`, `.puml`, `README.md` | Giữ ghế và xác nhận vé, đăng nhập, 2FA, refresh và logout |
| 6 | Deployment | [deployment/](deployment/) | `.mmd`, `.puml`, `README.md` | Docker Compose (`local`/`scale`/`TLS`) và cloud deployment (`render.yaml`) |
| 7 | Security Data Flow | [security-dfd/](security-dfd/) | `.mmd`, `.puml`, `README.md` | DFD mức 1 cho STRIDE: 5 thực thể, 11 tiến trình, 8 kho, 54 luồng, 8 vùng tin cậy và 7 ranh giới giữa các vùng ([chương 09](../09-security-architecture.md)) |
