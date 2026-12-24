# Implementation Plan: Hệ thống Xử lý Khoản vay (Loan Origination)

**Branch**: `001-loan-origination` | **Date**: 2026-12-15 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/001-loan-origination/spec.md`; đề `debai/de-thi-capstone-loan-origination-microservices.md` (cao nhất); constitution v2.0.0.

## Summary

Hệ thống đăng ký và xử lý khoản vay trực tuyến gồm 7 service Spring Boot (Customer, Loan, Credit Scoring, Approval, Disbursement, Notification, Admin), một Angular SPA (Customer Portal + Admin Portal), chạy 100% bằng Docker Compose. Luồng nghiệp vụ là choreography saga trên 4 topic Kafka; mỗi service một schema PostgreSQL riêng do DB role cưỡng chế; Keycloak là IdP duy nhất. Mọi quy tắc BR-01..17 được cưỡng chế ở tầng lưu trữ (unique/partial unique index, conditional UPDATE, trigger, quyền DB) chứ không bằng lock trong bộ nhớ. Nghiệm thu bằng Cucumber E2E trên hệ thống thật (17 mục NT) cùng test tích hợp Testcontainers (T-01..T-06).

Các quyết định thiết kế chính (chi tiết và phương án đã loại ở [research.md](research.md)):

- Mã hồ sơ = UUIDv7 (BR-01); công thức điểm số nguyên v1 (BR-17); retry Kafka 5 lần, backoff mũ 1s→8s (BR-14).
- Chuyển trạng thái do **bảng luật trong DB + trigger** là nơi định nghĩa duy nhất; cập nhật có điều kiện (`WHERE status = ...`) quyết định bên thắng ở BR-04/BR-13.
- BR-03 bằng partial unique index; BR-10 bằng bảng khoá chống trùng commit cùng giao dịch tạo hồ sơ.
- **Loan là nguồn duy nhất của `FAILED`** (D-2): `ScoringFailed` và `ApprovalEnqueueFailed` chỉ là tín hiệu cho Loan; khi Loan thắng chuyển trạng thái nó phát `LoanFailed` trên `loan-applications`, và Notification (nghe thêm topic này, ngoại lệ D-2) tạo đúng một thông báo (Q3). Nhờ đó huỷ thắng không sinh thông báo sai và hồ sơ không kẹt do lỗi phía Loan (BR-14).
- Gửi hồ sơ: tra `Idempotency-Key` trước (không cần Customer), chèn khoá **trước** hồ sơ, mọi `23505` thì rollback rồi tra lại; `customerId` ≡ `sub` của Keycloak ở mọi nơi.
- Recoverer DLT nguyên tử trong một giao dịch (inbox + dòng lỗi + outbox kể cả bản `.DLT`); bốn `.DLT` đặt tên theo topic nguồn.
- Approval nhận `ScoringCompleted` và ghi hàng chờ vô điều kiện (không gọi service nào khi tiêu thụ, nên Loan dừng hay chậm không làm `FAILED` hồ sơ nào, NT-12). Hàng chờ chỉ hiển thị và chỉ cho quyết định khi Loan xác nhận hồ sơ đang `WAITING_APPROVAL`, kiểm bằng một lệnh gọi `/internal/**` **lúc người dùng liệt kê hoặc quyết định** (BR-12). Đây là ngoại lệ có ghi nhận so với `debai/de-bai-customer-service.md` (xem Complexity Tracking, D-1).
- Customer không có API nội bộ do Admin gọi: hồ sơ khách hàng được tạo ngay lúc cần (JIT) từ Keycloak, và `active` phản ánh trạng thái `enabled` của Keycloak, nên chỉ còn đúng hai lệnh gọi REST giữa các service.

## Technical Context

**Language/Version**: Java 21; TypeScript (Angular)

**Primary Dependencies**: Spring Boot 3.5.x (Web, Security OAuth2 Resource Server, Data JPA/Hibernate, Validation, Actuator, Kafka), Liquibase, Resilience4j, Micrometer Tracing (OTel bridge), springdoc/OpenAPI, Lettuce (Redis); Angular 20 + `angular-oauth2-oidc` (Authorization Code + PKCE, token lưu trong bộ nhớ)

**Storage**: PostgreSQL 16 (một database, 7 schema, mỗi service 2 role: migrator và app); Redis 7 (cache-aside, không giữ dữ liệu chống trùng)

**Testing**: JUnit 5 + Testcontainers (PostgreSQL, Kafka, Keycloak thật) cho test tích hợp; Cucumber (cucumber-java + cucumber-junit-platform-engine) cho E2E với REST Assured, Awaitility, Playwright (Java) trong step definition

**Target Platform**: Linux container; Docker Compose một lệnh trên máy phát triển (Docker Desktop / macOS arm64 và amd64)

**Project Type**: web-service (7 microservice) + web-application (Angular SPA) + thư viện chung (`common-lib`) + module E2E

**Performance Goals**: hồ sơ hợp lệ đạt `WAITING_APPROVAL` ≤ 60s (NFR-07); khách hàng thấy kết quả ≤ 60s sau quyết định (NFR-08); đường thành công vài giây (relay poll ≤300ms, 6 partition/topic), trường hợp xấu một lần retry mỗi hop ≈ 30s; retry riêng message ≈ 15s (1+2+4+8), lỗi hạ tầng tối đa 10 phút rồi DLT (research A2)

**Constraints**: không API gateway, không orchestrator, đúng 4 topic + 4 `.DLT`; REST đồng bộ giữa service chỉ qua `/internal/**` (2 chỗ, xem Complexity Tracking); Keycloak IdP duy nhất; secret không nằm trong source/image; token không lưu trong localStorage

**Scale/Scope**: bài capstone 2 tuần, đội 1 người; 7 service, ~25 endpoint công khai, 4 topic (12 loại event), ~20 bảng, 2 portal; không đặt mục tiêu thông lượng cao ngoài NFR; đồng thời phải đúng (T-04) với nhiều instance

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| # | Nguyên tắc | Cách plan đáp ứng | Trạng thái |
|---|---|---|---|
| I | Kiến trúc cố định | Đúng 7 service, mỗi service một schema; không gateway/orchestrator/topic thứ năm; chỉ Loan đổi trạng thái hồ sơ; 2 lệnh gọi `/internal/**` có lý do trong Complexity Tracking | **Đạt có hai ngoại lệ ghi nhận**: D-1 (Approval→Loan trái câu "duy nhất" ở `debai/de-bai-customer-service.md:31-32`, phù hợp exam §6.3) và D-2 (Notification nghe thêm `loan-applications`, lệch bảng consumer §8.2) |
| II | Dữ liệu do DB cưỡng chế | Mỗi service 2 role DB chỉ có quyền trên schema mình (T-03); Liquibase là nguồn schema duy nhất, `ddl-auto=validate`; BR-10/11 lưu trong bảng bền vững cùng giao dịch; read model Admin từ event | Đạt |
| III | Saga & messaging | Choreography 4 topic + `.DLT`, key = mã hồ sơ; Outbox (acks=all, idempotent producer), Inbox dedup theo `eventId`, commit offset thủ công; retry có hạn mức rồi `.DLT` + `FAILED` tường minh; bù trừ idempotent; graceful shutdown | Đạt |
| IV | Đúng đắn dưới đồng thời | Partial unique index, UNIQUE quyết định, conditional UPDATE, trigger bảng luật; không dùng lock bộ nhớ; Outbox relay chọn leader bằng advisory lock của PostgreSQL | Đạt |
| V | Bảo mật | OIDC PKCE; mọi service tự xác thực JWT (issuer, chữ ký, hạn, audience); S2S `client_credentials` + audience đích; hai lớp chặn BR-07; CORS allowlist; secret qua `.env` không commit | Đạt |
| VI | Contract-first & common-lib | OpenAPI viết trước (task đầu tiên); event envelope, error envelope, MDC, Resilience4j, Kafka factory, cache, security converter đều trong `common-lib` | Đạt |
| VII | Giả lập minh bạch & tất định | Nhãn `SIMULATED` trong code/tài liệu/nội dung thông báo; công thức điểm số nguyên tất định; ép thất bại theo cấu hình; không tự duyệt/từ chối | Đạt |
| VIII | Kiểm thử | Testcontainers thật; test hai nhánh saga, ranh giới schema, đồng thời song song, biên điểm/đầu vào; E2E Cucumber gắn tag `@NT-x @BR-y`; một lệnh, báo cáo, bằng chứng khi fail | Đạt |
| IX | Vận hành | Một lệnh Compose, `service_healthy`, khởi tạo tự động (realm, topic, schema, Liquibase); traceId W3C xuyên service | Đạt |
| X | Frontend Angular | SPA gọi thẳng `/api/v1/**`; token trong bộ nhớ; phân quyền hiển thị theo role, thật ở backend; loading/empty/error theo error envelope | Đạt |

**Post-design re-check (sau Phase 1 và red-team)**: chín nguyên tắc đạt; nguyên tắc I đạt kèm hai ngoại lệ có ghi nhận (D-1, D-2); D-2 do chủ dự án chọn ở phiên red-team 2026-12-15; D-1 được chủ dự án xác nhận ngày 2026-12-15. Không còn lệnh gọi đồng bộ nào nằm trên đường tiêu thụ event.

## Project Structure

### Documentation (this feature)

```text
specs/001-loan-origination/
├── plan.md              # File này
├── research.md          # Phase 0: quyết định, lý do, phương án đã loại
├── data-model.md        # Phase 1: bảng, ràng buộc, bảng luật trạng thái
├── quickstart.md        # Phase 1: chạy và kiểm chứng đầu-cuối
├── contracts/
│   ├── api-endpoints.md # Danh mục endpoint theo service (đầu vào cho OpenAPI)
│   └── events.md        # Envelope, topic, loại event, payload, consumer
├── checklists/requirements.md
└── tasks.md             # Phase 2 (/speckit-tasks, chưa tạo)
```

### Source Code (repository root)

```text
pom.xml                          # Maven parent (BOM, plugin versions, Java 21)
common-lib/                      # Envelope sự kiện/lỗi, MDC, Resilience4j, Kafka factory,
│                                # outbox/inbox, cache config, security converter, trace
services/
├── customer-service/            # :8081  schema customer_svc
├── loan-service/                # :8082  schema loan_svc
├── scoring-service/             # :8083  schema scoring_svc
├── approval-service/            # :8084  schema approval_svc
├── disbursement-service/        # :8085  schema disbursement_svc
├── notification-service/        # :8086  schema notification_svc
└── admin-service/               # :8087  schema admin_svc
    └── src/{main/java,main/resources/db/changelog,test}   # mỗi service cùng cấu trúc
contracts/
├── openapi/                     # 7 file OpenAPI hoàn chỉnh (khởi đầu từ debai/openapi)
└── events/                      # JSON Schema envelope + payload từng loại event
frontend/                        # Angular SPA :4200 (Customer Portal; Admin Portal là khu nhân viên `staff`: Approval cho OFFICER, Quản trị cho ADMIN)
e2e/                             # Cucumber: features/, steps/, pages/ (Page Object), reports/
deploy/
├── docker-compose.yml
├── .env.example                 # chỉ placeholder rỗng; .env thật do scripts/init-env.sh sinh, bị .gitignore
├── postgres/init/               # schema + role (migrator, app) cho 7 service
├── kafka/init/                  # tạo 4 topic + 4 .DLT
└── keycloak/                    # realm template (secret thay từ .env khi khởi động)
docs/traceability.md             # sinh từ tag Cucumber + test: BR/NFR/T/NT -> test
scripts/e2e.sh                   # một lệnh: up --wait, chạy Cucumber, thu bằng chứng
```

**Structure Decision**: Maven đa module (parent + `common-lib` + 7 service) vì cả 7 service dùng chung Java 21/Spring Boot 3.5 và cần chung phiên bản `common-lib`; frontend, E2E và hạ tầng tách thư mục riêng để build độc lập. `common-lib` chỉ chứa mối quan tâm cắt ngang (đề 6.6), không chứa logic nghiệp vụ hay entity.

## Complexity Tracking

Các lệnh gọi REST đồng bộ giữa service (nguyên tắc I yêu cầu ghi lý do):

| Điểm | Vì sao cần | Phương án bất đồng bộ bị loại vì |
|------|-----------|----------------------------------|
| Loan → Customer `GET /internal/customers/{sub}/eligibility` (lúc gửi hồ sơ, sau khi tra khoá chống trùng) | Khách hàng bị vô hiệu hoá phải bị từ chối ngay tại bước gửi (đề 3.2, 7.1); phải có câu trả lời trước khi cấp mã hồ sơ. Đây là lệnh gọi mà `de-bai-customer-service.md` cho phép | Tạo hồ sơ trước rồi kiểm sau sẽ phát hành mã cho khách hàng không hợp lệ |
| **D-1** Approval → Loan `GET/POST /internal/loans/status` (chỉ khi nhân viên liệt kê hàng chờ hoặc bấm quyết định) | BR-12: hồ sơ huỷ không bao giờ có trong hàng chờ, không được quyết định, không sinh giải ngân. Chỉ khi Loan là `WAITING_APPROVAL` hồ sơ mới không huỷ được nữa, nên kiểm lúc này là an toàn (kiểm rồi hành động không bị chen). Lệnh theo yêu cầu người dùng; Loan chết thì nhân viên nhận `503` và thử lại, không mất hồ sơ | Approval không tiêu thụ `loan-applications` (đề 8.2) và cấm topic thứ năm; nếu Approval chỉ nghe `LoanCancelled` bất đồng bộ thì vẫn có khoảng trống giữa lúc huỷ thắng và lúc Approval nhận event, trong đó hồ sơ huỷ hiện trong hàng chờ và có thể được duyệt rồi giải ngân (vi phạm BR-12). Cổng kiểm lúc tiêu thụ event bị loại vì biến "Loan chưa sẵn sàng" thành `FAILED` oan khi dừng Loan (vi phạm NT-12) |

**D-2 (không phải lệnh gọi, là bảng consumer)**: Notification nghe thêm `loan-applications` để nhận `LoanFailed`, vì Loan là nguồn duy nhất của `FAILED` (đề 7.2). Lý do: nếu Notification chỉ nghe `scoring-results`/`approval-decisions` như bảng §8.2 thì huỷ thắng vẫn sinh thông báo `LOAN_FAILED` sai, Admin kẹt `FAILED`, và lỗi tiêu thụ ở Loan không có đường thông báo (BR-14, FR-026). Chủ dự án chọn D-2 ngày 2026-12-15. Phương án không D-2 (Scoring nghe `LoanCancelled`, Admin cho `LoanCancelled` đè `FAILED`) để hở hồ sơ kẹt không thông báo.

**Ghi nhận ngoại lệ D-1**: `debai/de-bai-customer-service.md:31-32` viết lệnh gọi Loan→Customer là lệnh REST đồng bộ duy nhất được phép; đề gốc §6.3 cho phép `/internal/**` hạn chế tối đa kèm lý do, và `debai/de-bai-loan-service.md` §4 liệt kê việc "service khác cần xác minh một hồ sơ còn hợp lệ" là mục đích của API nội bộ Loan. Theo nguyên tắc "đề thắng" của constitution, plan chọn đề gốc §6.3 và ghi D-1; chủ dự án đã xác nhận ngày 2026-12-15. Phương án không có D-1 (Approval nghe thêm `LoanCancelled`) vi phạm bảng consumer §8.2 và vẫn để hở khoảng trống nói trên.

Ngoại lệ khác không phải lệnh gọi giữa service:

| Điểm | Vì sao cần |
|------|-----------|
| Approval gọi Keycloak Admin REST (đọc vai trò hiệu lực lúc quyết định) | BR-07 lớp 2 và tách nhiệm vụ: token cũ còn hạn không được vượt thay đổi quyền; Keycloak là hệ thống ngoài, fail-closed (`503`) |
| Customer gọi Keycloak Admin REST (đọc người dùng) | Tạo hồ sơ khách hàng lúc cần (JIT) và đồng bộ `active` với `enabled` của Keycloak; Keycloak là hệ thống ngoài, không phải service nội bộ |
| Admin gọi Keycloak Admin REST (tạo/vô hiệu tài khoản, cấp/thu quyền, đăng xuất phiên) | Keycloak là IdP duy nhất (nguyên tắc V) |
| Admin ghi lại message vào topic gốc khi replay | Đưa message lỗi về topic nghiệp vụ gốc; không tạo topic mới; Inbox dedup nhờ `eventId` giữ nguyên |

## Red Team Review

### Session — 2026-12-15
**Reviewers:** Security Adversary, Failure Mode Analyst, Assumption Destroyer (đối tượng: tài liệu plan, không có mã). 29 phát hiện thô, loại trùng còn 15; đều có trích dẫn `file:line`, không phát hiện nào bị loại vì thiếu bằng chứng.
**Findings:** 15 (15 accepted, 0 rejected)
**Severity breakdown:** 2 Critical, 10 High, 3 Medium

| # | Finding | Severity | Disposition | Applied To |
|---|---------|----------|-------------|------------|
| 1 | Retry đồng thời cùng `Idempotency-Key` nhận 409 `ACTIVE_LOAN_EXISTS` | Critical | Accept | research B4, data-model (Loan), api-endpoints |
| 2 | `customer_id` khác JWT `sub`, không kiểm sở hữu cục bộ; JIT đụng độ | Critical | Accept | research B1/B3a, data-model (Customer), api-endpoints, events |
| 3 | Quyền quyết định `FAILED` bị chia; huỷ thắng vẫn có thông báo sai; hồ sơ kẹt khi Loan lỗi | High | Accept (**D-2** do chủ dự án chọn) | research B3/B5, events, plan Complexity Tracking |
| 4 | Recoverer DLT không nguyên tử; tên `.DLT` mâu thuẫn | High | Accept | research A2/B3b, events, quickstart |
| 5 | Nhánh lỗi Disbursement; `/compensate` không bên gọi; thiếu bảng bù trừ | High | Accept | research B3c, data-model, api-endpoints |
| 6 | Retry hạ tầng vô hạn; ngân sách NFR-07; khoá advisory theo session | High | Accept | research A2/B3 |
| 7 | BR-07 lớp 1 kiểm-rồi-ghi, cấp đồng thời | High | Accept | research B1, api-endpoints |
| 8 | BR-07 lớp 2 chỉ đọc JWT cũ; tự duyệt hồ sơ của mình | High | Accept | research B1, api-endpoints, spec FR-018 |
| 9 | `/internal/**` chỉ dựa vào role `SERVICE`; audience của SPA | High | Accept | research B1, api-endpoints |
| 10 | `traceId` đứt ở outbox relay (NT-15) | High | Accept | research B7, quickstart |
| 11 | PKCE verifier mất nếu lưu hoàn toàn trong bộ nhớ | High | Accept | research B8, quickstart |
| 12 | `iss` khác nhau; Keycloak không bền qua down/up; job khởi tạo không idempotent | High | Accept | research B1/B2/B10 |
| 13 | Secret trong `.env.example`; thiếu body tạo tài khoản | Medium | Accept | research B1, api-endpoints, quickstart, plan |
| 14 | Cổng replay dựa vào read model trễ; chặn cả replay thông báo | Medium | Accept | research B5, data-model, api-endpoints |
| 15 | Lý do từ chối tự do lọt tới khách hàng (BR-09) | Medium | Accept | data-model (Approval), events, spec FR-018 |

### Whole-Plan Consistency Sweep
Quyết định đã áp dụng: D-2 (Loan phát `LoanFailed`, Notification nghe `loan-applications`); `customerId` ≡ `sub`; chèn khoá chống trùng trước hồ sơ; recoverer nguyên tử và bốn `.DLT` đặt theo topic nguồn; bỏ `/compensate`; lý do từ chối theo mã; `azp` allowlist; ghim issuer; sessionStorage chỉ cho khoá dùng một lần.
Đã rà `plan.md`, `research.md`, `data-model.md`, `contracts/*`, `quickstart.md`, `spec.md` với các từ cũ (`Loan.DLT`, `/compensate`, `keycloak_subject`, `scoring-results.DLT` cho lỗi chấm điểm, `reject_reason`, Notification tiêu thụ `ScoringFailed`) và sửa mọi chỗ còn sót.
**Rủi ro còn lại (đã chấp nhận, ghi tường minh):** (a) lỗi riêng của message ở Loan trên `ApprovalApproved/Rejected` hoặc `Disbursement*` chỉ vào `.DLT` và chờ Admin replay, Loan không bao giờ tự `FAILED` khi đã có quyết định; (b) lỗi hạ tầng kéo dài quá 10 phút dẫn tới đường lỗi; (c) D-1 đã được chủ dự án xác nhận (2026-12-15).
**Mâu thuẫn chưa giải quyết:** không có.
