# Loan Origination Constitution

Hệ thống xử lý khoản vay trực tuyến; bài capstone đào tạo kiến trúc Microservices (ABBank).
Nguồn sự thật cao nhất là đề thi `debai/de-thi-capstone-loan-origination-microservices.md`
(kèm `debai/00-tong-quan-va-cach-dung.md`, `debai/de-bai-*.md`, `debai/openapi/`). Mọi mâu thuẫn
thì đề thắng. Mục 6 của đề (kiến trúc) là cố định: MUST NOT đề xuất thay đổi hay "cải tiến".
Spec, plan, task, test MUST dẫn chiếu đúng mã của đề: BR-01..17, NFR-01..08, T-01..06.

## Bối cảnh dự án

- Luồng: gửi hồ sơ vay → tự chấm điểm tín dụng → nhân viên phê duyệt → giải ngân mô phỏng →
  thông báo. Vai: Customer, Approval Officer, Admin, Credit Scoring.
- Frontend: Backbase Angular SPA (Customer Portal, Admin Portal).
- Backend: Java 21, Spring Boot 3.5.x; 7 service: Customer, Loan, Credit Scoring, Approval,
  Disbursement, Notification, Admin.
- Hạ tầng: PostgreSQL, Liquibase, Kafka (KRaft), Redis, Keycloak, Resilience4j, Docker Compose,
  OpenAPI.
- Kiểm thử: JUnit, Testcontainers, REST Assured, Awaitility, Playwright.
- Thời lượng 2 tuần; đội 1 người.

## Core Principles

### I. Kiến trúc cố định
- Đúng 7 service; mỗi service một bounded context và một schema riêng.
- MUST NOT có API gateway, orchestrator hay topic thứ năm.
- Chỉ Loan Service được chuyển trạng thái hồ sơ.
- REST đồng bộ giữa service chỉ qua `/internal/**`, hạn chế tối đa; mỗi lần dùng MUST ghi lý do
  trong plan.

Lý do: đề mục 6 cố định kiến trúc; lệch khỏi đó là sai đề, không phải cải tiến.

### II. Dữ liệu do database cưỡng chế
- Mỗi service một DB role chỉ có quyền trên schema của mình; MUST NOT đọc/ghi schema khác, kể cả
  JOIN hay view.
- Thay đổi schema MUST chỉ qua Liquibase changelog có version.
- Redis chỉ là cache-aside. Dữ liệu chống trùng (BR-10, BR-11) MUST bền vững và commit cùng
  transaction với dữ liệu nghiệp vụ.
- Read model của Admin MUST xây từ event và đọc được khi service khác đang chết.

Lý do: ranh giới dữ liệu chỉ đáng tin khi do database cưỡng chế, không do quy ước.

### III. Saga và messaging đáng tin cậy
- Choreography trên 4 topic: `loan-applications`, `scoring-results`, `approval-decisions`,
  `disbursements`; mỗi topic một `.DLT`; key là mã hồ sơ.
- Producer MUST dùng acks=all, idempotence và Transactional Outbox.
- Consumer MUST tắt auto-commit, commit thủ công sau khi xử lý, và Inbox dedup theo eventId.
- Retry MUST có backoff và hạn mức; hết hạn mức thì vào `.DLT` và hồ sơ chuyển FAILED tường
  minh. MUST NOT nuốt lỗi hay để hồ sơ treo (BR-14, NFR-04).
- Mỗi bước saga MUST có bù trừ idempotent (BR-16). Mọi service MUST graceful shutdown.

Lý do: giao hàng at-least-once chỉ an toàn khi có dedup, bù trừ và đường lỗi tường minh.

### IV. Đúng đắn dưới đồng thời
- Mọi BR MUST đúng với request đồng thời, nhiều instance và sau restart; MUST cưỡng chế ở tầng
  lưu trữ, MUST NOT dựa vào lock trong bộ nhớ.
- Tập chuyển trạng thái hợp lệ MUST định nghĩa ở một nơi; chuyển ngoài tập MUST bị từ chối
  tường minh. Trạng thái cuối bất biến (BR-05, BR-12).
- Bên thua tranh chấp MUST nhận lỗi tường minh (BR-04, BR-13). BR-10 ưu tiên hơn BR-03.
- Bản ghi đánh giá tín dụng MUST bất biến.

Lý do: lock cục bộ vỡ khi scale ngang; chỉ ràng buộc ở storage mới sống qua restart.

### V. Bảo mật và phân tách nhiệm vụ
- Keycloak là IdP duy nhất; SPA MUST dùng OIDC Authorization Code + PKCE.
- Mọi service MUST tự xác thực JWT: issuer, chữ ký, hạn dùng, audience.
- S2S MUST dùng client_credentials, role SERVICE, audience đúng service đích; `/internal/**`
  MUST từ chối token người dùng và frontend.
- Admin MUST NOT bao giờ duyệt hồ sơ; không tài khoản nào giữ cả hai quyền, kể cả khi quyền bị
  tạo trực tiếp trong Keycloak (BR-06, BR-07).
- Khách hàng chỉ thấy dữ liệu của mình và MUST NOT thấy điểm tín dụng, kể cả trong payload
  (BR-08, BR-09).
- CORS MUST là allowlist theo origin. Secret MUST NOT nằm trong source hay image.

Lý do: không service nào được tin service khác hay frontend; phân tách nhiệm vụ là yêu cầu nghiệp vụ.

### VI. Contract-first và common-lib
- OpenAPI MUST viết trước code; API công khai ở `/api/v1/**`.
- Mọi event MUST dùng envelope chung: eventId, eventType, version, occurredAt, traceId,
  correlationId, aggregateId, producer, payload.
- Mọi lỗi MUST dùng error envelope chung: mã lỗi, thông báo an toàn, traceId, thời điểm, chỉ rõ
  trường sai (BR-02); MUST NOT lộ stack trace.
- Envelope, logging MDC, Resilience4j, Kafka factory, cache, security converter MUST lấy từ
  common-lib, không viết lại trong từng service.

Lý do: một hợp đồng duy nhất giữ 7 service nhất quán và giảm lệch cấu hình.

### VII. Giả lập minh bạch và tất định
- Mọi tích hợp bên ngoài là giả lập và MUST ghi nhãn giả lập trong code và tài liệu.
- Công thức điểm MUST tất định: không ngẫu nhiên, không phụ thuộc đồng hồ (BR-17).
- Disbursement MUST có cơ chế ép thất bại theo cấu hình.
- Hệ thống MUST NOT tự duyệt hay tự từ chối; khung điểm chỉ để tham khảo.

Lý do: test lặp lại được và không ai nhầm giả lập với tích hợp thật.

### VIII. Kiểm thử (không thương lượng)
- Test tích hợp MUST dùng Testcontainers với PostgreSQL, Kafka, Keycloak thật; MUST NOT dùng
  embedded broker hay mock JWT decoder (T-01).
- MUST có: test hai nhánh của mỗi saga (T-02), test ranh giới schema do DB cưỡng chế (T-03),
  test đồng thời chạy song song thật (T-04), test biên khung điểm và biên đầu vào (T-05). Mỗi
  BR MUST truy vết được tới ít nhất một test.
- E2E MUST tự động hoá 17 mục nghiệm thu (mục 11 của đề): mỗi mục có ít nhất một kịch bản gắn
  tag số mục và mã BR, kèm bảng truy vết trong repo.
- E2E gồm hai tầng chạy trên hệ thống thật dựng bằng Docker Compose: API và saga (REST Assured
  + Awaitility), giao diện (Playwright, Page Object, selector `data-testid`).
- E2E MUST NOT mock backend, stub network hay bỏ qua đăng nhập Keycloak; MUST NOT dùng sleep cố
  định (polling với timeout 60 giây theo NFR-07, NFR-08); MUST NOT ghi thẳng vào database; mỗi
  kịch bản MUST tự tạo dữ liệu và khách hàng riêng.
- E2E MUST phủ tối thiểu: luồng thành công cho cả ba khung điểm, từ chối, huỷ, bù trừ khi ép
  giải ngân lỗi, lỗi vĩnh viễn vào `.DLT`, idempotency request và event, tranh chấp đồng thời,
  dừng và bật lại service, down/up giữ dữ liệu, các kiểm tra bảo mật mục 6.5, không có token
  trong localStorage, truy vết traceId qua log.
- Toàn bộ E2E MUST chạy bằng một lệnh, xuất báo cáo và lưu bằng chứng khi fail.
- Test fail MUST NOT bị skip, xoá, làm yếu hay retry để che lỗi (T-06); MUST sửa nguyên nhân
  hoặc dừng lại và báo cáo.

Lý do: tin cậy của saga, bảo mật và đồng thời chỉ chứng minh được trên hạ tầng thật.

### IX. Vận hành và khả năng quan sát
- Toàn hệ thống MUST khởi động bằng một lệnh Docker Compose, tự khởi tạo realm, topic, schema,
  Liquibase; không còn bước tay (NFR-02).
- Mọi container MUST có healthcheck; `depends_on` MUST dùng `service_healthy`, MUST NOT dùng
  sleep.
- Service MUST khởi động, dừng độc lập; dữ liệu MUST sống qua restart (NFR-01, NFR-05).
- Một traceId MUST lần được qua log của mọi service (NFR-06).

Lý do: hệ thống không tái lập được bằng một lệnh thì không nghiệm thu và không debug được.

### X. Frontend Backbase Angular
- Backbase chỉ dùng ở tầng giao diện; MUST NOT dùng gateway hay backend của Backbase.
- SPA MUST gọi thẳng `/api/v1/**` và MUST NOT gọi `/internal/**`.
- Token MUST NOT lưu trong localStorage.
- Phân quyền hiển thị theo role Keycloak; phân quyền thật luôn ở backend.
- Mọi màn hình MUST xử lý loading, empty, error và hiển thị lỗi theo error envelope.

Lý do: UI chỉ là lớp trình bày; mọi cưỡng chế thật nằm ở backend.

## Ràng buộc bổ sung

- Mọi điểm đề để mở (mục 12, và câu hỏi thiết kế ở mục 5, 7.7, 8.1, 8.2) MUST được chốt, ghi
  kèm lý do, dùng nhất quán; MUST NOT suy đoán ngầm trong code.
- Công nghệ cố định theo phần Bối cảnh; thay công nghệ cần sửa constitution theo Governance.

## Quy trình phát triển

- Thứ tự mỗi tính năng: specify, clarify, plan, tasks, implement. Plan MUST đối chiếu
  constitution trước khi tạo tasks.
- Definition of Done: hợp đồng cập nhật trước; test và E2E liên quan pass; hệ thống khởi động
  được bằng một lệnh.

## Governance

- Thứ tự ưu tiên: đề thi, constitution, spec, plan, tasks.
- Sửa constitution MUST ghi lý do và tăng version theo semver: MAJOR khi bỏ hoặc định nghĩa lại
  nguyên tắc; MINOR khi thêm nguyên tắc hoặc mở rộng đáng kể; PATCH khi làm rõ câu chữ.
- Không có ngoại lệ cho các nguyên tắc I đến V và VIII.
- Mọi plan, review và PR MUST kiểm tra tuân thủ constitution; vi phạm phải được ghi lý do hoặc
  sửa trước khi tiếp tục.

**Version**: 1.0.0 | **Ratified**: 2026-12-15 | **Last Amended**: 2026-12-15
