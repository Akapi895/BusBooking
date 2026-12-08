# Biểu đồ hệ thống

Thư mục gồm 5 biểu đồ cho BusBooking, mỗi biểu đồ nằm trong một thư mục con:

- `README.md`: Mermaid nhúng sẵn, GitHub tự vẽ khi xem.
- `.mmd`: nguồn Mermaid, dễ so sánh khi diff.
- `.puml`: nguồn PlantUML.
- `.dbml`: schema cho [dbdiagram.io](https://dbdiagram.io), chỉ có ở ERD.

## Danh mục biểu đồ

| STT | Loại biểu đồ | Thư mục | Định dạng có sẵn | Mô tả |
|:---:|---|---|---|---|
| 1 | Use Case Diagram | [use-case/](use-case/) | `.mmd`, `.puml`, `README.md` | Ca sử dụng của Guest, USER, ADMIN và SUPER_ADMIN trên 42 endpoint |
| 2 | System Architecture Diagram | [system-architecture/](system-architecture/) | `.mmd`, `.puml`, `README.md` | Frontend tĩnh, Nginx, Spring Boot (Layered + Ports & Adapters), PostgreSQL, Redis, SMTP |
| 3 | Entity Relationship Diagram (ERD) | [erd/](erd/) | `.mmd`, `.puml`, `.dbml`, `README.md` | 13 bảng PostgreSQL (Flyway V1–V29), khóa ngoại và ràng buộc |
| 4 | Sequence Diagram (API-level) | [sequence/](sequence/) | `.mmd`, `.puml`, `README.md` | Giữ ghế (`POST /api/bookings`) và xác nhận vé (`POST /api/bookings/{bookingId}/confirm`) |
| 5 | Deployment Diagram | [deployment/](deployment/) | `.mmd`, `.puml`, `README.md` | Triển khai Docker Compose (local/scale/TLS/metrics) và triển khai cloud (`render.yaml`) |
