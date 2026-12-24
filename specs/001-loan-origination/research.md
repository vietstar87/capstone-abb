# Research & Decisions: Loan Origination

Mỗi quyết định theo dạng: **Decision** · **Rationale** · **Alternatives considered**. Mã BR/NFR/T/NT theo đề. Không còn `NEEDS CLARIFICATION` nào mở. Các mục đánh dấu `[RT-n]` đến từ phiên red-team 2026-12-15 (xem `plan.md` mục Red Team Review).

## A. Các điểm đề để mở (đề mục 12)

### A1. Công thức điểm tín dụng giả lập (12.1, BR-17, T-05)
- **Decision**: Công thức v1, chỉ dùng số nguyên (không float, không đồng hồ, không ngẫu nhiên). Đầu vào: `amount`, `termMonths`, `declaredMonthlyIncome`.
  - `ratioBp = floor(amount * 10000 / (termMonths * declaredMonthlyIncome))` (gánh nặng trả hàng tháng so với thu nhập, đơn vị điểm cơ bản; không tính lãi vì là giả lập).
  - `ratioPoints`: `ratioBp ≤ 1000` → 400; `≤ 2000` → 300; `≤ 3000` → 200; `≤ 4500` → 100; còn lại 0.
  - `incomePoints`: thu nhập `≥ 50.000.000` → 200; `≥ 20.000.000` → 150; `≥ 10.000.000` → 100; còn lại 50.
  - `termPoints`: `termMonths ≤ 12` → 100; `≤ 36` → 70; còn lại 40.
  - `score = 300 + ratioPoints + incomePoints + termPoints` (khoảng 390..1000).
  - Khung: `score ≥ 700` → `ELIGIBLE`; `500..699` → `MANUAL_REVIEW`; `< 500` → `NOT_ELIGIBLE`.
  - `rulesetVersion` là số nguyên, hiện là `1`; đổi công thức phải tăng số này.
- **Rationale**: tất định tuyệt đối (BR-17); số nguyên tránh sai khác làm tròn giữa JVM; mọi khung điểm đều đạt được; điểm 500 và 700 đạt chính xác được bằng bộ đầu vào cụ thể (ví dụ `ratioPoints=0, incomePoints=100, termPoints=100 → 500`; `200+100+100 → 700`) để viết test biên T-05. Mọi điểm đều là bội số của 10 nên biên 499/699 kiểm bằng hàm phân khung thuần, còn 500/700 kiểm cả qua công thức.
- **Alternatives**: lãi suất kép (loại: phức tạp); băm mã hồ sơ (loại: phi nghiệp vụ); điểm thập phân (loại: rủi ro làm tròn).

### A2. Hạn mức retry và backoff (12.2, BR-14, NFR-04) [RT-6]
- **Decision**:
  - Consumer Kafka (mọi service): `DefaultErrorHandler` + `ExponentialBackOff(initial=1000ms, multiplier=2, max=8000ms)`, **4 lần thử lại** (5 lần xử lý, tổng chờ ≈ 15s). Lỗi không thể phục hồi (payload hỏng, vi phạm envelope, `eventType` lạ) → ghi `.DLT` ngay, không retry.
  - **Phân loại lỗi bằng allowlist, không bằng "cảm giác"** (cấu hình trong `common-lib`):
    - *Hạ tầng* (không tính vào 4 lần): SQLState lớp `08` (kết nối), `57P01/57P02/57P03` (DB tắt/khởi động), `53300` (hết kết nối), lỗi lấy connection từ pool, Kafka broker không sẵn sàng. Với nhóm này container tạm dừng, thử lại backoff 5s, **tối đa 10 phút**; quá 10 phút xử lý như hết hạn mức (ghi `.DLT` + đường lỗi của service). Nhờ đó dừng hạ tầng ngắn không làm `FAILED` oan (NT-12), nhưng không có vòng chờ vô hạn (NFR-04).
    - *Riêng message* (tính vào 4 lần): mọi lỗi còn lại, kể cả timeout truy vấn/khoá (`57014`, `55P03`), deadlock `40P01`, tuần tự hoá `40001`, vi phạm ràng buộc.
  - Consumer không gọi service nào khác khi xử lý event (không có phụ thuộc đồng bộ để "chưa sẵn sàng").
  - Hết hạn mức → recoverer nguyên tử (B3b). Mọi `.DLT` đặt tên `<topic nguồn>.DLT` (đúng bốn tên: `loan-applications.DLT`, `scoring-results.DLT`, `approval-decisions.DLT`, `disbursements.DLT`), không có `Loan.DLT`.
  - REST nội bộ (Resilience4j, `common-lib`): timeout 2s, retry 3 lần (200ms, ×2), circuit breaker mở khi ≥50% lỗi trên 10 lần gọi, nửa mở sau 10s.
  - Outbox relay: lỗi phát do Kafka chưa sẵn sàng thì thử lại vô hạn với backoff (sự cố hạ tầng, không gắn với một message).
- **Ngân sách thời gian (NFR-07/08)**: mỗi topic **6 partition**, `concurrency` của listener = 3 (≤ số partition), key = mã hồ sơ nên hồ sơ phân tán đều. Đường thành công không retry: relay poll ≤ 300ms, hai hop consumer ≈ vài trăm ms, hai lần relay → dự kiến vài giây, nhỏ hơn 60s với biên lớn. Trường hợp xấu "một lần thử lại tại mỗi hop" ≈ 2 × 15s = 30s, vẫn < 60s. Retry chặn đầu hàng trên partition: các kịch bản ép lỗi của E2E gắn tag `@serial` và chạy ở pass riêng sau pass song song, để NFR-07 được đo không bị chúng làm chậm; có thêm test chèn lỗi tạm thời ở từng hop. Bộ nhớ đệm chi tiết hồ sơ: xoá khoá tại mỗi chuyển trạng thái, TTL 30s là biên an toàn cho NFR-08.
- **Rationale**: allowlist tường minh tránh message hỏng bị coi là hạ tầng và chặn cả consumer; trần 10 phút trả lời BR-14/NFR-04.
- **Alternatives**: retry vô hạn (loại: vi phạm BR-14/NFR-04); chỉ 1-2 lần (loại: Keycloak/Kafka khởi động lại làm hồ sơ `FAILED` oan).

### A3. Định dạng mã hồ sơ (12.3, BR-01)
- **Decision**: UUIDv7 (RFC 9562), sinh ở ứng dụng, lưu cột `uuid`, biểu diễn API là chuỗi UUID chữ thường; sắp xếp theo `id` là sắp xếp theo thời gian tạo.
- **Rationale**: không lộ số lượng hồ sơ; sắp xếp theo thời gian (48 bit mili-giây đầu); kiểu `uuid` gốc của PostgreSQL; dùng làm Kafka key và `aggregateId`; biết mã không cho quyền truy cập (BR-08 kiểm chủ sở hữu riêng). Thư viện sinh UUIDv7 (ví dụ `uuid-creator`) chốt ở task khởi tạo `common-lib`.
- **Alternatives**: UUIDv4 (loại: không sắp xếp được); ULID (loại: cần cột chuỗi); số tuần tự (loại: lộ số lượng).

### A4. Sửa hồ sơ, hàng chờ, xác nhận đọc, lưu trữ, ngôn ngữ (12.4–12.8)
- **Decision**: theo bảng quyết định trong spec: không sửa; hàng chờ chung; thông báo có `read_at`; lưu vô thời hạn; giao diện tiếng Việt kèm bàn phím/ARIA cơ bản.

### A5. Các câu hỏi thiết kế do đề đặt ra (mục 5, 7.7, 8.1, 8.2)
- **Kết quả giải ngân có là trạng thái hồ sơ không (mục 5)**: không (xem spec "Quyết định").
- **Read model Admin (7.7)**: Admin tiêu thụ cả 4 topic, `upsert` theo mã hồ sơ vào `loan_overview` của chính nó (B5). Đọc không gọi service nào nên chịu được service khác chết.
- **Message key luôn là mã hồ sơ (8.1)**: mọi event của một hồ sơ nằm cùng một partition nên một consumer xử lý theo đúng thứ tự phát. Nếu thiếu, `LoanCancelled` có thể bị xử lý trước `LoanSubmitted`, hoặc hai quyết định cùng hồ sơ chạy song song trên hai instance, làm hỏng giả định của BR-04 và BR-13.
- **Huỷ hồ sơ tới Admin (8.2)**: `LoanCancelled` đi trên `loan-applications` (cùng topic với `LoanSubmitted`, khác `eventType`); Credit Scoring chỉ phản ứng với `LoanSubmitted`, bỏ qua loại khác một cách tường minh (log DEBUG, vẫn commit offset).
- **Cơ chế ép thất bại (7.5)**: profile `sim` (bật sẵn trong Compose, ghi nhãn giả lập): Disbursement thất bại khi `amount % 1000 == 666`; Credit Scoring thất bại vĩnh viễn khi `amount % 1000 == 999`. Tất định.

## B. Thiết kế kỹ thuật

### B1. Bảo mật, vai trò và hai lớp chặn BR-07 [RT-7, RT-8, RT-9, RT-12]
- **Danh tính**: `customerId` ≡ `sub` của Keycloak (UUID) ở mọi nơi: `customer.id = sub`, `loan.customer_id`, event payload. Mỗi service kiểm sở hữu cục bộ bằng `jwt.sub == customer_id`, không cần gọi Customer (BR-08). [RT-2]
- **Realm**: role `CUSTOMER`, `OFFICER`, `ADMIN`, `SERVICE`. `accessTokenLifespan = 300s` đặt tường minh. Client SPA (public, Authorization Code + PKCE) có mapper audience cố định gồm `customer-service`, `loan-service`, `approval-service`, `disbursement-service`, `notification-service`, `admin-service` (Credit Scoring không có API công khai). Mỗi service có client confidential `client_credentials` với audience mapper chỉ trỏ tới service đích được phép; tắt full-scope và bỏ scope mặc định `roles`/audience-resolve ở client S2S. Client `e2e-client` (direct access grants) và `e2e-verifier` (S2S) chỉ tồn tại ở profile kiểm thử.
- **Hai `SecurityFilterChain`** (`common-lib`, tất cả validate issuer, chữ ký, hạn dùng, `aud` chứa mã service):
  - `/api/v1/**`: role người dùng; `azp` phải thuộc allowlist `{spa, e2e-client}`; **từ chối** token có role `SERVICE`.
  - `/internal/**`: bắt buộc role `SERVICE` + audience đúng + `azp` thuộc allowlist **theo từng endpoint** (Customer chỉ nhận `loan-service`; Loan chỉ nhận `approval-service`; endpoint kiểm thử chỉ nhận `e2e-verifier` ở profile kiểm thử); **từ chối** token có `sid` (phiên người dùng) hoặc `azp=spa`. Nhờ đó cấp nhầm role `SERVICE` cho người dùng trong Keycloak cũng không mở được `/internal/**`.
- **Issuer**: ghim `KC_HOSTNAME=http://localhost:8080` và `KC_HOSTNAME_BACKCHANNEL_DYNAMIC=false` để mọi token có cùng `iss`. Service cấu hình `jwk-set-uri=http://keycloak:8080/realms/loan/protocol/openid-connect/certs` (kênh sau) và validator issuer đặt cố định `http://localhost:8080/realms/loan`. T-01 kiểm cả token người dùng lẫn token S2S qua cùng validator. [RT-12]
- **BR-07 lớp 1 (Admin, lúc cấp quyền)**: mỗi lần cấp/thu hồi chạy trong một giao dịch `admin_svc` giữ `pg_advisory_xact_lock(hashtext(subject))` (đúng cho nhiều instance). Trong khoá: đọc **vai trò hiệu lực** của người dùng (`GET /users/{id}/role-mappings/realm/composite`, gồm composite và nhóm), cấp, đọc lại; nếu xuất hiện tổ hợp `OFFICER`+`ADMIN` thì thu hồi quyền vừa cấp, ghi `permission_change_log` kết quả `REJECTED` và trả `409 ROLE_CONFLICT`. Mỗi lần đổi quyền Admin gọi `POST /users/{id}/logout` để thu hồi phiên. Test T-04 song song: hai Admin cấp `OFFICER` và `ADMIN` đồng thời cho cùng người, đúng một thành công. [RT-7]
- **BR-07 lớp 2 + tách nhiệm vụ (Approval, lúc quyết định)**: (a) JWT chứa cả `OFFICER` và `ADMIN` → `403 ROLE_CONFLICT`; (b) tra vai trò hiệu lực hiện tại trong Keycloak (client `approval-service` có quyền đọc người dùng), thiếu `OFFICER` hoặc có `ADMIN` → `403`; Keycloak không trả lời → `503` (không cho qua); (c) `jwt.sub == queue_entry.customer_id` → `403 SELF_DECISION`. Nhờ (b), token cũ còn hạn không vượt được thay đổi quyền vừa làm. [RT-8]
- **Secret**: `deploy/.env.example` chỉ chứa placeholder rỗng. `scripts/init-env.sh` (gọi bởi `e2e.sh` và quickstart) sinh ngẫu nhiên secret/mật khẩu thiếu vào `deploy/.env` (bị `.gitignore`); `realm-init` render template realm từ môi trường. Tài khoản mẫu nhận mật khẩu sinh ngẫu nhiên. E2E tự tạo người dùng qua Keycloak Admin REST (`KeycloakUserFactory`, client `e2e-verifier`) với `password` cấp trực tiếp, `temporary=false`; Admin Service chỉ được dùng để tạo tài khoản trong feature kiểm thử Admin (US7), vì US1-US6 không được phụ thuộc vào nó. [RT-13]
- **Alternatives**: một gateway (cấm); chỉ dựa vào role `SERVICE` (loại: gán nhầm trong Keycloak mở `/internal/**`).

### B2. Dữ liệu và ranh giới schema (T-03)
- **Decision**: Một database, 7 schema. Mỗi service có `<svc>_migrator` (chủ schema, chạy Liquibase) và `<svc>_app` (DML trên chính schema; Credit Scoring chỉ `INSERT, SELECT` trên `credit_assessment`). Không role nào có quyền trên schema khác; thu hồi quyền `PUBLIC` trên schema `public`. Hibernate `ddl-auto=validate`. **Keycloak dùng database riêng `keycloak`** trên cùng máy chủ PostgreSQL (hạ tầng, không phải service) để dữ liệu danh tính sống qua `down`/`up` (NT-14). [RT-12]
- **Rationale**: T-03 đăng nhập bằng role service A và kỳ vọng `permission denied` ở schema B (NT-17); bất biến bản ghi đánh giá bằng quyền DB cộng trigger.
- **Alternatives**: một role chung (loại: vi phạm II); schema do Hibernate sinh (loại: vi phạm II).

### B3. Saga, Outbox/Inbox và quyền quyết định `FAILED` [RT-3, RT-4, RT-6]
- **Outbox**: bảng `outbox_event` ghi cùng giao dịch với thay đổi nghiệp vụ. Relay mỗi service poll mỗi ≤300ms; mỗi batch chạy trong một giao dịch có `pg_try_advisory_xact_lock(hashtext(service))` (khoá theo giao dịch, không giữ theo connection của pool), đọc theo `seq`, gửi đồng bộ (acks=all, idempotence, key = `aggregateId`), đánh dấu `WHERE sent_at IS NULL`. Gửi trùng do lỗi giữa chừng được Inbox của consumer hấp thụ. Giữ thứ tự theo hồ sơ.
- **Inbox**: `inbox_event(event_id, consumer, outcome)` chèn trong cùng giao dịch xử lý; trùng khoá thì bỏ qua (BR-11) và vẫn commit offset. Commit offset thủ công sau khi commit DB. Với record không đọc được `eventId`, khoá là `topic-partition-offset`.
- **Loan là nguồn duy nhất của `FAILED` (D-2)**:
  - `ScoringFailed` (`scoring-results`) và `ApprovalEnqueueFailed` (`approval-decisions`) chỉ là **tín hiệu đầu vào cho Loan**.
  - Loan chuyển `FAILED` bằng cập nhật có điều kiện từ `PENDING/SCORING/WAITING_APPROVAL` (WAITING_APPROVAL chỉ khi chưa có quyết định) và, **chỉ khi thắng**, ghi outbox `LoanFailed` (topic `loan-applications`, payload có `cause`).
  - Notification tạo đúng một `LOAN_FAILED` từ `LoanFailed` (khoá `(loan_id, type)`); Admin đặt trạng thái `FAILED` từ `LoanFailed`; `ScoringFailed`/`ApprovalEnqueueFailed` chỉ được Admin lưu thành `failure_claim`, không đổi trạng thái.
  - Huỷ thắng thì `ScoringFailed` bị Loan từ chối tường minh, không có `LoanFailed`, nên không có thông báo sai; Admin không bao giờ kẹt `FAILED` cho hồ sơ huỷ.
  - Lỗi riêng của message phía Loan: với `ScoringCompleted`/`ScoringFailed`/`ApprovalEnqueueFailed`, recoverer của Loan chuyển hồ sơ `FAILED` (`cause=LOAN_PROCESSING_FAILED`) và phát `LoanFailed`. Loan suy ra chuyển trạng thái **chỉ từ envelope** (`aggregateId`, `eventType`), không phụ thuộc payload, nên "poison" chỉ còn là envelope hỏng. Với `ApprovalApproved/Rejected` và `Disbursement*` Loan **không bao giờ** tự `FAILED` (quyết định đã có): hết hạn mức thì vào `approval-decisions.DLT`/`disbursements.DLT`, hiện trong Admin và chờ replay; đây là rủi ro còn lại được chấp nhận và ghi tường minh.
  - Producer kiểm JSON Schema (từ `contracts/events/`) trong `common-lib` trước khi ghi outbox để hạn chế message hỏng ngay từ nguồn.
- **B3b. Recoverer nguyên tử** (`common-lib`): một giao dịch DB duy nhất: (1) `INSERT inbox_event(..., outcome='DEAD_LETTERED') ON CONFLICT DO NOTHING`, nếu 0 dòng thì chỉ ack; (2) hook của service (Credit Scoring: `scoring_failure ... ON CONFLICT DO NOTHING` + outbox `ScoringFailed`; Approval: dòng `ENQUEUE_FAILED` + outbox `ApprovalEnqueueFailed`; Loan và Disbursement theo mục này và B3c); (3) outbox dòng nhắm tới `<topic nguồn>.DLT` giữ nguyên byte, key và header gốc, kèm header `x-consumer-group` và `x-exception`; commit rồi ack. DLT do relay phát, không gửi trực tiếp, nên không còn cửa sổ crash giữa gửi DLT và ghi dòng lỗi. `loanId` lấy từ Kafka key; `customerId` không còn bắt buộc trong payload thất bại vì Loan biết khách hàng của hồ sơ.
- **B3c. Disbursement** [RT-5]: một giao dịch xử lý `ApprovalApproved`: inbox + `disbursement(PROCESSING)`; chạy bước giả lập; thành công → `SUCCEEDED` + outbox `DisbursementSucceeded`. Thất bại ép buộc (hoặc recoverer khi hết hạn mức) → trong **cùng giao dịch** `FAILED` rồi `COMPENSATED` + bản ghi bù trừ (`UNIQUE(loan_id)`) + outbox `DisbursementFailed` và `DisbursementCompensated`. Thất bại ép buộc là kết quả nghiệp vụ tất định, không retry. Không có endpoint `/compensate`; BR-16 được kiểm bằng test tích hợp gọi trực tiếp thành phần bù trừ hai lần (`ON CONFLICT DO NOTHING`, đúng một bản ghi và một event).
- **Bảng bù trừ theo từng bước saga** (nguyên tắc III, đề 6.3):

  | Bước | Thất bại | Hành động bù trừ / kết cục | Tính idempotent |
  |---|---|---|---|
  | Gửi hồ sơ | Khách hàng không hợp lệ hoặc quá giới hạn | Không tạo hồ sơ | không có trạng thái để lặp |
  | Chấm điểm | Hết hạn mức | `scoring_failure` + `ScoringFailed` → Loan `FAILED` → `LoanFailed` → thông báo | `UNIQUE(loan_id)` + inbox |
  | Đưa vào hàng chờ | Hết hạn mức | dòng `ENQUEUE_FAILED` + `ApprovalEnqueueFailed` → Loan `FAILED` | PK `loan_id` + inbox |
  | Quyết định | Loan không áp dụng được | Quyết định giữ nguyên (không hoàn tác); DLT + Admin replay | inbox + `UNIQUE(loan_id)` |
  | Giải ngân | Thất bại | Bản ghi bù trừ + `DisbursementCompensated` + thông báo; hồ sơ vẫn `APPROVED` | `UNIQUE(loan_id)` bù trừ |
  | Thông báo | Gửi thất bại | Retry → `disbursements.DLT`/`approval-decisions.DLT`/`loan-applications.DLT`, Admin replay | `UNIQUE(loan_id,type)` |
  | Huỷ | Thua tranh chấp | `409 LOAN_NOT_CANCELLABLE` / `loan_event_rejection` | điều kiện trên trạng thái |

- **Tranh chấp `FAILED` và quyết định (FR-022a)**: `FAILED` ở `WAITING_APPROVAL` chỉ phát sinh từ `ApprovalEnqueueFailed`, do chính Approval ghi dòng `ENQUEUE_FAILED` (PK `loan_id`) và nó không có dòng `QUEUED` để quyết định; ngược lại một dòng `QUEUED` không bao giờ thành `ENQUEUE_FAILED`. Quyết định là cập nhật có điều kiện `WHERE state='QUEUED'`; đúng một bên thắng ngay trong một DB, bên thua nhận `409`.
- **Graceful shutdown**: `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase=30s`, listener dừng nhận message, hoàn tất message đang chạy, commit offset; `stop_grace_period: 45s`.

### B3a. Cổng BR-12 ở Approval (D-1) và NT-12
- **Decision**: Approval tiêu thụ `ScoringCompleted` và `INSERT approval_queue_entry(state='QUEUED')` vô điều kiện. `GET /api/v1/approvals/queue` lấy các dòng `QUEUED`, gọi Loan `POST /internal/loans/status` (hàng loạt) và chỉ trả hồ sơ Loan báo `WAITING_APPROVAL`; `CANCELLED`/`FAILED` được đánh dấu `VOID`; `SCORING` tạm ẩn. `POST .../decision` kiểm Loan trước: không phải `WAITING_APPROVAL` → `409 LOAN_NOT_DECIDABLE` (và `VOID` nếu trạng thái cuối); Loan không trả lời → `503`, người dùng thử lại.
- **Rationale**: `WAITING_APPROVAL` không huỷ được (bảng luật), nên kiểm-rồi-quyết-định không bị huỷ chen vào; hồ sơ huỷ không bao giờ hiển thị hay được quyết định và không có `ApprovalApproved` thì không giải ngân. Cổng nằm ở lệnh do người dùng gọi, nên Loan dừng chỉ làm hàng chờ tạm không dùng được, hồ sơ vẫn nằm yên (NT-12).
- **Alternatives**: cổng lúc tiêu thụ với retry giới hạn (loại: Loan dừng >15s thì `FAILED` oan); Approval nghe `LoanCancelled` (loại: ngoài bảng consumer §8.2, hở khoảng trống BR-12).
- **Customer không có lệnh gọi từ Admin**: Customer tạo `customer` lúc cần (`GET /customers/me` hoặc `eligibility`) bằng cách đọc người dùng từ Keycloak theo `sub`: `INSERT ... ON CONFLICT (id) DO UPDATE` cập nhật `full_name`, `email`, `active` (= `enabled` của Keycloak) ở mỗi lần gọi, không cache; email không còn UNIQUE. Admin vô hiệu hoá chỉ cần đổi Keycloak nên có hiệu lực ngay ở bước gửi hồ sơ. [RT-2]

### B4. Đồng thời ở Loan (BR-03, BR-10, BR-13) [RT-1]
- **Gửi hồ sơ**, theo thứ tự:
  1. Validate đầu vào (BR-02).
  2. Giao dịch đọc: tra `idempotency_key(customer_id=sub, key)`. Có và cùng `request_hash` → `200` với hồ sơ cũ **không gọi Customer** (nên retry khi Customer chết hoặc khách vừa bị vô hiệu hoá vẫn nhận mã cũ); có nhưng khác hash → `409 IDEMPOTENCY_KEY_REUSED`.
  3. Chưa có: gọi `eligibility` (khách hàng không hợp lệ → `403 CUSTOMER_INACTIVE`; Customer chết → `503`).
  4. Giao dịch ghi: sinh UUIDv7; `INSERT idempotency_key` **trước**; rồi `INSERT loan`, `loan_status_history`, `outbox_event(LoanSubmitted)`; commit. `idempotency_key.loan_id` là FK `DEFERRABLE INITIALLY DEFERRED` tới `loan`.
  5. Bất kỳ `23505`: rollback, mở giao dịch mới tra lại khoá. Khoá có mặt → như bước 2 (`200` hoặc `409 IDEMPOTENCY_KEY_REUSED`); không có → phân biệt theo tên ràng buộc: `uq_loan_one_active` → `409 ACTIVE_LOAN_EXISTS`.
  6. **Lưu giữ và định dạng khoá**: bản ghi `idempotency_key` được giữ vô thời hạn cùng hồ sơ (cùng chính sách lưu trữ, không có job xoá; xoá sẽ làm retry muộn thành hồ sơ trùng). Khoá là chuỗi do client tạo, 16-64 ký tự trong tập `[A-Za-z0-9_-]` (UUID hợp lệ); khoá thiếu hoặc sai định dạng → `400 VALIDATION_FAILED` kèm `fieldErrors` (`Idempotency-Key`). Phạm vi khoá theo `customer_id`, nên hai khách hàng dùng cùng một chuỗi không va nhau.
- **Vì sao đúng**: hai request đồng thời cùng khoá va nhau ngay ở `INSERT idempotency_key` (bên sau chờ bên trước commit rồi nhận `23505` trên khoá), nên bên sau luôn trả hồ sơ của bên trước (BR-10 ưu tiên BR-03). Hai request khác khoá của cùng khách hàng chỉ va ở `uq_loan_one_active`: một thắng, một `409` (BR-03).
- **BR-03**: `UNIQUE (customer_id) WHERE status IN ('PENDING','SCORING','WAITING_APPROVAL')`.
- **Trạng thái**: bảng `loan_transition_rule(from_status,to_status)` seed bằng Liquibase là **định nghĩa duy nhất**; trigger `BEFORE UPDATE OF status` từ chối cặp ngoài bảng và mọi chuyển ra khỏi trạng thái cuối; Java nạp tập nguồn hợp lệ của từng lệnh từ bảng này lúc khởi động. Mỗi lệnh `UPDATE ... WHERE id=:id AND status IN (:fromSet)`; 0 dòng nghĩa là thua. Huỷ thua → `409 LOAN_NOT_CANCELLABLE`; kết quả đánh giá thua → `loan_event_rejection` kèm lý do, log WARN, commit offset (tường minh).
- **PENDING → SCORING**: relay chuyển sang `SCORING` khi phát thành công `LoanSubmitted`. Nếu kết quả tới trước khi trạng thái cập nhật, Loan áp dụng hai chuyển hợp lệ liên tiếp (`PENDING→SCORING→WAITING_APPROVAL`) trong một giao dịch và ghi cả hai vào lịch sử.
- **Alternatives**: khoá ứng dụng (cấm bởi IV); kiểm-rồi-ghi (race); chỉ kiểm bằng code mà không trigger (không chứng minh được T-03/BR-05).

### B5. Admin read model và replay [RT-14]
- **Trạng thái hồ sơ trong `loan_overview`**: chỉ từ event có thẩm quyền: `LoanSubmitted`→`PENDING`; `ScoringCompleted`→`WAITING_APPROVAL` (kèm điểm và khung); `ApprovalApproved/Rejected`→`APPROVED/REJECTED`; `LoanCancelled`→`CANCELLED`; `LoanFailed`→`FAILED`. Trạng thái cuối không bị ghi đè. Các cặp này không xung đột vì mỗi trạng thái cuối chỉ do Loan hoặc Approval quyết định thắng một lần. `ScoringFailed`/`ApprovalEnqueueFailed` chỉ vào `failure_claim`. Admin cũng tiêu thụ `*.DLT` bằng group riêng và lưu `failed_event` kèm `consumer_group`, `exception`.
- **Replay**: cho phép theo tác động của event: được phép replay các event mà consumer đích không thể đưa hồ sơ tiến lên (Notification, Admin, Disbursement khi hồ sơ đã có quyết định…); chỉ từ chối với message cần Loan áp dụng khi hồ sơ trong read model đã `FAILED`/`CANCELLED`. Luôn từ chối khi `loan_id` hoặc `event_id` thiếu hoặc hồ sơ không có trong read model (`409 REPLAY_NOT_ALLOWED`). Message được ghi lại vào topic gốc giữ nguyên `eventId` và có header `x-replay=true`; Inbox cho phép xử lại một `eventId` có `outcome='DEAD_LETTERED'` khi có header này. Cổng của Admin chỉ là bộ lọc "cố gắng tốt"; hàng rào thật là trigger của Loan (không chuyển ra khỏi trạng thái cuối) và Inbox. Credit Scoring không chấm lại hồ sơ đã có `scoring_failure`. Mọi replay có bản ghi trong `replay_log`.
- **Alternatives**: gọi API từng service lấy dữ liệu (cấm: fan-out đồng bộ).

### B6. Cache và Redis
- **Decision**: Redis chỉ cache-aside cho `GET /api/v1/loans/{id}` của Loan (kiểm chủ sở hữu bằng `jwt.sub` trước khi trả, không bao giờ đưa điểm vào bộ đệm; xoá khoá ở mọi chuyển trạng thái; TTL 30s). Không cache kết quả khách hàng hợp lệ. Dữ liệu BR-10/BR-11 không đụng Redis.

### B7. Truy vết và log (NFR-06, NT-15) [RT-10]
- **Decision**: Micrometer Tracing (OTel bridge), W3C `traceparent`; `traceId` trong MDC (cùng `userId`, `eventId`), trong mọi response (`X-Trace-Id` và error envelope), và trong event envelope. Outbox ghi `traceId` hiện tại của giao dịch vào envelope; **relay dựng lại context từ `traceId` trong envelope** (traceId giữ nguyên, span mới) trước khi gửi nên `traceparent` không đổi trace; **consumer luôn đặt MDC `traceId` từ envelope** (envelope thắng header). Log JSON một dòng. Một bước E2E lấy `X-Trace-Id` của `POST /loans` rồi tìm trong log của Loan, Credit Scoring, Approval (và Disbursement, Notification với nhánh duyệt).

### B8. Frontend [RT-11]
- **Decision**: một Angular SPA, hai khu có lazy route và guard theo role: Customer Portal (`CUSTOMER`) và Admin Portal, là khu nhân viên đặt tên `staff` trong mã nguồn (Approval cho `OFFICER`, Quản trị cho `ADMIN`). Thư viện `angular-oauth2-oidc` với `OAuthStorage` tự viết: access, refresh và id token ở `Map` trong bộ nhớ; chỉ các khoá dùng một lần của luồng chuyển hướng (`nonce`/`state`, `PKCE_verifier`) nằm trong `sessionStorage` và bị xoá ngay sau khi đổi mã lấy token. Không dùng `saveNoncesInLocalStorage`. Tải lại trang là đăng nhập lại im lặng nhờ cookie SSO của Keycloak. NT-16 kiểm: không có access/refresh/id token trong `localStorage` lẫn `sessionStorage`. `HttpInterceptor` gắn Bearer và chuyển lỗi theo error envelope; mỗi màn hình có loading/empty/error; `data-testid` ổn định.
- **Alternatives**: giữ token trong `sessionStorage` (loại: lộ cho XSS).

### B9. Kiểm thử và truy vết
- **Decision**: Cucumber `.feature` mỗi mục NT và nhóm BR, tag `@NT-n @BR-xx`; scenario tự tạo khách hàng qua Keycloak Admin REST (`password`, `temporary=false`; Admin API chỉ trong feature US7); phát lại event bằng `KafkaTestProducer`; Awaitility polling timeout 60s; Playwright (Java) điều khiển giao diện trong step definition qua Page Object. Test tích hợp từng service dùng Testcontainers PostgreSQL + Kafka + Keycloak thật (T-01), chạy song song thật bằng `ExecutorService` + `CountDownLatch` cho T-04; có test song song cho BR-03, BR-04, BR-07 (cấp quyền ngược nhau), BR-10 (cùng `Idempotency-Key`), BR-13. Bảng `docs/traceability.md` sinh từ tag Cucumber và `@Tag("BR-..")` của JUnit, và một test kiểm không có BR nào thiếu test. Kịch bản ép lỗi gắn `@serial`.
- **E2E một lệnh**: `scripts/e2e.sh` chạy `init-env.sh`, `docker compose up -d --wait`, `mvn -pl e2e verify`, xuất báo cáo, và khi fail lưu log container, trace Playwright, ảnh chụp, request/response.

### B10. Build và hạ tầng Compose [RT-12]
- **Decision**: Maven; mỗi service có Dockerfile nhiều tầng (image không chứa secret). Compose: `postgres`, `kafka` (KRaft), `redis`, `keycloak` (DB `keycloak` trên Postgres), job `kafka-init` và `realm-init` (thoát với `service_completed_successfully`, **idempotent**: `kafka-topics --create --if-not-exists`, kiểm tồn tại trước khi tạo; import realm bỏ qua nếu đã có), 7 service, `frontend` (nginx). Healthcheck: Postgres `pg_isready`; Kafka `kafka-topics --list`; Redis `redis-cli ping`; Keycloak health ready; service `/actuator/health/readiness`; `depends_on` chỉ dùng `service_healthy`/`service_completed_successfully`. Dữ liệu qua volume có tên; `down` rồi `up` (không `-v`) giữ nguyên, kể cả tài khoản Keycloak (NT-14); E2E cho NT-14 đăng nhập bằng tài khoản tạo trước `down`.
