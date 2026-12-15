# Tổng quan — Đề bài theo từng service

**Nguồn gốc**: tài liệu này tách mục 7 (Đặc tả từng service) của
[`de-thi-capstone-loan-origination-microservices.md`](../de-thi-capstone-loan-origination-microservices.md)
thành 7 file riêng, mỗi file là đề bài đầy đủ cho một thành viên/nhóm phụ trách đúng một service.

**Cách dùng**: nếu làm theo nhóm, mỗi người lấy đúng một file trong danh sách dưới làm đề của mình.
Mỗi file tự chứa: bounded context, API, event, quy tắc nghiệp vụ (BR) hội tụ tại service đó, và các
điểm đề để mở mà người phụ trách service này phải tự chốt. **Các mục kiến trúc bắt buộc (mục 6),
hợp đồng event/error envelope (mục 8), yêu cầu phi chức năng (mục 9) và tiêu chí nghiệm thu (mục 11)
là chung cho toàn hệ thống — đọc ở tài liệu gốc, không lặp lại đầy đủ ở đây.**

## Danh sách đề từng service

Cột **Khung OpenAPI** là điểm khởi đầu, không phải đáp án: chỉ có security scheme và
`ErrorEnvelope` (bắt buộc theo mục 8.3) được viết sẵn; `paths` để trống kèm comment TODO —
path, method, request/response schema của từng nghiệp vụ là phần bạn thiết kế rồi điền vào, đúng
yêu cầu mục 6.7 "mỗi API phải có đặc tả OpenAPI, viết trước khi viết code".

| # | Service | File đề | Khung OpenAPI | Port | Schema |
|---|---|---|---|---|---|
| 1 | Customer | [de-bai-customer-service.md](de-bai-customer-service.md) | [openapi/customer-service.yaml](openapi/customer-service.yaml) | 8081 | `customer_svc` |
| 2 | Loan | [de-bai-loan-service.md](de-bai-loan-service.md) | [openapi/loan-service.yaml](openapi/loan-service.yaml) | 8082 | `loan_svc` |
| 3 | Credit Scoring | [de-bai-credit-scoring-service.md](de-bai-credit-scoring-service.md) | [openapi/scoring-service.yaml](openapi/scoring-service.yaml) | 8083 | `scoring_svc` |
| 4 | Approval | [de-bai-approval-service.md](de-bai-approval-service.md) | [openapi/approval-service.yaml](openapi/approval-service.yaml) | 8084 | `approval_svc` |
| 5 | Disbursement | [de-bai-disbursement-service.md](de-bai-disbursement-service.md) | [openapi/disbursement-service.yaml](openapi/disbursement-service.yaml) | 8085 | `disbursement_svc` |
| 6 | Notification | [de-bai-notification-service.md](de-bai-notification-service.md) | [openapi/notification-service.yaml](openapi/notification-service.yaml) | 8086 | `notification_svc` |
| 7 | Admin | [de-bai-admin-service.md](de-bai-admin-service.md) | [openapi/admin-service.yaml](openapi/admin-service.yaml) | 8087 | `admin_svc` |

## Những thứ KHÔNG lặp lại trong từng file (xem tài liệu gốc)

- **Kiến trúc bắt buộc** (mục 6: schema-per-service, choreography saga trên Kafka, Outbox/Inbox,
  bảo mật Keycloak + hai nhóm filter chain, `common-lib`, Docker Compose) — áp dụng cho MỌI service,
  không có ngoại lệ.
- **Event envelope** và **error envelope** chung (mục 8.1, 8.3) — một định dạng duy nhất cho toàn
  hệ thống, không service nào tự định nghĩa riêng.
- **Yêu cầu phi chức năng** (mục 9) và **kiểm thử bắt buộc** (mục 10) — áp dụng cho mọi service.
- **Tiêu chí nghiệm thu** (mục 11) — chấm trên hệ thống chạy, không chấm theo từng service riêng lẻ.

## Quy tắc nghiệp vụ (BR) — hội tụ tại service nào

Bảng này chỉ là **bản đồ điều hướng**; nội dung đầy đủ từng BR nằm trong file của service đó và
trong tài liệu gốc mục 4.

| BR | Nội dung ngắn | Service hội tụ chính |
|---|---|---|
| BR-01 | Mã hồ sơ duy nhất, không lộ số lượng, sắp xếp theo thời gian | Loan |
| BR-02 | Validate input, lỗi chỉ rõ trường sai | Loan |
| BR-03 | Một khách hàng chỉ một hồ sơ đang xử lý, đồng thời vẫn đúng | Loan |
| BR-04 | Một hồ sơ chỉ một quyết định cuối cùng | Approval |
| BR-05 | Hồ sơ đã từ chối không bao giờ được duyệt lại | Approval |
| BR-06 | Chỉ người có quyền phê duyệt mới quyết định được | Approval |
| BR-07 | Không ai giữ cả hai quyền phê duyệt + quản trị | Approval, Admin |
| BR-08 | Khách hàng không xem hồ sơ của khách khác | Loan, Disbursement, Notification |
| BR-09 | Khách hàng không bao giờ thấy điểm tín dụng | Credit Scoring, Loan |
| BR-10 | Retry do timeout không tạo hồ sơ trùng (ưu tiên hơn BR-03) | Loan |
| BR-11 | Event redelivery không gây tác động lần hai | Credit Scoring, Approval, Disbursement, Notification |
| BR-12 | Hồ sơ đã huỷ không vào hàng chờ / không quyết định / không giải ngân | Loan, Approval, Disbursement |
| BR-13 | Huỷ và đánh giá xảy ra cùng lúc: đúng một bên thắng | Loan |
| BR-14 | Retry có hạn mức, hết hạn mức thì FAILED tường minh | Mọi service có consumer Kafka |
| BR-15 | Mỗi hồ sơ được duyệt tối đa một lần giải ngân | Disbursement |
| BR-16 | Hành động bù trừ phải idempotent | Disbursement |
| BR-17 | Công thức điểm tín dụng phải tất định | Credit Scoring |

## Những điểm đề để mở (mục 12) — ai quyết định cái gì

| # | Câu hỏi | Ai quyết định chính |
|---|---|---|
| 1 | Công thức điểm tín dụng | Credit Scoring |
| 2 | Hạn mức retry, backoff | Chung — nên thống nhất qua `common-lib`, nhưng từng service tự áp dụng |
| 3 | Định dạng mã hồ sơ | Loan |
| 4 | Sửa hồ sơ đã gửi hay phải huỷ rồi gửi lại | Loan |
| 5 | Nhân viên tự chỉ định hay hàng chờ chung | Approval |
| 6 | Thông báo cần xác nhận đã đọc không | Notification |
| 7 | Hồ sơ và thông báo lưu bao lâu | Loan, Notification |
| 8 | Ngôn ngữ và accessibility của giao diện | Frontend (ngoài phạm vi 7 service) |

Mỗi quyết định phải được **ghi lại kèm lý do** trong đặc tả của người phụ trách service tương ứng.
