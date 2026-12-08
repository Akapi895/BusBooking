# Tài liệu Phase 2

Thư mục này gom các tài liệu tóm tắt thay đổi, kết quả kiểm chứng và đối chiếu tiêu chuẩn của Phase 2 (so với mốc upstream `fd6b5f3` ở [`docs-upstream/`](../../docs-upstream/)).

| Tài liệu | Nội dung |
|---|---|
| [what-changed.md](what-changed.md) | Tóm tắt toàn bộ thay đổi so với upstream (V17–V29) |
| [results.md](results.md) | Kết quả kiểm chứng chức năng/bảo mật, benchmark trước/sau, `EXPLAIN ANALYZE` V22 và đo tải nhiều backend |
| [standards-compliance.md](standards-compliance.md) | Đối chiếu ISO/IEC 25010, OWASP, NIST, RFC, ISTQB và việc còn lại |
| [diagrams/](diagrams/) | 5 biểu đồ hệ thống: Use Case, System Architecture, ERD (Mermaid/PlantUML/DBML), Sequence và Deployment |

Dữ liệu đo gốc nằm tại [`load-tests/results/phase2-before-after.json`](../../load-tests/results/phase2-before-after.json) và [`load-tests/results/soak/`](../../load-tests/results/soak/).
