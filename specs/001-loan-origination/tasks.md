---

description: "Task list for Loan Origination (Spring Boot microservices, Angular, Cucumber E2E)"
---

# Tasks: Hệ thống Xử lý Khoản vay (Loan Origination)

**Input**: Design documents from `/specs/001-loan-origination/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/ (api-endpoints.md, events.md), quickstart.md; constitution v2.0.0

**Tests**: Required, not optional: constitution principle VIII (T-01..T-06) and the exam make them mandatory. Test tasks precede or accompany implementation inside each story and carry BR/NFR/NT tags for `docs/traceability.md`.

**Organization**: Grouped by user story (spec.md). Story labels map to spec.md: US1 submit and score, US2 approval, US3 disbursement and notification, US4 cancel, US5 idempotency and concurrency, US6 failures and restart, US7 admin, US8 security and operations. Phases are ordered by priority (P1: US1, US2, US5; P2: US3, US4, US6, US8; P3: US7).

> Ghi chú: sau khi hoàn tất, các package trong `services/*` được đổi sang `controller/consumer/service/model/repository/dto` (xem `docs/architecture-per-service.md`). Đường dẫn `api/`, `app/`, `domain/`, `messaging/` trong các task bên dưới là tên cũ.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelizable. A contiguous run of [P] tasks depends only on tasks above the run, never on a task inside the run; a task that needs an earlier task's output in the same run is not marked [P]
- **[Story]**: user story label (setup, foundational and polish tasks have none)
- Paths follow plan.md Structure Decision. Java base package `vn.abbank.lo`.
- Field constraints are cited as `data-model.md` `table.column`; the canonical definition lives there, not in this file.
- Every Angular screen handles loading, empty and error states (constitution X) and meets the keyboard/ARIA baseline (spec decision 12.8).
- Constitution reminders for every task: no code against another schema (II), no new topic or gateway (I), common-lib for cross-cutting code (VI), no skipped or weakened tests (VIII, T-06).

## Phase 1: Setup (Shared Infrastructure)

**Goal**: Repository skeleton, build, tooling.

- [X] T001 Create Maven parent `pom.xml` (Java 21, Spring Boot 3.5.x BOM, Liquibase, Resilience4j, Testcontainers, Cucumber BOMs; modules `common-lib`, 7 services, `e2e`) per plan.md Structure Decision
- [X] T002 Create module poms `common-lib/pom.xml` and `services/{customer,loan,scoring,approval,disbursement,notification,admin}-service/pom.xml` (depend on `common-lib`; Spring Data JPA, `ddl-auto=validate`)
- [X] T003 [P] Scaffold Angular 20 workspace in `frontend/` (routing, lazy areas `customer` and `staff`, `angular-oauth2-oidc`, eslint) with `frontend/package.json`
- [X] T004 [P] Scaffold Cucumber E2E module `e2e/pom.xml` and JUnit Platform runner `e2e/src/test/java/vn/abbank/lo/e2e/RunCucumberTest.java` (plugins: html/json report to `e2e/target/cucumber-report`, tag filter property)
- [X] T005 [P] Create deploy skeleton `deploy/.env.example` (empty placeholders only), `deploy/postgres/init/`, `deploy/kafka/init/`, `deploy/keycloak/` (research.md B1, B10)
- [X] T006 [P] Write `scripts/init-env.sh`: generate random secrets and seed-user passwords into gitignored `deploy/.env` when empty (research.md B1 Secret)
- [X] T007 [P] Extend `.gitignore` with `deploy/.env`, `e2e/target/`, `frontend/dist/`, `frontend/node_modules/`, `**/target/`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Goal**: Contracts first (constitution VI), `common-lib`, infrastructure, empty service skeletons and test base. No story may start before this phase completes.

- [X] T008 [P] Write OpenAPI `contracts/openapi/customer-service.yaml` from `debai/openapi/customer-service.yaml` and contracts/api-endpoints.md (Customer): paths, schemas, `ErrorEnvelope`, security schemes
- [X] T009 [P] Write OpenAPI `contracts/openapi/loan-service.yaml` (submit with `Idempotency-Key`, list, detail, cancel, `/internal/loans/status`; error codes `ACTIVE_LOAN_EXISTS`, `IDEMPOTENCY_KEY_REUSED`, `LOAN_NOT_CANCELLABLE`, `CUSTOMER_INACTIVE`); request limits per `data-model.md` `loan.amount`, `loan.term_months`, `loan.purpose`, `loan.declared_monthly_income`, `loan.currency`
- [X] T010 [P] Write OpenAPI `contracts/openapi/scoring-service.yaml` (internal assessments and ruleset only, no public API)
- [X] T011 [P] Write OpenAPI `contracts/openapi/approval-service.yaml` (queue, decision with `reasonCode` enum per `data-model.md` `approval_decision.reject_reason_code`, `/internal/decisions`; error codes `ROLE_CONFLICT`, `SELF_DECISION`, `ALREADY_DECIDED`, `LOAN_NOT_DECIDABLE`)
- [X] T012 [P] Write OpenAPI `contracts/openapi/disbursement-service.yaml` (customer view, internal read; no `/compensate`)
- [X] T013 [P] Write OpenAPI `contracts/openapi/notification-service.yaml` (list with `unreadCount`, mark read, internal by loan)
- [X] T014 [P] Write OpenAPI `contracts/openapi/admin-service.yaml` (accounts with body `{username,email,fullName,password,temporary,role}`, roles, loans, failed-events, replay, logs; `REPLAY_NOT_ALLOWED`, `ROLE_CONFLICT`)
- [X] T015 Write JSON Schemas `contracts/events/envelope.schema.json` and `contracts/events/payloads/*.schema.json` for all 12 event types in contracts/events.md (incl. `LoanFailed`, `rejectReasonCode`)
- [X] T016 [P] Implement event envelope, builder and JSON-Schema validator in `common-lib/src/main/java/vn/abbank/lo/common/event/EventEnvelope.java` and `common-lib/src/main/java/vn/abbank/lo/common/event/EnvelopeValidator.java` (fields per contracts/events.md)
- [X] T017 [P] Implement shared error envelope and `@RestControllerAdvice` (code, safe message, traceId, timestamp, `fieldErrors`; never a stack trace) in `common-lib/src/main/java/vn/abbank/lo/common/error/ErrorEnvelope.java` and `common-lib/src/main/java/vn/abbank/lo/common/error/GlobalExceptionHandler.java`
- [X] T018 [P] Implement trace/MDC support in `common-lib/src/main/java/vn/abbank/lo/common/observability/TraceMdcFilter.java` and `common-lib/src/main/java/vn/abbank/lo/common/observability/EnvelopeTraceContext.java` (traceId/userId/eventId in MDC; `X-Trace-Id` response header; envelope traceId wins in consumers; relay restores context from envelope traceId, research.md B7)
- [X] T019 [P] Implement Resilience4j defaults (timeout 2s, retry 3 with 200ms x2, circuit breaker 50%/10 calls/10s) in `common-lib/src/main/java/vn/abbank/lo/common/resilience/ResilienceConfig.java`
- [X] T020 [P] Implement security in `common-lib/src/main/java/vn/abbank/lo/common/security/`: `JwtDecoder` (fixed issuer `http://localhost:8080/realms/loan`, `jwk-set-uri` via `keycloak:8080`, expiry, audience), role converter, `/api/v1/**` chain (`azp` allowlist `spa,e2e-client`, reject role `SERVICE`), `/internal/**` chain (role `SERVICE`, audience, per-endpoint `azp` allowlist, reject `sid` and `azp=spa`), CORS origin allowlist (research.md B1)
- [X] T021 [P] Implement Kafka factories in `common-lib/src/main/java/vn/abbank/lo/common/kafka/KafkaConfig.java` and `common-lib/src/main/java/vn/abbank/lo/common/kafka/ErrorClassifier.java` (producer acks=all + idempotence; consumer auto-commit off, manual ack; backoff 1s x2 max 8s, 4 retries; SQLState allowlist `08*`,`57P01-03`,`53300` as infra with 5s pause up to 10 min; observation enabled; 6 partitions, concurrency 3)
- [X] T022 Implement transactional outbox in `common-lib/src/main/java/vn/abbank/lo/common/outbox/OutboxEvent.java`, `common-lib/src/main/java/vn/abbank/lo/common/outbox/OutboxWriter.java` and `common-lib/src/main/java/vn/abbank/lo/common/outbox/OutboxRelay.java` (poll <=300ms, `pg_try_advisory_xact_lock` per batch, ordered by `seq`, send sync, mark `WHERE sent_at IS NULL`); cite `data-model.md` `outbox_event.event_id`
- [X] T023 [P] Implement inbox dedup in `common-lib/src/main/java/vn/abbank/lo/common/inbox/InboxEvent.java` and `common-lib/src/main/java/vn/abbank/lo/common/inbox/InboxService.java` (insert in business tx; conflict skips; `outcome='DEAD_LETTERED'` plus header `x-replay=true` allows reprocessing); cite `data-model.md` `inbox_event.event_id`, `inbox_event.consumer`, `inbox_event.outcome`
- [X] T024 Implement atomic dead-letter recoverer in `common-lib/src/main/java/vn/abbank/lo/common/kafka/AtomicDeadLetterRecoverer.java` (one DB tx: inbox `DEAD_LETTERED` ON CONFLICT DO NOTHING; service hook; outbox copy to `<source topic>.DLT` with key, bytes, `x-consumer-group`, `x-exception`; then ack; research.md B3b)
- [X] T025 [P] Implement cache-aside helper and Redis config in `common-lib/src/main/java/vn/abbank/lo/common/cache/CacheAsideSupport.java`
- [X] T026 [P] Implement Keycloak admin client (read effective roles, read user, enable/disable, create user, grant/revoke role, logout sessions) in `common-lib/src/main/java/vn/abbank/lo/common/keycloak/KeycloakAdminClient.java`
- [X] T027 Register common-lib auto-configuration and graceful-shutdown defaults (`server.shutdown=graceful`, 30s phase timeout) in `common-lib/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` and `common-lib/src/main/resources/common-defaults.yml`
- [X] T028 [P] Write Liquibase changelog `common-lib/src/main/resources/db/changelog/common/outbox-inbox.yaml` creating `outbox_event` and `inbox_event` per data-model.md (shared tables)
- [X] T029 [P] Write `deploy/postgres/init/01-schemas-roles.sql`: databases `loan` (7 schemas) and `keycloak`; per service `<svc>_migrator` (owner) and `<svc>_app` (DML) with no rights on other schemas; revoke `PUBLIC` on `public`; Credit Scoring app role limited to INSERT/SELECT (research.md B2)
- [X] T030 [P] Write idempotent `deploy/kafka/init/create-topics.sh` (4 topics, 6 partitions, plus `loan-applications.DLT`, `scoring-results.DLT`, `approval-decisions.DLT`, `disbursements.DLT`, `--if-not-exists`)
- [X] T031 [P] Write Keycloak realm template `deploy/keycloak/realm-template.json` (roles CUSTOMER/OFFICER/ADMIN/SERVICE, `accessTokenLifespan=300`, SPA public client with PKCE and fixed audience mapper for 6 services, per-service S2S clients with audience mappers (Loan->Customer, Approval->Loan), full-scope off, test-profile clients `e2e-client` and `e2e-verifier`, seed users) and renderer `deploy/keycloak/render-realm.sh` (values from `deploy/.env`)
- [X] T032 Write infrastructure part of `deploy/docker-compose.yml`: `postgres`, `kafka` (KRaft), `redis`, `keycloak` (DB `keycloak`, `KC_HOSTNAME=http://localhost:8080`, backchannel dynamic off, import skips existing realm), idempotent jobs `kafka-init` and `realm-init`, named volumes, healthchecks, `depends_on` only `service_healthy`/`service_completed_successfully`
- [X] T033 [P] Create Customer service skeleton: `services/customer-service/src/main/java/vn/abbank/lo/customer/CustomerApplication.java`, `services/customer-service/src/main/resources/application.yml`, Liquibase master `services/customer-service/src/main/resources/db/changelog/db.changelog-master.yaml`, `services/customer-service/Dockerfile`, readiness health
- [X] T034 [P] Create Loan service skeleton: `services/loan-service/src/main/java/vn/abbank/lo/loan/LoanApplication.java`, `application.yml`, `db.changelog-master.yaml`, `Dockerfile` under `services/loan-service/`
- [X] T035 [P] Create Credit Scoring service skeleton: `services/scoring-service/src/main/java/vn/abbank/lo/scoring/ScoringApplication.java`, `application.yml`, `db.changelog-master.yaml`, `Dockerfile` under `services/scoring-service/`
- [X] T036 [P] Create Approval service skeleton: `services/approval-service/src/main/java/vn/abbank/lo/approval/ApprovalApplication.java`, `application.yml`, `db.changelog-master.yaml`, `Dockerfile` under `services/approval-service/`
- [X] T037 [P] Create Disbursement service skeleton: `services/disbursement-service/src/main/java/vn/abbank/lo/disbursement/DisbursementApplication.java`, `application.yml`, `db.changelog-master.yaml`, `Dockerfile` under `services/disbursement-service/`
- [X] T038 [P] Create Notification service skeleton: `services/notification-service/src/main/java/vn/abbank/lo/notification/NotificationApplication.java`, `application.yml`, `db.changelog-master.yaml`, `Dockerfile` under `services/notification-service/`
- [X] T039 [P] Create Admin service skeleton: `services/admin-service/src/main/java/vn/abbank/lo/admin/AdminApplication.java`, `application.yml`, `db.changelog-master.yaml`, `Dockerfile` under `services/admin-service/`
- [X] T040 Add the 7 service containers to `deploy/docker-compose.yml` (ports 8081-8087, readiness healthcheck, `stop_grace_period: 45s`, `depends_on` on infra healthy and init jobs completed, app-role DB credentials from `.env`)
- [X] T041 Create Testcontainers base (PostgreSQL, Kafka, Keycloak with rendered realm) in `common-lib/src/testFixtures/java/vn/abbank/lo/common/test/InfraTestBase.java` and token helpers `TokenFactory.java` (user token, S2S token) for T-01
- [X] T042 [P] Write unit tests `common-lib/src/test/java/vn/abbank/lo/common/kafka/ErrorClassifierTest.java` (infra vs message errors, 10-minute cap, backoff schedule) and `common-lib/src/test/java/vn/abbank/lo/common/error/GlobalExceptionHandlerTest.java` (no stack trace, traceId present)
- [X] T043 [P] Write integration tests `common-lib/src/test/java/vn/abbank/lo/common/outbox/OutboxInboxIT.java` (relay ordering, duplicate publish absorbed by inbox, lock single-leader) and `common-lib/src/test/java/vn/abbank/lo/common/kafka/AtomicDeadLetterRecovererIT.java` (crash-safe: no duplicate failure event on redelivery, `.DLT` named by source topic) with `@Tag("BR-11")`, `@Tag("BR-14")`
- [X] T044 [P] Write integration test `common-lib/src/test/java/vn/abbank/lo/common/security/SecurityChainsIT.java` against real Keycloak: user and S2S tokens both pass the issuer validator; user token (even with role `SERVICE`) rejected on `/internal/**`; wrong audience and wrong `azp` rejected; `SERVICE` token rejected on `/api/v1/**` (T-01, `@Tag("BR-06")`)

---

## Phase 3: User Story 1 - Customer submits a loan and gets scored (Priority: P1) 🎯 MVP

**Goal**: Customer logs in, submits a valid loan idempotently, receives a loan id immediately, and the loan is scored and reaches `WAITING_APPROVAL` within 60s for all three bands.

**Independent Test**: Run `us1-*.feature` plus the US1 integration tests; a customer sees status and never a score.

- [X] T045 [P] [US1] Create Liquibase changelog `services/customer-service/src/main/resources/db/changelog/001-customer.yaml` for `customer` (id = Keycloak `sub`, no unique email) per `data-model.md` `customer.id`, `customer.active`
- [X] T046 [US1] Implement Customer JIT provisioning and eligibility in `services/customer-service/src/main/java/vn/abbank/lo/customer/CustomerService.java` and `services/customer-service/src/main/java/vn/abbank/lo/customer/CustomerRepository.java` (`INSERT ... ON CONFLICT (id) DO UPDATE`, `active` := Keycloak `enabled`, no cache) citing `data-model.md` `customer.id`, `customer.active`
- [X] T047 [US1] Implement Customer endpoints `GET /api/v1/customers/me` and `GET /internal/customers/{sub}/eligibility` (allowlist `azp=loan-service`) in `services/customer-service/src/main/java/vn/abbank/lo/customer/api/CustomerController.java`
- [X] T048 [P] [US1] Create Liquibase changelog `services/loan-service/src/main/resources/db/changelog/001-loan.yaml`: `loan` (CHECKs, `uq_loan_one_active` partial unique index) citing `data-model.md` `loan.amount`, `loan.term_months`, `loan.purpose`, `loan.declared_monthly_income`, `loan.currency`, `loan.status`; `loan_transition_rule` seed and `BEFORE UPDATE OF status` trigger citing `data-model.md` `loan_transition_rule.from_status`, `loan_transition_rule.to_status`; `loan_status_history`; `idempotency_key` with deferrable FK citing `data-model.md` `idempotency_key.customer_id`, `idempotency_key.key`, `idempotency_key.request_hash`, `idempotency_key.loan_id`
- [X] T049 [US1] Implement `Loan` entity, `LoanStatus`, transition-rule loader and conditional-update repository in `services/loan-service/src/main/java/vn/abbank/lo/loan/domain/Loan.java`, `services/loan-service/src/main/java/vn/abbank/lo/loan/domain/LoanStatus.java`, `services/loan-service/src/main/java/vn/abbank/lo/loan/domain/TransitionRules.java`, `services/loan-service/src/main/java/vn/abbank/lo/loan/domain/LoanRepository.java` (from-sets read from `loan_transition_rule`; 0 rows updated = lost) citing `data-model.md` `loan.status`
- [X] T050 [P] [US1] Implement UUIDv7 generator and input validation (BR-01, BR-02 with `fieldErrors`) in `services/loan-service/src/main/java/vn/abbank/lo/loan/domain/LoanIdGenerator.java` and `services/loan-service/src/main/java/vn/abbank/lo/loan/api/SubmitLoanRequest.java` citing `data-model.md` `loan.amount`, `loan.term_months`, `loan.purpose`, `loan.declared_monthly_income`, `loan.currency`
- [X] T051 [US1] Implement idempotent submit in `services/loan-service/src/main/java/vn/abbank/lo/loan/app/SubmitLoanService.java`: key lookup first (no Customer call on hit), eligibility via Resilience4j client `services/loan-service/src/main/java/vn/abbank/lo/loan/client/CustomerClient.java`, then one tx: insert `idempotency_key`, `loan`, history, outbox `LoanSubmitted`; any `23505` => rollback, re-lookup, map by constraint name (`409 IDEMPOTENCY_KEY_REUSED`/`ACTIVE_LOAN_EXISTS`); citing `data-model.md` `idempotency_key.request_hash`
- [X] T052 [US1] Implement Loan endpoints in `services/loan-service/src/main/java/vn/abbank/lo/loan/api/LoanController.java`: `POST /api/v1/loans` (201/200), `GET /api/v1/loans`, `GET /api/v1/loans/{id}` (owner check `jwt.sub == customer_id`, 404 otherwise; never return score; Redis cache-aside, evict on every transition)
- [X] T053 [US1] Implement relay hook that moves `PENDING -> SCORING` on successful `LoanSubmitted` publish and Loan consumer for `ScoringCompleted` in `services/loan-service/src/main/java/vn/abbank/lo/loan/messaging/ScoringResultsConsumer.java` (envelope-only; apply `SCORING -> WAITING_APPROVAL`, or both transitions in one tx if still `PENDING`; rejected transitions go to `loan_event_rejection`)
- [X] T054 [P] [US1] Create Liquibase changelog `services/scoring-service/src/main/resources/db/changelog/001-scoring.yaml`: immutable `credit_assessment` (trigger blocks UPDATE/DELETE, app role INSERT/SELECT) and `scoring_failure` citing `data-model.md` `credit_assessment.loan_id`, `credit_assessment.band`, `credit_assessment.ruleset_version`, `scoring_failure.loan_id`
- [X] T055 [P] [US1] Implement deterministic scoring formula v1 with SIMULATED label in `services/scoring-service/src/main/java/vn/abbank/lo/scoring/domain/ScoringRules.java` and band classifier `services/scoring-service/src/main/java/vn/abbank/lo/scoring/domain/Band.java` (research.md A1; integer math only; `rulesetVersion=1`)
- [X] T056 [US1] Implement `LoanSubmitted` consumer in `services/scoring-service/src/main/java/vn/abbank/lo/scoring/messaging/LoanApplicationsConsumer.java` (ignore other event types; skip loans with `scoring_failure`; insert assessment then outbox `ScoringCompleted` with loan snapshot) and internal read endpoints `services/scoring-service/src/main/java/vn/abbank/lo/scoring/api/InternalScoringController.java`
- [X] T057 [P] [US1] Implement Angular customer area: OIDC login with in-memory `OAuthStorage` (only `nonce`/`PKCE_verifier` in `sessionStorage`, deleted after exchange) in `frontend/src/app/core/auth/memory-oauth-storage.ts` and `frontend/src/app/core/auth/auth.config.ts`, error-envelope interceptor `frontend/src/app/core/http/error.interceptor.ts`, role guards `frontend/src/app/core/auth/role.guard.ts` Accessibility baseline for every screen: fully keyboard-operable (visible focus, logical tab order), ARIA labels/roles on form controls and dialogs, Vietnamese `lang`; shared helpers in `frontend/src/app/core/a11y/`.
- [X] T058 [US1] Implement Angular customer loan screens (submit form with generated `Idempotency-Key`, list, detail; loading/empty/error states; Vietnamese labels; `data-testid` on every control) in `frontend/src/app/customer/loans/` Every screen handles loading, empty and error states (constitution X).
- [X] T059 [P] [US1] Write unit tests `services/scoring-service/src/test/java/vn/abbank/lo/scoring/domain/ScoringRulesTest.java` for determinism (same input twice), ratio/income/term tiers, exact scores 500 and 700 via concrete inputs, and `BandTest.java` for 499/500/699/700 (T-05, `@Tag("BR-17")`)
- [X] T060 [P] [US1] Write integration test `services/loan-service/src/test/java/vn/abbank/lo/loan/SubmitLoanIT.java` (Testcontainers PG/Kafka/Keycloak): input boundaries for `loan.amount`, `loan.term_months`, `loan.purpose`, `loan.declared_monthly_income`, `loan.currency`; `fieldErrors` names the wrong field; unique sortable ids; non-owner gets 404; score never in any response (T-05, `@Tag("BR-01")`,`@Tag("BR-02")`,`@Tag("BR-08")`,`@Tag("BR-09")`) Also cover an inactive customer: submission rejected with `403 CUSTOMER_INACTIVE` before any loan row or idempotency row exists (FR-005).
- [X] T061 [P] [US1] Write integration test `services/loan-service/src/test/java/vn/abbank/lo/loan/LoanSagaScoringIT.java`: submit -> `LoanSubmitted` -> assessment -> `WAITING_APPROVAL` within budget for all three bands (T-02 success branch)
- [X] T062 [P] [US1] Write Cucumber feature `e2e/src/test/resources/features/us1-submit-loan.feature` tagged `@NT-2 @NT-3 @NT-4 @BR-01 @BR-02 @BR-08 @BR-09 @FR-005` with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/LoanApiSteps.java` (REST Assured + Awaitility 60s, each scenario creates its own customer through the Keycloak Admin REST API with password and `temporary=false`, no DB writes, no sleeps) and helper `e2e/src/test/java/vn/abbank/lo/e2e/support/KeycloakUserFactory.java` (the Admin Service endpoint replaces it only in the US7 feature) Include a scenario where a customer disabled in Keycloak (via `KeycloakUserFactory`) submits a loan and gets `403 CUSTOMER_INACTIVE` with no loan created and no `LoanSubmitted` event (FR-005).
- [X] T063 [P] [US1] Write Playwright UI feature `e2e/src/test/resources/features/us1-submit-loan-ui.feature` with Page Objects `e2e/src/test/java/vn/abbank/lo/e2e/pages/LoginPage.java` and `e2e/src/test/java/vn/abbank/lo/e2e/pages/SubmitLoanPage.java`, `data-testid` selectors, real Keycloak login (tags `@NT-2 @NT-3`) Add a keyboard-only submit scenario (no mouse) and assert ARIA labels on the form controls (spec decision 12.8).

---

## Phase 4: User Story 2 - Officer approves or rejects (Priority: P1)

**Goal**: Officers see one shared queue (all bands), decide with a reason code, and the loan becomes `APPROVED` or `REJECTED`; BR-04..07 hold.

**Independent Test**: Run `us2-approval.feature` and `DecisionConcurrencyIT`, `RoleAndSeparationIT`.

- [X] T064 [P] [US2] Create Liquibase changelog `services/approval-service/src/main/resources/db/changelog/001-approval.yaml` for `approval_queue_entry` and `approval_decision` (CHECKs) citing `data-model.md` `approval_queue_entry.loan_id`, `approval_queue_entry.state`, `approval_decision.loan_id`, `approval_decision.outcome`, `approval_decision.reject_reason_code`, `approval_decision.decided_by`, `approval_decision.internal_note`
- [X] T065 [US2] Implement `ScoringCompleted` consumer in `services/approval-service/src/main/java/vn/abbank/lo/approval/messaging/ScoringResultsConsumer.java`: unconditional `INSERT approval_queue_entry(state='QUEUED')` for all three bands, outbox `ApprovalQueued`; no calls to other services; citing `data-model.md` `approval_queue_entry.state`
- [X] T066 [P] [US2] Implement Loan status client with Resilience4j in `services/approval-service/src/main/java/vn/abbank/lo/approval/client/LoanStatusClient.java` and Loan internal endpoint `POST /internal/loans/status` (`azp=approval-service`) in `services/loan-service/src/main/java/vn/abbank/lo/loan/api/InternalLoanController.java` (D-1)
- [X] T067 [US2] Implement queue endpoint `GET /api/v1/approvals/queue` in `services/approval-service/src/main/java/vn/abbank/lo/approval/api/ApprovalController.java`: batch status check, show only Loan-confirmed `WAITING_APPROVAL`, mark `VOID` for `CANCELLED`/`FAILED`, hide `SCORING`, return score/band/snapshot, `503` if Loan unreachable
- [X] T068 [US2] Implement decision flow in `services/approval-service/src/main/java/vn/abbank/lo/approval/app/DecisionService.java`: checks in order JWT roles, effective roles via `KeycloakAdminClient`, `jwt.sub != customer_id` (`SELF_DECISION`), Loan status (`LOAN_NOT_DECIDABLE`), then `UPDATE ... WHERE state='QUEUED'` + insert decision + outbox `ApprovalApproved`/`ApprovalRejected` (code only, never `internal_note`); loser gets `409 ALREADY_DECIDED`; citing `data-model.md` `approval_decision.outcome`, `approval_decision.reject_reason_code`, `approval_queue_entry.state`
- [X] T069 [US2] Implement Loan consumer for `ApprovalApproved`/`ApprovalRejected` in `services/loan-service/src/main/java/vn/abbank/lo/loan/messaging/ApprovalDecisionsConsumer.java` (envelope-only; `WAITING_APPROVAL -> APPROVED|REJECTED`; never `FAILED`) and `GET /internal/decisions/{loanId}` in `services/approval-service/src/main/java/vn/abbank/lo/approval/api/InternalDecisionController.java`
- [X] T070 [P] [US2] Implement Angular staff approval screens (queue showing score and band, decision dialog with reason-code select and internal note, handle `409`/`403`/`503`) in `frontend/src/app/staff/approval/` Every screen handles loading, empty and error states, shows backend errors from the error envelope, and meets the accessibility baseline from the customer area (constitution X, spec decision 12.8).
- [X] T071 [P] [US2] Write integration test `services/approval-service/src/test/java/vn/abbank/lo/approval/DecisionConcurrencyIT.java`: two officers decide the same loan truly in parallel (`CountDownLatch`), exactly one wins, loser `409 ALREADY_DECIDED`; rejected loan never approved (T-04, `@Tag("BR-04")`,`@Tag("BR-05")`)
- [X] T072 [P] [US2] Write integration test `services/approval-service/src/test/java/vn/abbank/lo/approval/RoleAndSeparationIT.java`: ADMIN token cannot decide; token with both roles gets `ROLE_CONFLICT`; account holding ADMIN in Keycloak with an older OFFICER-only token is refused (effective-role check); officer deciding own loan gets `SELF_DECISION`; Keycloak down => `503` (`@Tag("BR-06")`,`@Tag("BR-07")`)
- [X] T073 [P] [US2] Write integration test `services/approval-service/src/test/java/vn/abbank/lo/approval/ApprovalQueueGateIT.java`: NOT_ELIGIBLE band appears in the queue; cancelled/failed loans never appear or decide (`LOAN_NOT_DECIDABLE`); Loan stopped => queue `503` yet entries survive and show after restart (`@Tag("BR-12")`)
- [X] T074 [P] [US2] Write Cucumber feature `e2e/src/test/resources/features/us2-approval.feature` tagged `@NT-5 @NT-6 @BR-04 @BR-05 @BR-06 @BR-07` with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/ApprovalSteps.java` and Playwright page `e2e/src/test/java/vn/abbank/lo/e2e/pages/ApprovalQueuePage.java`

---

## Phase 5: User Story 5 - Duplicate and concurrent protection (Priority: P1)

**Goal**: Retries, redelivered events and parallel requests never create duplicate effects (BR-03, BR-04, BR-10, BR-11).

**Independent Test**: Run `us5-idempotency-concurrency.feature` and the parallel integration tests.

- [X] T075 [US5] Harden request canonicalisation used by `request_hash` in `services/loan-service/src/main/java/vn/abbank/lo/loan/app/RequestHasher.java` (field order, number formatting) and add the parallel-retry fix verification to `services/loan-service/src/test/java/vn/abbank/lo/loan/RequestHasherTest.java` citing `data-model.md` `idempotency_key.request_hash`
- [X] T076 [P] [US5] Write integration test `services/loan-service/src/test/java/vn/abbank/lo/loan/IdempotencyConcurrencyIT.java`: sequential retry returns the original id; two parallel POSTs with the same key and body return the same id (never `ACTIVE_LOAN_EXISTS`); same key different body => `409 IDEMPOTENCY_KEY_REUSED`; retry while Customer is down still returns the original id (T-04, `@Tag("BR-10")`)
- [X] T077 [P] [US5] Write integration test `services/loan-service/src/test/java/vn/abbank/lo/loan/ActiveLoanConcurrencyIT.java`: two parallel POSTs with different keys for one customer create exactly one loan, loser `409 ACTIVE_LOAN_EXISTS`; new loan accepted after terminal state (T-04, `@Tag("BR-03")`)
- [X] T078 [P] [US5] Write redelivery tests proving one effect per redelivered event: `services/scoring-service/src/test/java/vn/abbank/lo/scoring/RedeliveryIT.java` (one assessment), `services/approval-service/src/test/java/vn/abbank/lo/approval/RedeliveryIT.java` (one queue entry), `services/loan-service/src/test/java/vn/abbank/lo/loan/RedeliveryIT.java` (no second transition), including `x-replay` reprocessing of a `DEAD_LETTERED` inbox row (`@Tag("BR-11")`)
- [X] T079 [P] [US5] Write Cucumber feature `e2e/src/test/resources/features/us5-idempotency-concurrency.feature` tagged `@NT-10 @NT-11 @BR-03 @BR-04 @BR-10 @BR-11` with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/ConcurrencySteps.java` (real parallel requests; event redelivery driven by a test-only Kafka producer `e2e/src/test/java/vn/abbank/lo/e2e/support/KafkaTestProducer.java` resending the original record, no database access)

---

## Phase 6: User Story 3 - Disbursement, compensation, notifications (Priority: P2)

**Goal**: Approved loans are disbursed (simulated) or compensated, and customers get one notification per outcome.

**Independent Test**: Run `us3-disbursement-notification.feature`; forced failure amount ends with 666.

- [X] T080 [P] [US3] Create Liquibase changelog `services/disbursement-service/src/main/resources/db/changelog/001-disbursement.yaml` for `disbursement` and `disbursement_compensation` citing `data-model.md` `disbursement.status`, `disbursement.loan_id`, `disbursement_compensation.loan_id`
- [X] T081 [US3] Implement `ApprovalApproved` consumer and simulated disbursement (SIMULATED label; profile `sim` forced failure when `amount % 1000 == 666`) in `services/disbursement-service/src/main/java/vn/abbank/lo/disbursement/messaging/ApprovalDecisionsConsumer.java` and `services/disbursement-service/src/main/java/vn/abbank/lo/disbursement/app/DisbursementService.java`: one tx for inbox + `PROCESSING` + success or (`FAILED` -> `COMPENSATED` + compensation row + outbox `DisbursementFailed` and `DisbursementCompensated`); ignore non-approved events; citing `data-model.md` `disbursement.status`
- [X] T082 [US3] Implement idempotent compensation component `services/disbursement-service/src/main/java/vn/abbank/lo/disbursement/app/CompensationService.java` (`ON CONFLICT DO NOTHING` on `disbursement_compensation.loan_id`, one event) and Disbursement endpoints `GET /api/v1/disbursements?loanId=` (owner check by `sub`) and `GET /internal/disbursements/{loanId}` in `services/disbursement-service/src/main/java/vn/abbank/lo/disbursement/api/DisbursementController.java`
- [X] T083 [P] [US3] Create Liquibase changelog `services/notification-service/src/main/resources/db/changelog/001-notification.yaml` for `notification` citing `data-model.md` `notification.type`, `notification.loan_id`, `notification.read_at`
- [X] T084 [US3] Implement Notification consumers for `ApprovalApproved`/`ApprovalRejected` (reject message from `rejectReasonCode` label only, never score or note), `DisbursementSucceeded`, `DisbursementCompensated` in `services/notification-service/src/main/java/vn/abbank/lo/notification/messaging/NotificationConsumers.java` with unique `(loan_id, type)` and SIMULATED mailbox/log channel `services/notification-service/src/main/java/vn/abbank/lo/notification/channel/SimulatedChannel.java`, citing `data-model.md` `notification.type`
- [X] T085 [US3] Implement Notification endpoints `GET /api/v1/notifications` (with `unreadCount`), `POST /api/v1/notifications/{id}/read` (owner only) and `GET /internal/notifications?loanId=` in `services/notification-service/src/main/java/vn/abbank/lo/notification/api/NotificationController.java`
- [X] T086 [P] [US3] Implement Loan consumer for `Disbursement*` events (append `loan_timeline_note`, never change status) in `services/loan-service/src/main/java/vn/abbank/lo/loan/messaging/DisbursementsConsumer.java`
- [X] T087 [P] [US3] Implement Angular notification list with unread badge and disbursement result view in `frontend/src/app/customer/notifications/` and `frontend/src/app/customer/disbursement/` Every screen handles loading, empty and error states, shows backend errors from the error envelope, and meets the accessibility baseline from the customer area (constitution X, spec decision 12.8).
- [X] T088 [P] [US3] Write integration test `services/disbursement-service/src/test/java/vn/abbank/lo/disbursement/DisbursementSagaIT.java`: success branch and forced-failure branch (`FAILED`->`COMPENSATED`, loan stays `APPROVED`); call `CompensationService` twice => one compensation row and one event; redelivered `ApprovalApproved` => one disbursement; REJECTED/CANCELLED loan => none (T-02, `@Tag("BR-15")`,`@Tag("BR-16")`,`@Tag("BR-11")`)
- [X] T089 [P] [US3] Write integration test `services/notification-service/src/test/java/vn/abbank/lo/notification/NotificationIT.java`: one notification per `(loan_id,type)` under redelivery of each consumed event type; customer A cannot read customer B's notifications; reject notification content never contains the score; Notification stopped then restarted still delivers (`@Tag("BR-08")`,`@Tag("BR-09")`,`@Tag("BR-11")`)
- [X] T090 [P] [US3] Write Cucumber feature `e2e/src/test/resources/features/us3-disbursement-notification.feature` tagged `@NT-7 @NT-8 @BR-15 @BR-16 @BR-11` (success for all three bands, forced-failure amount ending 666 gives compensation, one notification, loan stays APPROVED, mark read lowers unread count) with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/DisbursementSteps.java` and page `e2e/src/test/java/vn/abbank/lo/e2e/pages/NotificationsPage.java`

---

## Phase 7: User Story 4 - Customer cancels (Priority: P2)

**Goal**: Cancel before the queue, refuse after; the cancel vs scoring race has one explicit winner.

**Independent Test**: Run `us4-cancel.feature` and `CancelRaceIT`.

- [X] T091 [US4] Implement cancel in `services/loan-service/src/main/java/vn/abbank/lo/loan/app/CancelLoanService.java` and `POST /api/v1/loans/{id}/cancel`: conditional update from `PENDING`/`SCORING` only, outbox `LoanCancelled`, loser `409 LOAN_NOT_CANCELLABLE`; owner check by `sub`; evict cache; citing `data-model.md` `loan.status`
- [X] T092 [US4] Extend `services/loan-service/src/main/java/vn/abbank/lo/loan/messaging/ScoringResultsConsumer.java` handling for the BR-13 loser path: when the loan is already `CANCELLED`, write `loan_event_rejection` with reason, log WARN, ack (explicit, never silent); citing `data-model.md` `loan.status`
- [X] T093 [P] [US4] Make Credit Scoring ignore `LoanCancelled`/`LoanFailed` explicitly (DEBUG log, ack) in `services/scoring-service/src/main/java/vn/abbank/lo/scoring/messaging/LoanApplicationsConsumer.java`
- [X] T094 [P] [US4] Add cancel action (visible only in `PENDING`/`SCORING`, confirm dialog, error display) to `frontend/src/app/customer/loans/loan-detail.component.ts` Every screen handles loading, empty and error states, shows backend errors from the error envelope, and meets the accessibility baseline from the customer area (constitution X, spec decision 12.8).
- [X] T095 [P] [US4] Write integration test `services/loan-service/src/test/java/vn/abbank/lo/loan/CancelRaceIT.java`: cancel and `ScoringCompleted` applied truly in parallel, exactly one wins and the loser is explicit (409 or recorded rejection); cancelled loan never reaches the queue, never decided, never disbursed (T-04, `@Tag("BR-12")`,`@Tag("BR-13")`)
- [X] T096 [P] [US4] Write Cucumber feature `e2e/src/test/resources/features/us4-cancel.feature` tagged `@NT-9 @BR-12 @BR-13` with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/CancelSteps.java` (cancel allowed before queue, refused once `WAITING_APPROVAL`, new loan allowed afterwards, no edit action in UI)

---

## Phase 8: User Story 6 - Permanent failures, stop and restart (Priority: P2)

**Goal**: Bounded retries end in `FAILED` exactly once with one notification; stopping any service loses nothing; data survives `down`/`up`.

**Independent Test**: Run `us6-failures-restart.feature` (tag `@serial`) and the failure integration tests.

- [X] T097 [P] [US6] Implement Loan as sole authority for `FAILED` in `services/loan-service/src/main/java/vn/abbank/lo/loan/messaging/FailureSignalsConsumer.java` and `services/loan-service/src/main/java/vn/abbank/lo/loan/app/FailLoanService.java`: `ScoringFailed`/`ApprovalEnqueueFailed` => conditional update to `FAILED` (never after a decision), only on win write outbox `LoanFailed` with `cause`; loser recorded in `loan_event_rejection`; citing `data-model.md` `loan.status`
- [X] T098 [US6] Implement Loan recoverer hook in `services/loan-service/src/main/java/vn/abbank/lo/loan/messaging/LoanDeadLetterHook.java`: exhausted `ScoringCompleted`/`ScoringFailed`/`ApprovalEnqueueFailed` => `FAILED` (`LOAN_PROCESSING_FAILED`) + `LoanFailed`; decision and disbursement events only dead-lettered, never `FAILED`
- [X] T099 [P] [US6] Implement Credit Scoring permanent-failure path (profile `sim`: `amount % 1000 == 999`, SIMULATED) with recoverer hook writing `scoring_failure` ON CONFLICT DO NOTHING and outbox `ScoringFailed` in `services/scoring-service/src/main/java/vn/abbank/lo/scoring/messaging/ScoringDeadLetterHook.java` citing `data-model.md` `scoring_failure.loan_id`
- [X] T100 [P] [US6] Implement Approval enqueue-failure hook writing `ENQUEUE_FAILED` row ON CONFLICT DO NOTHING plus outbox `ApprovalEnqueueFailed` in `services/approval-service/src/main/java/vn/abbank/lo/approval/messaging/ApprovalDeadLetterHook.java` (a decided or queued loan never becomes `ENQUEUE_FAILED`) citing `data-model.md` `approval_queue_entry.state`
- [X] T101 [P] [US6] Implement Disbursement recoverer hook (exhausted retries => `FAILED`->`COMPENSATED` in one tx) in `services/disbursement-service/src/main/java/vn/abbank/lo/disbursement/messaging/DisbursementDeadLetterHook.java`
- [X] T102 [P] [US6] Implement Notification consumer for `LoanFailed` on `loan-applications` (D-2; `LOAN_FAILED` unique per loan; ignore other event types) in `services/notification-service/src/main/java/vn/abbank/lo/notification/messaging/LoanFailedConsumer.java` citing `data-model.md` `notification.type`, `notification.loan_id`
- [X] T103 [P] [US6] Configure graceful shutdown and listener lifecycle checks (stop accepting, finish in-flight, commit offsets) for every service in `services/*/src/main/resources/application.yml` and add `common-lib/src/test/java/vn/abbank/lo/common/lifecycle/GracefulShutdownIT.java`
- [X] T104 [US6] Write integration test `services/loan-service/src/test/java/vn/abbank/lo/loan/FailureAuthorityIT.java`: cancel wins then `ScoringFailed` => no `LoanFailed`, no notification; `ScoringFailed` first then cancel => explicit refusal; decision recorded then `ApprovalEnqueueFailed` ignored (FR-022a); exactly one `LoanFailed` per loan (T-02 failure branch, T-04, `@Tag("BR-14")`,`@Tag("BR-13")`)
- [X] T105 [P] [US6] Write integration test `services/scoring-service/src/test/java/vn/abbank/lo/scoring/DeadLetterFlowIT.java`: forced failure is retried 5 times, then exactly one `loan-applications.DLT` record, one `scoring_failure` row and one `ScoringFailed` event exist; broker restart mid-recover causes no duplicate failure event (T-02, `@Tag("BR-14")`)
- [X] T106 [P] [US6] Write Cucumber feature `e2e/src/test/resources/features/us6-failures-restart.feature` tagged `@serial @NT-12 @NT-13 @NT-14 @BR-14 @BR-11` (stop each service in turn then start; forced failure amount ending 999 => FAILED once, one notification, DLT record present, read with a test Kafka consumer; the Admin view of it is asserted in the US7 feature; `down` then `up` without `-v` keeps data and a pre-created user can still log in) with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/ResilienceSteps.java` and `e2e/src/test/java/vn/abbank/lo/e2e/support/ComposeControl.java`

---

## Phase 9: User Story 8 - Security, traceability, operations (Priority: P2)

**Goal**: One-command start, security checks, schema isolation, trace log correlation, latency budget.

**Independent Test**: Run `us8-*.feature`, `SchemaBoundaryIT`, then `scripts/e2e.sh`.

- [X] T107 [P] [US8] Write `frontend/Dockerfile` and `frontend/nginx.conf` (static SPA on port 4200 inside compose, no API proxying)
- [X] T108 [US8] Finish `deploy/docker-compose.yml` with the `frontend` (nginx) container and verify the one-command start `docker compose -f deploy/docker-compose.yml up -d --wait`: all containers healthy, no manual steps, CORS allowlist `http://localhost:4200` set in every service
- [X] T109 [P] [US8] Write schema-boundary integration test `services/loan-service/src/test/java/vn/abbank/lo/loan/SchemaBoundaryIT.java` (and equivalent `SchemaBoundaryIT` in each other service): connect as `<svc>_app` and expect `permission denied` on every other schema, including JOIN/view attempts and Credit Scoring UPDATE/DELETE on `credit_assessment` (T-03, `@Tag("BR-11")`)
- [X] T110 [P] [US8] Write E2E security feature `e2e/src/test/resources/features/us8-security.feature` tagged `@NT-16 @NT-17 @BR-06 @BR-07 @BR-08` with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/SecuritySteps.java`: user token rejected on `/internal/**` even when granted `SERVICE`; S2S token with wrong audience rejected; customer cannot read another's loan; login, reload, then no access/refresh/id token in `localStorage` or `sessionStorage`; `psql` as `loan_app` against `customer_svc` denied
- [X] T111 [P] [US8] Write E2E operations feature `e2e/src/test/resources/features/us8-operations.feature` tagged `@NT-1 @NT-15 @NFR-02 @NFR-06` with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/TraceSteps.java` (fresh start healthy; take `X-Trace-Id` from `POST /loans`, grep container logs of Loan, Credit Scoring, Approval and, on the approve branch, Disbursement and Notification)
- [X] T112 [P] [US8] Write E2E latency feature `e2e/src/test/resources/features/us8-latency.feature` tagged `@NFR-07 @NFR-08` measuring submit-to-`WAITING_APPROVAL` and decide-to-visible under the 60s Awaitility cap, plus a test injecting one transient fault per hop in `services/loan-service/src/test/java/vn/abbank/lo/loan/TransientFaultLatencyIT.java`
- [X] T113 [P] [US8] Write E2E runner `scripts/e2e.sh` (init-env, compose up --wait, Cucumber pass 1 parallel excluding `@serial`, pass 2 `@serial`, report to `e2e/target/cucumber-report`, evidence on failure to `e2e/target/evidence/`: container logs, Playwright traces and screenshots, REST request/response) and evidence hooks `e2e/src/test/java/vn/abbank/lo/e2e/support/EvidenceHooks.java`

---

## Phase 10: User Story 7 - Admin operations (Priority: P3)

**Goal**: Admin manages accounts and roles safely, sees all loans from the read model, inspects and replays failed events.

**Independent Test**: Run `us7-admin.feature`, `RoleGrantConcurrencyIT`, `ReadModelIT`.

- [X] T114 [P] [US7] Create Liquibase changelog `services/admin-service/src/main/resources/db/changelog/001-admin.yaml` for `loan_overview`, `permission_change_log` (immutable), `replay_log` (immutable), `failed_event` citing `data-model.md` `loan_overview.status`, `loan_overview.failure_claim`, `permission_change_log.action`, `permission_change_log.result`, `replay_log.result`, `failed_event.topic`, `failed_event.partition`, `failed_event.kafka_offset`, `failed_event.consumer_group`
- [X] T115 [US7] Implement Admin read-model consumers for all four topics in `services/admin-service/src/main/java/vn/abbank/lo/admin/messaging/ReadModelConsumers.java` (status only from `LoanSubmitted`, `ScoringCompleted`, `ApprovalApproved/Rejected`, `LoanCancelled`, `LoanFailed`; `ScoringFailed`/`ApprovalEnqueueFailed` only into `failure_claim`; terminal states never overwritten) citing `data-model.md` `loan_overview.status`, `loan_overview.failure_claim`, and `GET /api/v1/admin/loans` in `services/admin-service/src/main/java/vn/abbank/lo/admin/api/AdminLoanController.java`
- [X] T116 [US7] Implement account management in `services/admin-service/src/main/java/vn/abbank/lo/admin/app/AccountService.java` and `services/admin-service/src/main/java/vn/abbank/lo/admin/api/AccountController.java`: create (password, `temporary=false`), disable, revoke, grant under `pg_advisory_xact_lock(hashtext(subject))` reading effective roles before and after, revoking the just-granted role on `OFFICER`+`ADMIN` conflict (`409 ROLE_CONFLICT`), logging every result, logging out Keycloak sessions after each change; citing `data-model.md` `permission_change_log.action`, `permission_change_log.result` Also expose `GET /api/v1/admin/permission-log` (immutable log, newest first).
- [X] T117 [US7] Implement DLT ingestion in `services/admin-service/src/main/java/vn/abbank/lo/admin/messaging/DltConsumer.java` (four `.DLT` topics, own consumer group; store `consumer_group`, `exception`; unique `(topic, partition, kafka_offset)`) and `GET /api/v1/admin/failed-events` citing `data-model.md` `failed_event.topic`, `failed_event.partition`, `failed_event.kafka_offset`, `failed_event.consumer_group`
- [X] T118 [US7] Implement replay in `services/admin-service/src/main/java/vn/abbank/lo/admin/app/ReplayService.java` and `POST /api/v1/admin/failed-events/{id}/replay`: refuse when `loan_id`/`event_id` missing or loan unknown; refuse loan-advancing events for `FAILED`/`CANCELLED` loans; allow notification/admin/disbursement-side replays; republish original bytes and `eventId` with `x-replay=true`; log to `replay_log` (`REPLAYED|REFUSED`) citing `data-model.md` `replay_log.result` Also expose `GET /api/v1/admin/replay-log` (immutable log, newest first).
- [X] T119 [P] [US7] Implement Angular staff administration screens (accounts and roles, all loans with score/band, failed events with replay, logs; officer vs admin guards) in `frontend/src/app/staff/admin/` Every screen handles loading, empty and error states, shows backend errors from the error envelope, and meets the accessibility baseline from the customer area (constitution X, spec decision 12.8).
- [X] T120 [P] [US7] Write integration test `services/admin-service/src/test/java/vn/abbank/lo/admin/RoleGrantConcurrencyIT.java`: two Admins grant `OFFICER` and `ADMIN` to the same user in parallel, exactly one succeeds, user never ends with both, both outcomes logged (T-04, `@Tag("BR-07")`); direct Keycloak combination still refused by Approval Also assert `GET /api/v1/admin/permission-log` lists both outcomes.
- [X] T121 [P] [US7] Write integration test `services/admin-service/src/test/java/vn/abbank/lo/admin/ReadModelIT.java`: read model answers while Loan/Approval containers are stopped; cancelled loan shows `CANCELLED` even if a `ScoringFailed` claim arrived first; replay on a `FAILED` loan never resurrects it (`@Tag("BR-12")`, `@Tag("BR-14")`)
- [X] T122 [P] [US7] Write Cucumber feature `e2e/src/test/resources/features/us7-admin.feature` tagged `@NT-13 @NT-16 @BR-06 @BR-07` with steps `e2e/src/test/java/vn/abbank/lo/e2e/steps/AdminSteps.java` and page `e2e/src/test/java/vn/abbank/lo/e2e/pages/AdminLoansPage.java` (Admin cannot decide; permission-log and replay-log list the grants and replay attempts just made; forbidden role combination refused; failed event visible; replay of FAILED loan refused)

---

## Phase 11: Polish & Cross-Cutting Concerns

- [X] T123 [P] Generate `docs/traceability.md` from Cucumber tags and JUnit `@Tag` values via `scripts/gen-traceability.sh`, and add test `common-lib/src/test/java/vn/abbank/lo/common/TraceabilityCoverageTest.java` failing when any BR-01..17, NFR-01..08, T-01..06 or NT-1..17 lacks a test Also fails when a test is silenced (T-06): scan `@Disabled`, `@Ignore`, `@Tag("skip")`, Cucumber `@wip`/`@skip`/`@ignore`, and runner/surefire retry settings (`rerunFailingTestsCount`, `cucumber.execution.retry`).
- [X] T124 [P] Label every simulated component (scoring, disbursement, notification channel, forced-failure switches) in code comments and `docs/simulation.md`; verify notification content shows the simulation label
- [X] T125 [P] Constitution compliance sweep: no `ddl-auto` other than `validate`, no entity maps another schema, no secrets in repo or images (`scripts/check-no-secrets.sh`), `.gitignore` covers generated files; record result in `docs/compliance.md` Include a T-06 check that no test is skipped, deleted or weakened (assertions removed) relative to `docs/traceability.md`.
- [X] T126 Run all quickstart.md scenarios end to end and fix drift; update `specs/001-loan-origination/quickstart.md` only if commands changed

---

## Dependencies & Execution Order

- **Setup** (Phase 1) -> **Foundational** (Phase 2) -> user stories -> **Polish**.
- Inside Foundational: contracts (OpenAPI, event schemas) before any code that implements them; `common-lib` tasks before service skeletons; Testcontainers base before any integration test.
- **US1** has no dependency on other stories. It includes the full idempotent submit flow (research.md B4), so US5 adds verification only.
- **US2** needs US1 (loans reach `WAITING_APPROVAL`) and the Loan internal status endpoint it adds.
- **US5** needs US1 and US2 (it exercises submit, decisions and redelivery).
- **US3** needs US2 (`ApprovalApproved`). **US4** needs US1 only (cancel and scoring race); its gate assertions also use US2.
- **US6** needs US1-US3 (failure paths touch Scoring, Approval, Disbursement, Notification) and the D-2 consumer in Notification.
- **US8** can start after US1; its full run needs every service container.
- **US7** needs US1 and US2 to have loans and decisions to administer; replay and failed-event scenarios need US6. No earlier story depends on US7.
- **Polish** last; traceability coverage test requires all story tests.

### Story completion order

US1 -> US2 -> US5 -> (US3, US4 in parallel) -> US6 -> US8 -> US7 -> Polish

## Parallel Execution Examples

- **Foundational**: all 7 OpenAPI tasks and the event-schema task run in parallel; then `common-lib` tasks (event, error, trace, resilience, security, kafka, outbox, inbox, cache, keycloak client) in parallel across different packages; the 7 service skeletons in parallel.
- **US1**: Customer service, Loan changelog and entity work, Credit Scoring formula and its unit tests, and the Angular auth/screens can proceed in parallel; `SubmitLoanService` and the controller follow the entity and client tasks.
- **US2 and US3**: Approval service work and Disbursement/Notification services are in different modules; once `ApprovalApproved` is defined (contracts exist from Phase 2) Disbursement and Notification can start while Approval finishes decision hardening.
- **Tests**: integration tests per service are in different files and run in parallel; Cucumber `@serial` scenarios run in a separate second pass.

## Implementation Strategy

### MVP first (P1 trio)

1. Phase 1 and Phase 2 complete.
2. US1, then US2, then US5 verification: a customer submits, the loan is scored and decided, and duplicates/concurrency are proven. Stop and validate with `scripts/e2e.sh` (parallel pass).
3. Demo: submit, approve, no disbursement yet.

### Incremental delivery

1. Add US3 (disbursement and notifications), US4 (cancel) in parallel.
2. Add US6 (failures, restart, DLT) then US8 (security, trace, latency, one-command start).
3. Add US7 (admin) last; US1-US6 scenarios do not depend on it (users come from `KeycloakUserFactory`, redelivery from `KafkaTestProducer`).
4. Polish: traceability, compliance sweep, simulation docs.

### Exam rule coverage (quick map)

BR-01/02 US1; BR-03/10/11 US5 (+US1); BR-04/05/06/07 US2 (+US7); BR-08/09 US1, US3; BR-12/13 US4; BR-14 US6; BR-15/16 US3; BR-17 US1; NT-1/15/16/17 US8; NT-12/13/14 US6; NT-10/11 US5; NT-9 US4; NT-7/8 US3; NT-5/6 US2; NT-2/3/4 US1.

## Open items carried from plan

- D-1 (Approval -> Loan status check) was confirmed by the project owner on 2026-12-15; US2 tasks T066-T068 implement it as planned.
- Residual risk accepted in plan: Loan-side message failures on decision or disbursement events are dead-lettered and require Admin replay.

