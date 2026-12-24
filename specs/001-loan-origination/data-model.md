# Data Model: Loan Origination

Một PostgreSQL, 7 schema (`<svc>_svc`). Mỗi schema do `Liquibase changelog có version` tạo; mọi service có thêm `outbox_event` và `inbox_event` (trừ Customer không dùng Kafka). Kiểu và ràng buộc dưới đây là hợp đồng cho changelog; tên cột là gợi ý ổn định. Thời gian dùng `timestamptz`.

## Bảng dùng chung (Loan, Credit Scoring, Approval, Disbursement, Notification, Admin)

| Bảng | Cột chính | Ràng buộc |
|---|---|---|
| `outbox_event` | `seq bigserial PK`, `event_id uuid UNIQUE`, `aggregate_id uuid`, `topic`, `event_type`, `payload jsonb` (đã bọc envelope), `created_at`, `sent_at null` | Chỉ mục `(sent_at IS NULL, seq)`; ghi cùng giao dịch nghiệp vụ |
| `inbox_event` | `event_id uuid`, `consumer text`, `processed_at`, `outcome text` | `PRIMARY KEY (event_id, consumer)` (BR-11) |

## Customer (`customer_svc`)

`customer`: `id uuid PK` (**bằng `sub` của Keycloak**, nên `customerId` ở mọi nơi trong hệ thống là `sub`), `full_name`, `email` (không UNIQUE), `phone null`, `active boolean NOT NULL DEFAULT true` (đồng bộ từ `enabled` của Keycloak mỗi lần kiểm `eligibility`), `created_at`, `updated_at`. Dòng được tạo lúc cần bằng `INSERT ... ON CONFLICT (id) DO UPDATE` từ dữ liệu Keycloak. Không có dữ liệu service khác.

## Loan (`loan_svc`)

`loan`: `id uuid PK` (UUIDv7), `customer_id uuid NOT NULL`, `amount bigint`, `term_months int`, `purpose text`, `declared_monthly_income bigint`, `currency char(3) DEFAULT 'VND'`, `status text NOT NULL`, `created_at`, `updated_at`, `closed_at null`.
- `CHECK` miền giá trị: `amount BETWEEN 10000000 AND 2000000000`, `term_months BETWEEN 6 AND 60`, `char_length(purpose) BETWEEN 10 AND 500`, `declared_monthly_income BETWEEN 5000000 AND 500000000`, `currency = 'VND'`, `status IN (7 trạng thái)` (BR-02 lớp cuối).
- `UNIQUE INDEX uq_loan_one_active ON loan(customer_id) WHERE status IN ('PENDING','SCORING','WAITING_APPROVAL')` (BR-03).
- `loan_transition_rule(from_status, to_status, PRIMARY KEY(both))`: nguồn định nghĩa duy nhất của tập chuyển; trigger `BEFORE UPDATE OF status` từ chối cặp không có trong bảng.
- `loan_status_history(id bigserial PK, loan_id FK, from_status null, to_status, cause text, event_id null, occurred_at)`.
- `idempotency_key(customer_id, key text, request_hash char(64), loan_id uuid, created_at, PRIMARY KEY (customer_id, key))` (BR-10); `loan_id` là FK tới `loan(id)` `DEFERRABLE INITIALLY DEFERRED` để chèn khoá **trước** hồ sơ trong cùng giao dịch.
- `loan_event_rejection(id bigserial PK, loan_id, event_id, event_type, reason, rejected_at)` bản ghi bên thua tường minh (BR-13).
- `loan_timeline_note(id, loan_id, kind, occurred_at)` ghi kết quả giải ngân để hiển thị (không đổi trạng thái).

### Bảng luật chuyển trạng thái (seed của `loan_transition_rule`)

| Từ | Đến |
|---|---|
| (INSERT) | `PENDING` |
| `PENDING` | `SCORING`, `CANCELLED`, `FAILED` |
| `SCORING` | `WAITING_APPROVAL`, `CANCELLED`, `FAILED` |
| `WAITING_APPROVAL` | `APPROVED`, `REJECTED`, `FAILED` |
| `APPROVED`, `REJECTED`, `CANCELLED`, `FAILED` | (không có) |

Khớp bảng trong spec; `WAITING_APPROVAL → FAILED` chỉ phát sinh từ `ApprovalEnqueueFailed` khi chưa có quyết định.

## Credit Scoring (`scoring_svc`)

`credit_assessment`: `id uuid PK`, `loan_id uuid UNIQUE NOT NULL`, `customer_id`, `score int`, `band text CHECK IN ('ELIGIBLE','MANUAL_REVIEW','NOT_ELIGIBLE')`, `ruleset_version int`, `input_snapshot jsonb`, `assessed_at`.
- Bất biến: role app chỉ có `INSERT, SELECT`; trigger chặn `UPDATE/DELETE`; `UNIQUE(loan_id)` là lớp chặn cuối của BR-11 (sau Inbox).
- `scoring_failure(loan_id UNIQUE, reason, failed_at)` ghi thất bại vĩnh viễn; Credit Scoring không chấm lại hồ sơ đã có dòng này (kể cả khi bị replay).

## Approval (`approval_svc`)

`approval_queue_entry`: `loan_id uuid PK`, `customer_id`, `amount`, `term_months`, `purpose`, `declared_monthly_income`, `score int`, `band text`, `state text CHECK IN ('QUEUED','DECIDED','ENQUEUE_FAILED','VOID')`, `queued_at`. `VOID` đánh dấu hồ sơ Loan báo đã huỷ hoặc `FAILED` (không hiển thị, không quyết định được).
- `approval_queue_entry.trace_id varchar(64) null`: traceId của `ScoringCompleted` đã đưa hồ sơ vào hàng chờ; event quyết định mang lại traceId gốc này (NFR-06).
- `approval_decision`: `loan_id uuid PK/UNIQUE FK`, `outcome text CHECK IN ('APPROVED','REJECTED')`, `decided_by uuid` (= `sub` của nhân viên), `decided_at`, `reject_reason_code text CHECK IN ('INSUFFICIENT_INCOME','HIGH_DEBT_RATIO','INCOMPLETE_INFORMATION','POLICY','OTHER')`, `internal_note text null`, `CHECK ((outcome='REJECTED') = (reject_reason_code IS NOT NULL))`. Chỉ `reject_reason_code` đi ra khỏi Approval (event, thông báo); `internal_note` không bao giờ rời Approval và không hiện cho khách hàng (BR-09, vì nhân viên thấy điểm).
- Quyết định chạy: `UPDATE approval_queue_entry SET state='DECIDED' WHERE loan_id=? AND state='QUEUED'`, rồi `INSERT approval_decision` cùng giao dịch; thua → `409`. (BR-04, BR-05 vì quyết định không đổi, FR-022a.)

## Disbursement (`disbursement_svc`)

`disbursement`: `id uuid PK`, `loan_id uuid UNIQUE`, `customer_id`, `amount bigint`, `status text CHECK IN ('PROCESSING','SUCCEEDED','FAILED','COMPENSATED')`, `failure_reason null`, `simulated boolean NOT NULL DEFAULT true`, `created_at`, `updated_at` (BR-15).
- `disbursement_compensation`: `loan_id uuid UNIQUE FK`, `compensated_at`, `reason` (BR-16).
- Vòng đời: `PROCESSING → SUCCEEDED` hoặc `PROCESSING → FAILED → COMPENSATED`; hai bước sau cùng nằm **trong một giao dịch** cùng bản ghi bù trừ và hai outbox (`DisbursementFailed`, `DisbursementCompensated`), nên không có trạng thái `FAILED` dừng lại.

## Notification (`notification_svc`)

`notification`: `id uuid PK`, `customer_id` (= `sub`), `loan_id`, `type text CHECK IN ('APPROVED','REJECTED','DISBURSED','DISBURSEMENT_COMPENSATED','LOAN_FAILED')`, `content text`, `simulated boolean NOT NULL DEFAULT true`, `created_at`, `read_at null`, `UNIQUE (loan_id, type)` (BR-11). Chỉ chủ sở hữu được `read_at`.

## Admin (`admin_svc`)

- `loan_overview`: `loan_id PK`, `customer_id`, `amount`, `term_months`, `status`, `score null`, `band null`, `decided_by null`, `failure_claim text null` (tín hiệu `ScoringFailed`/`ApprovalEnqueueFailed`, không đổi `status`), `last_event_id`, `updated_at`, `created_at`. `status` chỉ do `LoanSubmitted`, `ScoringCompleted`, `ApprovalApproved/Rejected`, `LoanCancelled`, `LoanFailed` đặt; trạng thái cuối không bị ghi đè.
- `permission_change_log`: `id`, `actor`, `target_subject`, `action ('GRANT','REVOKE','CREATE','DISABLE')`, `role null`, `result ('OK','REJECTED')`, `reason null`, `at`; bất biến (không UPDATE/DELETE).
- `replay_log`: `id`, `actor`, `failed_event_id`, `loan_id`, `result ('REPLAYED','REFUSED')`, `reason null`, `at`; bất biến.
- `failed_event`: `id`, `topic` (`<nguồn>.DLT`), `partition`, `kafka_offset`, `event_id null`, `loan_id null`, `consumer_group`, `payload jsonb`, `exception text`, `seen_at`; `UNIQUE (topic, partition, kafka_offset)`. Bản ghi thiếu `loan_id` hoặc `event_id` không replay được.

## Quan hệ logic giữa service (không có khoá ngoại xuyên schema)

`loan.id` được tham chiếu bằng giá trị (không FK) trong `credit_assessment.loan_id`, `approval_*.loan_id`, `disbursement.loan_id`, `notification.loan_id`, `loan_overview.loan_id`. Customer được tham chiếu bằng `customer_id`. Không JOIN/view xuyên schema.
