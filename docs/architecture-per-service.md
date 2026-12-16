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

Service nhỏ có thể thiếu package: `customer` không có `consumer`/`model`; `scoring` không có `repository`.
