# Quickstart: kiểm chứng đầu-cuối

Mục đích: chạy được hệ thống bằng một lệnh và chứng minh các mục nghiệm thu. Chi tiết bảng, endpoint, event: xem [data-model.md](data-model.md), [contracts/api-endpoints.md](contracts/api-endpoints.md), [contracts/events.md](contracts/events.md).

## Điều kiện

Docker Desktop (Compose v2, ≥ 8 GB RAM cấp cho Docker), JDK 21, Maven 3.9+, Node 20+ (build frontend), cổng trống: 4200, 8081-8087, 8180 (Keycloak), 5432, 6379, 9092.

## Khởi động (NT-1)

```bash
scripts/init-env.sh                         # sinh secret/mật khẩu ngẫu nhiên vào deploy/.env (bị .gitignore); .env.example chỉ chứa placeholder rỗng
docker compose -f deploy/docker-compose.yml up -d --wait
```

Kỳ vọng: mọi container `healthy` hoặc đã thoát thành công (`kafka-init`, `realm-init`); không cần thao tác tay. Kiểm: `docker compose -f deploy/docker-compose.yml ps`.

## Kiểm nhanh luồng chính (NT-2..NT-7)

1. Mở `http://localhost:4200`, đăng nhập bằng khách hàng mẫu (tên đăng nhập và mật khẩu do `init-env.sh` sinh, đọc trong `deploy/.env`) qua Keycloak.
2. Gửi hồ sơ hợp lệ (ví dụ 100.000.000 VND, 24 tháng, thu nhập 20.000.000): nhận mã hồ sơ ngay.
3. Trong ≤ 60s hồ sơ sang "Chờ phê duyệt". Đăng nhập nhân viên mẫu, thấy hồ sơ trong hàng chờ (cùng khung điểm), duyệt hoặc từ chối (từ chối cần lý do).
4. Khách hàng thấy kết quả ≤ 60s và có thông báo; giải ngân mô phỏng chạy.

## Kịch bản ép lỗi (NT-8, NT-13)

- Giải ngân lỗi: gửi hồ sơ có `amount % 1000 == 666` (ví dụ 100.000.666) và duyệt → có bù trừ, thông báo, hồ sơ vẫn `APPROVED`.
- Đánh giá lỗi vĩnh viễn: `amount % 1000 == 999` (ví dụ 100.000.999) → sau ≈ 15s hồ sơ `FAILED` (Loan phát `LoanFailed`), một thông báo, bản ghi nằm ở `loan-applications.DLT` (topic Credit Scoring tiêu thụ) và Admin Portal xem được. Kịch bản ép lỗi gắn `@serial`.

(Quy tắc ép lỗi chỉ bật ở profile `sim`, ghi nhãn giả lập.)

## Kiểm chứng tự động (một lệnh)

```bash
scripts/e2e.sh        # up --wait → Cucumber (API/saga + giao diện) → báo cáo
```

Kết quả: `e2e/target/cucumber-report/index.html`; khi fail có thêm `e2e/target/evidence/` (log container, trace Playwright, ảnh chụp, request/response). Test tích hợp từng service (Testcontainers): `mvn verify`.

## Kiểm tra cụ thể

| Mục | Cách kiểm | Kỳ vọng |
|---|---|---|
| NT-10, BR-10 | Gửi lại cùng `Idempotency-Key` và nội dung | Cùng mã hồ sơ; số hồ sơ không tăng |
| NT-11, BR-03/04 | Hai request đồng thời (test song song) | Đúng một thành công |
| NT-12 | `docker compose stop notification-service`, duyệt hồ sơ, `start` lại | Thông báo xuất hiện sau khi sống lại |
| NT-14 | `docker compose down` rồi `up -d --wait` (không `-v`) | Dữ liệu còn nguyên |
| NT-15 | Lấy `X-Trace-Id` của `POST /loans`, `docker compose logs | grep <id>` | Thấy log Loan, Credit Scoring, Approval (và Disbursement, Notification với nhánh duyệt) |
| NT-16 | Gọi `/internal/**` bằng token người dùng, kể cả khi người dùng bị gán nhầm role `SERVICE`; đăng nhập, F5, kiểm `localStorage` và `sessionStorage` | Bị từ chối; không có access/refresh/id token ở cả hai kho |
| NT-17 | `psql` bằng role `loan_app`, `SELECT` từ `customer_svc.customer` | `permission denied` |

Bảng truy vết BR/NFR/T/NT → test: `docs/traceability.md`.

## Port conflicts

If host port 8081 is taken, set `CUSTOMER_HOST_PORT=18081` in `deploy/.env` and `E2E_CUSTOMER_URL=http://localhost:18081` for the E2E run. The Compose project is named `abbank-lo-capstone` so its volumes never collide with other stacks.
