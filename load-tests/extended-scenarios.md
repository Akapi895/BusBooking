# Kiểm tải bổ sung trên cùng cặp JAR

[Bộ kiểm thử so sánh](phase-comparison/README.md) dùng [extended.py](phase-comparison/extended.py) cho S3 Mixed Read-Write và S4 User Journey. Mặc định chạy `mixed` và `journey-high`. Có thể chạy riêng Peak tăng tải ghi và bốn biến thể Hotspot để chẩn đoán. Các mức tải là giả định thử nghiệm.

| Câu hỏi | Profile | Tải phát vào | Phạm vi |
|---|---|---|---|
| Peak còn ổn khi tỷ trọng ghi tăng? | `peak-write` | 500 đọc và 25 đặt vé mỗi giây. Giữ tỷ lệ đọc/ghi 20:1 của High. Peak gốc vẫn là 500/10. | So sánh theo cặp |
| Đọc lại đúng số ghế sau khi đặt? | `mixed` | 200 đọc và 10 đặt vé mỗi giây trên cùng nhóm chuyến. Thêm 2 lượt đọc kiểm chứng sau mỗi lần đặt thành công. | So sánh theo cặp |
| USER có hoàn tất vòng đời vé dưới tải? | `journey-high`, tùy chọn `journey-normal` và `journey-peak` | 10 hành trình trên nền High 200/10, Normal 50/1 hoặc Peak 500/10 | So sánh theo cặp |
| Khởi động và xác nhận ảnh hưởng thế nào đến giữ ghế? | `cold-hold`, `steady-hold`, `cold-confirm`, `steady-confirm` | 20 yêu cầu thường chạy riêng, sau đó 20 yêu cầu tương đương chạy cùng 160 yêu cầu tranh 40 ghế | Phase 2 |

## Cách chạy

1. Tạo và giải nén [bộ kiểm thử so sánh](phase-comparison/README.md) một lần. Dùng cùng thư mục cho cả hai lệnh dưới đây. Chuẩn bị JDK 21, Python 3.11+, PostgreSQL 16 tại `127.0.0.1:55433`, tài khoản thử nghiệm `busbooking_test` có quyền tạo database và biến `PGPASSWORD`.
2. Chạy trong thư mục đã giải nén. Manifest bao gồm cả hai bộ chạy và kiểm thử. Dùng môi trường Python riêng.

```powershell
$runner = "load-tests/phase-comparison"
python -m pip install -r "$runner/requirements.txt"
python -B "$runner/build_kit.py" --verify
python -B -m unittest discover -s $runner
python -B "$runner/extended.py" --smoke --output load-tests/local-runs/extended-smoke
python -B "$runner/extended.py" --client-cpus 2 --output load-tests/local-runs/extended-full
```

3. Chọn một nhóm bằng `--profile peak-write mixed` hoặc danh sách profile tương ứng. Mỗi lệnh cần thư mục đầu ra mới. Chỉ dùng `--client-cpus 2` khi có ít nhất 3 CPU khả dụng. Trên Kaggle, chạy từng nhóm trong phiên riêng với cùng kit và cùng bản script.
4. Xác minh SHA-256 trong `environment.json`, dữ liệu mẫu và API trong `preflight.json`, từng lượt trong `summary.json`, kết luận theo cặp trong `comparison.json`. Đọc cả các lượt bị loại. Mã thoát 1 cũng có thể biểu thị chạy đủ nhưng có lượt không đạt.

## Quy tắc đọc kết quả

- **Điều kiện chung** — 10.000 tài khoản, 50.000 chuyến, 40 ghế/chuyến. Mỗi lượt chạy trên JVM mới và bản sao database riêng. Hai phiên bản dùng cùng dữ liệu logic, luân phiên A → B, B → A, A → B. Kiểm tra SHA-256 trước mỗi JVM. Smoke dùng dữ liệu và thời lượng rút gọn.
- **Tải cố định** — Làm nóng 30 giây, đo 120 giây, lặp 3 lần. Phase 1 đặt trực tiếp, Phase 2 giữ rồi xác nhận. So sánh đến `CONFIRMED`. Chỉ so sánh cặp khớp lịch, đủ tải, hợp lệ cả hai cửa sổ và khớp DB.
- **Mixed Read-Write** — Mỗi 100 ms chọn một chuyến mới, đặt một ghế và phát 20 lượt đọc luân phiên chi tiết và tìm theo cặp điểm. Trước khi nhận xác nhận có thể thấy 40 hoặc 39 ghế. Sau xác nhận phải thấy 39. Đếm riêng lượt đọc cũ, lỗi kiểm chứng và thời gian tới phản hồi đầu tiên thấy dữ liệu mới. Hai lượt kiểm chứng chạy song song, ngoài tải nền và ngoài độ trễ đặt vé. Phản hồi đầu tiên chỉ cho biết giới hạn trên của thời gian cập nhật khi đã thấy dữ liệu mới.
- **User Journey** — Đăng nhập thật → tìm chuyến → xem chi tiết → đặt vé → hủy. Phase 1 đặt trực tiếp, các bước giữ ghế, xác nhận riêng và khóa chống trùng là N/A. Phase 2 giữ ghế rồi xác nhận. Đọc lịch sử ngay sau từng lần ghi, kiểm tra trạng thái và ID vé. Đối soát chủ vé, số tiền, tồn ghế 40 → 39 → 40 và khóa chống trùng nếu có. Đối chiếu lịch gửi của cả tải nền và hành trình. Tài khoản và ngày khởi hành riêng, giữ nguyên giới hạn đăng nhập. Bắt đầu từ giây thứ 6, cách nhau 12 giây. Mỗi lượt chỉ có 10 mẫu, P95 là mẫu lớn nhất. Báo riêng độ trễ từng bước và thời gian toàn hành trình, không có thời gian người dùng suy nghĩ.
- **Hotspot** — Mỗi nhóm dùng một JVM riêng. `cold` mở kết nối qua API địa điểm sau readiness. `steady` chạy thêm 30 giây Normal đến xác nhận trên chuyến khác trước khi mở kết nối.
- **Đối soát** — Mỗi nhóm thường cần đủ 20/20 lượt thành công khi chạy đủ tải. Kiểm tra 40 ghế nóng, lỗi và dữ liệu DB. `hold` dừng ở `HELD`, `confirm` tiếp tục tới `CONFIRMED`. Ghi riêng P95 đến `HELD` từ lịch phát, gồm thời gian thử lại.
- **ASR-02** — Chỉ dùng `fixed` của Phase 2 để nghiệm thu. Cả bốn biến thể Hotspot ở đây đều là phép đo chẩn đoán (`hold_target_met = null`). Smoke chỉ kiểm tra luồng.
