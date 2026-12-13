# System Diagrams

5 biểu đồ hệ thống của BusBooking, mỗi biểu đồ gồm:

- `README.md`: nhúng Mermaid để xem trực tiếp trên GitHub.
- `.mmd`: nguồn Mermaid.
- `.puml`: nguồn PlantUML.
- `.dbml`: schema cho [dbdiagram.io](https://dbdiagram.io) (chỉ có trong `erd/`).

| # | Biểu đồ | Thư mục | Định dạng | Phạm vi |
|---:|---|---|---|---|
| 1 | Use Case | [use-case/](use-case/) | `.mmd`, `.puml`, `README.md` | Tác nhân `GUEST`, `USER`, `ADMIN` và 42 REST endpoint |
| 2 | System Architecture | [system-architecture/](system-architecture/) | `.mmd`, `.puml`, `README.md` | Static frontend, Nginx, backend modular monolith 8 module, PostgreSQL, DB audit, Redis, SMTP |
| 3 | Entity Relationship (ERD) | [erd/](erd/) | `.mmd`, `.puml`, `.dbml`, `README.md` | 15 bảng PostgreSQL (Flyway `V1`–`V35`), khóa ngoại và ràng buộc |
| 4 | API Sequence | [sequence/](sequence/) | `.mmd`, `.puml`, `README.md` | Seat hold (`POST /api/bookings`) và xác nhận (`POST /api/bookings/{bookingId}/confirm`) |
| 5 | Deployment | [deployment/](deployment/) | `.mmd`, `.puml`, `README.md` | Docker Compose (`local`/`scale`/`TLS`/`metrics`, kèm `audit-db`) và cloud deployment (`render.yaml`) |
