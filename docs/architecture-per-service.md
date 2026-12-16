# Kiến trúc bên trong một service

Mọi service dùng cùng một khuôn 3 lớp. Luồng chỉ đi một chiều:

```
controller ─┐
            ├─> service ─> repository ─> Postgres
consumer  ──┘        └──> (outbox) ─> Kafka (qua OutboxRelay của common-lib)
```

| Package | Việc của nó | Không được làm |
|---|---|---|
| `controller` | Nhận HTTP, kiểm quyền, gọi `service`, trả DTO | Chứa nghiệp vụ, gọi repository trực tiếp |
| `consumer` | Nhận Kafka qua `EnvelopeProcessor`, gọi `service`; `*DeadLetterHook` ghi nhận DLT | Chứa nghiệp vụ, gọi `KafkaTemplate` |
| `service` | Toàn bộ nghiệp vụ, mỗi thao tác ghi nằm trong một `@Transactional` | Biết về HTTP hoặc Kafka |
| `repository` | Truy cập DB (loan: Spring Data JPA; các service còn lại: `JdbcClient`) | Chứa nghiệp vụ |
| `model` | Entity, enum, quy tắc thuần (ví dụ `TransitionRules`, `Band`) | Phụ thuộc Spring web |
| `dto` | Request/response của API | Lộ entity ra ngoài |
| `client` | Gọi đồng bộ sang service khác, có Resilience4j (loan, approval) | |
| `channel` | Kênh thông báo giả lập (notification) | |

Ba quy tắc:
1. `controller` và `consumer` chỉ gọi `service`.
2. Mọi thay đổi trạng thái đi qua `service`, trong một transaction.
3. Ghi DB và ghi dòng `outbox_event` cùng transaction; không gọi Kafka trực tiếp.

Service nhỏ có thể thiếu package: `customer` không có `consumer`/`model`; `scoring` không có `dto`.

## Trạng thái

Quy tắc 1 đã áp dụng cho cả 7 service: không controller hay consumer nào còn gọi thẳng `JdbcClient`, `*Store` hay `*Repository`. Ngoại lệ nhỏ: `CustomerController` import kiểu `CustomerRow` của repository để dựng response; nó vẫn chỉ gọi `CustomerService`.

**Chưa tách hết SQL khỏi `service`:** các service giao dịch vẫn dùng `JdbcClient` trực tiếp, vì SQL ở đó gắn chặt với khoá và transaction (`FOR UPDATE`, advisory lock, ghi outbox cùng lúc):
- loan: `SubmitLoanService`, `CancelLoanService`, `FailLoanService`, `LoanQueryService`, `LoanTransitions`
- disbursement: `DisbursementService`, `CompensationService`
- notification: `NotificationService`
- admin: `AccountService`

Quy ước hiện tại: *SQL đọc đơn giản và ghi bản ghi nằm ở `repository`; SQL cần khoá hoặc gộp nhiều câu lệnh trong một transaction được phép nằm trong `service`.* Việc chuyển nốt phần này sang `repository` chưa làm.
