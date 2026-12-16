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
| `repository` | Truy cập DB bằng Spring Data JPA (JPQL, derived query; native query chỉ khi JPQL không diễn đạt được) | Chứa nghiệp vụ |
| `model` | Entity, enum, quy tắc thuần (ví dụ `TransitionRules`, `Band`) | Phụ thuộc Spring web |
| `dto` | Request/response của API | Lộ entity ra ngoài |
| `client` | Gọi đồng bộ sang service khác, có Resilience4j (loan, approval) | |
| `channel` | Kênh thông báo giả lập (notification) | |

Ba quy tắc:
1. `controller` và `consumer` chỉ gọi `service`.
2. Mọi thay đổi trạng thái đi qua `service`, trong một transaction.
3. Ghi DB và ghi dòng `outbox_event` cùng transaction; không gọi Kafka trực tiếp.

Service nhỏ có thể thiếu package: `customer` không có `consumer`; `scoring` không có `dto`.

## Trạng thái

- Cả 7 service dùng Spring Data JPA; không còn `JdbcClient`/`JdbcTemplate` trong mã nguồn (main và test). Bảng `outbox_event` và `inbox_event` do `common-lib` ánh xạ thành entity (`OutboxEvent`, `InboxEvent`) và đăng ký qua `@AutoConfigurationPackage`, nên service không cần `@EntityScan`.
- Quy tắc 1 áp dụng cho cả 7 service: không controller hay consumer nào gọi thẳng repository.
- **Native query** (có `@Modifying`) chỉ dùng cho: `INSERT ... ON CONFLICT DO NOTHING` (idempotency, inbox, read model), `UPDATE ... now()` phía DB, `pg_advisory_xact_lock`, và `FOR UPDATE ... RETURNING` ở `LoanRepository.transition`.
- Lưu ý: sau một native update, entity đã nạp trong cùng persistence context sẽ cũ. Trong transaction chuyển trạng thái của loan, chỉ đọc trạng thái/`customerId` bằng JPQL scalar, không nạp entity `Loan`.
- `SchemaBoundaryIT` vẫn dùng `DriverManagerDataSource` chỉ để chạy Liquibase và kiểm tra quyền của role DB; đó là hạ tầng test, không phải truy cập dữ liệu.

## Lombok

Lombok (`provided`, managed by the Spring Boot BOM) is on every module; `lombok.config` sits in the repo root.

- `@Slf4j` replaces hand-written loggers (except `SimulatedChannel`, which uses a custom logger name).
- `@RequiredArgsConstructor` replaces constructors that only assign fields. Constructors with `@Value`/`@Qualifier` parameters stay manual because Lombok does not copy parameter annotations.
- Entities use `@Getter` (class or field level), `@Setter` only on fields that are really mutated, and `@NoArgsConstructor(access = PROTECTED)`. No `@Data`, `@EqualsAndHashCode` or `@ToString` on entities.
- DTOs and events stay `record`s.
