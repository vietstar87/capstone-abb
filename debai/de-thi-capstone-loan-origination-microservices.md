# ĐỀ THI CAPSTONE — Hệ thống Xử lý Khoản vay (Loan Origination)

**Chương trình**: Đào tạo kiến trúc Microservices — ABBank
**Hình thức**: Bài tập lớn, làm theo nhóm hoặc cá nhân
**Thời lượng đề xuất**: 2 tuần
**Ngày phát đề**: 2026-11-10

---

## 1. Bối cảnh nghiệp vụ

Ngân hàng cần một hệ thống cho khách hàng đăng ký khoản vay trực tuyến.

Khách hàng đăng nhập, nhập thông tin khoản vay và gửi hồ sơ. Hệ thống tiếp nhận, đánh giá điểm tín
dụng, đưa hồ sơ tới bộ phận phê duyệt, mô phỏng giải ngân, và thông báo kết quả cho khách hàng.

Đây là bài tập đào tạo. **Mọi tích hợp bên ngoài đều là giả lập**: không gọi core banking, không gọi
CIC hay bureau tín dụng thật, không chuyển tiền thật, không gửi SMS/email thật. Mọi thành phần giả
lập phải được ghi rõ là giả lập trong code và tài liệu, để không ai nhầm quy tắc đào tạo thành quy
tắc nghiệp vụ ngân hàng.

---

## 2. Các vai trong hệ thống

| Vai | Mô tả |
|---|---|
| **Customer** | Khách hàng đăng ký khoản vay. Chỉ thấy hồ sơ của chính mình. |
| **Approval Officer** | Nhân viên phê duyệt. Quyết định hồ sơ trong hàng chờ. |
| **Admin** | Quản trị tài khoản, quyền, và vận hành hệ thống. **Không bao giờ được quyết định hồ sơ vay.** |
| **Credit Scoring** | Thành phần tự động đánh giá tín dụng. Không phải người. |

---

## 3. Luồng nghiệp vụ

### 3.1 Đăng nhập

Chỉ khách hàng đã xác thực mới được dùng bất kỳ chức năng vay nào.

### 3.2 Gửi hồ sơ vay

Khách hàng nhập: **số tiền vay**, **thời hạn vay**, **mục đích vay**, **thu nhập hàng tháng** (tự khai).

Hệ thống kiểm tra dữ liệu, kiểm tra khách hàng, tạo hồ sơ, gán mã định danh duy nhất, đặt trạng thái
ban đầu, ghi thời điểm tạo.

### 3.3 Đánh giá tín dụng

Sau khi hồ sơ được tạo, hệ thống tự động đánh giá điểm tín dụng, **không cần hành động của ai**.
Điểm xếp hồ sơ vào một trong ba khung:

| Khung điểm | Ý nghĩa |
|---|---|
| **≥ 700** | Đủ điều kiện đề xuất phê duyệt |
| **500 – 699** | Cần xem xét thủ công |
| **< 500** | Không đủ điều kiện |

### 3.4 Phê duyệt

**Cả ba khung điểm đều vào cùng một hàng chờ.** Hệ thống **không** tự động duyệt hay tự động từ chối
bất kỳ hồ sơ nào — nhân viên xác nhận mọi kết quả. Khung điểm chỉ là thông tin tham khảo cho nhân
viên; nhân viên được ghi nhận kết quả nào cũng được, kể cả trên hồ sơ thuộc khung "không đủ điều kiện".

Nhân viên phê duyệt hoặc từ chối. Từ chối phải có lý do. Hệ thống ghi nhận người quyết định, thời
điểm, và lý do từ chối.

### 3.5 Giải ngân (giả lập)

Hồ sơ được phê duyệt sẽ chuyển sang bước giải ngân mô phỏng, **không cần hành động thêm của khách
hàng**. Giải ngân không chuyển tiền thật.

Nếu giải ngân thất bại, hệ thống phải thực hiện **hành động bù trừ** và thông báo cho khách hàng.
Quyết định phê duyệt của nhân viên **vẫn giữ nguyên hiệu lực** — lỗi chuyển tiền không hủy phê duyệt.

### 3.6 Thông báo

Khi có kết quả, hệ thống thông báo cho khách hàng. Trong phạm vi bài tập, log hoặc mock mailbox là
chấp nhận được; không gọi provider thật.

### 3.7 Khách hàng huỷ hồ sơ

Khách hàng được huỷ hồ sơ **của chính mình** khi hồ sơ **chưa tới tay nhân viên phê duyệt**. Khi hồ
sơ đã vào hàng chờ phê duyệt hoặc đã có kết quả cuối thì không huỷ được nữa.

---

## 4. Quy tắc nghiệp vụ (BẮT BUỘC)

Đây là phần được chấm nặng nhất. Mỗi quy tắc phải đúng **kể cả khi có nhiều request đồng thời, nhiều
instance của service, và sau khi restart hệ thống**.

| # | Quy tắc |
|---|---|
| **BR-01** | Mỗi hồ sơ vay có một mã định danh duy nhất. Mã này phải **không để lộ số lượng hồ sơ trong hệ thống**, và phải **sắp xếp được theo thời gian tạo**. |
| **BR-02** | Khách hàng không tạo được hồ sơ với số tiền hoặc thời hạn không hợp lệ. Thông báo lỗi phải chỉ rõ trường nào sai. |
| **BR-03** | Mỗi khách hàng **chỉ được có đúng một hồ sơ đang xử lý** tại một thời điểm. Hồ sơ đã có kết quả cuối thì không tính. Hai request gửi hồ sơ **đồng thời** của cùng một khách hàng phải cho đúng một hồ sơ được tạo. |
| **BR-04** | **Mỗi hồ sơ chỉ được ghi nhận đúng một quyết định phê duyệt cuối cùng.** Hai nhân viên bấm quyết định cùng lúc trên cùng hồ sơ: đúng một người thành công, người còn lại nhận lỗi "đã được xử lý". |
| **BR-05** | Hồ sơ đã bị từ chối **không bao giờ** được phê duyệt lại. |
| **BR-06** | Chỉ người có quyền phê duyệt mới được quyết định hồ sơ. **Quyền quản trị không bao hàm quyền phê duyệt.** |
| **BR-07** | **Không tài khoản nào được đồng thời giữ quyền phê duyệt và quyền quản trị.** Hệ thống phải từ chối việc cấp tổ hợp quyền này. Quy tắc "Admin không duyệt được hồ sơ" phải **vẫn đúng kể cả khi tổ hợp quyền bị tạo trực tiếp trong identity provider**, không qua ứng dụng. |
| **BR-08** | Khách hàng **không** xem được hồ sơ, thông báo, hay kết quả giải ngân của khách hàng khác. |
| **BR-09** | Khách hàng **không bao giờ** thấy điểm tín dụng. Khách hàng chỉ thấy trạng thái và kết quả. |
| **BR-10** | **Client gửi lại request do timeout không được tạo hồ sơ trùng.** Lần gửi lại phải trả về chính mã hồ sơ đã tạo lần đầu. Lưu ý: quy tắc này **ưu tiên cao hơn BR-03** — một lần retry không bao giờ bị hiểu thành "hồ sơ thứ hai". |
| **BR-11** | **Một event được gửi lại (redelivery) không được gây ra tác động lần hai.** Xử lý lại cùng một event phải cho đúng một kết quả: một lần đánh giá, một quyết định, một thông báo, một lần giải ngân. |
| **BR-12** | Hồ sơ đã huỷ **không bao giờ** xuất hiện trong hàng chờ phê duyệt, không được quyết định, không sinh giải ngân. |
| **BR-13** | Khi việc huỷ hồ sơ và việc đánh giá tín dụng hoàn tất **xảy ra cùng lúc**, đúng một bên thắng. Bên thua phải bị từ chối tường minh, **không được âm thầm bỏ qua**. |
| **BR-14** | Khi xử lý lỗi tạm thời, hệ thống phải retry **có hạn mức**. Hết hạn mức thì hồ sơ phải vào một trạng thái thất bại **tường minh**, khách hàng được thông báo, và hồ sơ đó đóng lại — khách hàng gửi hồ sơ mới. **Không hồ sơ nào được treo vô thời hạn.** |
| **BR-15** | Mỗi hồ sơ được phê duyệt có **tối đa một** lần giải ngân. Hồ sơ không được phê duyệt thì không có giải ngân. |
| **BR-16** | Hành động bù trừ phải **idempotent**: thực hiện hai lần để lại đúng một bản ghi bù trừ và đúng một thông báo. |
| **BR-17** | Điểm tín dụng chỉ mang tính giả lập. Công thức phải **tất định** (deterministic): cùng đầu vào luôn cho cùng điểm. Không dùng số ngẫu nhiên, không phụ thuộc đồng hồ hệ thống. |

### Giới hạn dữ liệu đầu vào

| Trường | Giới hạn |
|---|---|
| Số tiền vay | 10.000.000 – 2.000.000.000 VND, số nguyên |
| Thời hạn vay | 6 – 60 tháng, số nguyên |
| Mục đích vay | 10 – 500 ký tự |
| Thu nhập hàng tháng | 5.000.000 – 500.000.000 VND, số nguyên |
| Tiền tệ | Chỉ VND |

---

## 5. Trạng thái hồ sơ vay

Các trạng thái phải có:

| Trạng thái | Ý nghĩa |
|---|---|
| `PENDING` | Đã tiếp nhận hồ sơ, chưa đánh giá |
| `SCORING` | Đang đánh giá tín dụng |
| `WAITING_APPROVAL` | Đã đánh giá, chờ nhân viên quyết định |
| `APPROVED` | Nhân viên đã phê duyệt. Trạng thái cuối |
| `REJECTED` | Nhân viên đã từ chối. Trạng thái cuối |
| `CANCELLED` | Khách hàng đã huỷ. Trạng thái cuối |
| `FAILED` | Xử lý thất bại sau khi hết hạn mức retry. Trạng thái cuối |

**Yêu cầu**: bạn phải tự định nghĩa **tập chuyển trạng thái hợp lệ** và cơ chế **từ chối mọi chuyển
trạng thái ngoài tập đó**. Hãy chú ý: kết quả giải ngân có nên là một trạng thái của hồ sơ vay hay
không? Tự quyết định và bảo vệ lựa chọn của mình bằng BR-04, BR-15 và mục 3.5.

---

## 6. Kiến trúc BẮT BUỘC

Phần này là ràng buộc cố định. Đổi kiến trúc không được tính điểm.

### 6.0 Sơ đồ tổng thể

Mỗi service sở hữu **đúng một bounded context** và **đúng một schema**. Không mũi tên nào trong sơ
đồ này đi trực tiếp từ một service sang schema của service khác — nếu thiết kế của bạn có, bài làm
sai ở mục 6.2.

```
                         ┌──────────────────────────────┐
                         │   Angular SPA  (cổng 4200)   │
                         │  Customer Portal │ Admin     │
                         └───────┬──────────────┬───────┘
                 OIDC Auth Code  │              │  gọi THẲNG /api/v1/**
                 + PKCE          │              │  (KHÔNG có gateway)
                         ┌───────▼───────┐      │
                         │   Keycloak    │◄─────┘  mọi service tự xác thực JWT
                         │  (IdP duy nhất)│         issuer · chữ ký · hạn · audience
                         └───────────────┘
  ───────────────────────────────────────────────────────────────────────────────
     /api/v1/**  (token người dùng)        /internal/**  (token SERVICE + audience)
  ───────────────────────────────────────────────────────────────────────────────

   Customer      Loan         Credit Scoring   Approval    Disbursement  Notification   Admin
      │           │                │              │             │            │           │
      └───────────┴────────────────┴──────────────┴─────────────┴────────────┴───────────┘
                   mỗi service → schema RIÊNG trên MỘT PostgreSQL
            customer_svc · loan_svc · scoring_svc · approval_svc ·
            disbursement_svc · notification_svc · admin_svc
                   (role riêng, chỉ quyền trên schema của mình)

  ── Choreography saga trên Kafka (KRaft) · KHÔNG orchestrator ──────────────────

   Loan ──loan-applications──►  Credit Scoring ──scoring-results──►  Approval
                                                          │                │
                                                          ▼                ▼
                                                        Loan      approval-decisions
                                                                           │
                                             ┌─────────────────────────────┼──────────────┐
                                             ▼                             ▼              ▼
                                      Disbursement                 Notification         Loan
                                             │
                                      disbursements ──► Loan · Notification · Admin

   Admin tiêu thụ CẢ BỐN topic (xem mục 7.7)
   Mỗi topic có một `.DLT` đi kèm · message key LUÔN là mã hồ sơ

  ── Hạ tầng (Docker Compose, một lệnh) ────────────────────────────────────────
     PostgreSQL · Kafka (KRaft) · Redis (chỉ cache-aside) · Keycloak
     mọi container có healthcheck · depends_on dùng service_healthy
```

### 6.1 Bảy service Spring Boot

| Service | Cổng đề xuất | Schema |
|---|---|---|
| Customer | 8081 | `customer_svc` |
| Loan | 8082 | `loan_svc` |
| Credit Scoring | 8083 | `scoring_svc` |
| Approval | 8084 | `approval_svc` |
| Disbursement | 8085 | `disbursement_svc` |
| Notification | 8086 | `notification_svc` |
| Admin | 8087 | `admin_svc` |

Cổng là gợi ý; schema là bắt buộc.

### 6.2 Dữ liệu

- **Một** database PostgreSQL, mô hình **schema-per-service**.
- Service **không được** đọc hoặc ghi schema của service khác, **kể cả qua JOIN hay view**.
- Mọi thay đổi schema phải qua **Liquibase changelog có version**. Không sửa DB bằng tay.
- **Redis chỉ dùng làm cache-aside.** Dữ liệu phục vụ BR-10 và BR-11 phải **bền vững** và phải
  **commit cùng transaction với dữ liệu nghiệp vụ mà nó bảo vệ**.

### 6.3 Giao tiếp

- Luồng nghiệp vụ liên service phải là **choreography saga trên Apache Kafka (KRaft)**.
  **Không có orchestrator trung tâm.**
- Bốn topic chuẩn, **không được thêm topic thứ năm**:
  `loan-applications`, `scoring-results`, `approval-decisions`, `disbursements`
- Mỗi topic phải có topic **`.DLT`** tương ứng.
- Mỗi bước saga phải có **hành động bù trừ** được định nghĩa cho trường hợp bước sau thất bại.
- Gọi REST đồng bộ giữa các service chỉ được qua `/internal/**` và phải **hạn chế tối đa**. Mỗi lần
  dùng phải giải thích được vì sao không thể làm bất đồng bộ.

### 6.4 Độ tin cậy

- Producer: `acks=all`, bật idempotence, và publish qua **Transactional Outbox** — ghi dữ liệu nghiệp
  vụ và bản ghi outbox trong **cùng một transaction**.
- Consumer: **tắt auto-commit**, commit offset thủ công **sau khi** xử lý thành công, và chống trùng
  bằng **Inbox table** dedup theo id của event.
- Lỗi xử lý: retry có backoff giới hạn, hết retry thì đẩy vào `.DLT`. **Không được nuốt lỗi.**
- Mọi service phải hỗ trợ **graceful shutdown**: dừng nhận message, hoàn tất message đang xử lý,
  commit offset, rồi mới tắt.

### 6.5 Bảo mật

- **Keycloak** là identity provider duy nhất.
- Angular SPA đăng nhập bằng **OIDC Authorization Code + PKCE**.
- Mọi backend service là **OAuth2 Resource Server**, xác thực JWT: issuer, chữ ký, hạn dùng,
  **audience**.
- Gọi service-to-service dùng **client_credentials**, token mang role `SERVICE` và **audience đúng
  service đích**. Token của một service không được dùng được trên service khác.
- `/internal/**` chỉ chấp nhận token S2S. **Token của người dùng và của frontend phải bị từ chối.**
- **Không có API gateway.** Frontend gọi thẳng `/api/v1/**` của từng service. CORS dùng **allowlist
  theo origin**, không wildcard.
- Secret **không nằm** trong source code hay image.

### 6.6 Thư viện dùng chung (`common-lib`)

Các mối quan tâm cắt ngang **phải** lấy từ `common-lib`, **không được viết lại trong từng service**:

error envelope chuẩn có traceId · **event envelope** chuẩn · logging có MDC (traceId, userId,
eventId) · Resilience4j (circuit breaker, retry, timeout) · Kafka producer/consumer factory · cấu
hình cache · security converter map role từ JWT.

### 6.7 API

- API công khai có version trong path: `/api/v1/**`.
- Mọi lỗi trả về theo **error envelope chung**, có `traceId`, và **không lộ stack trace**.
- Mỗi API phải có đặc tả **OpenAPI**, viết **trước** khi viết code phục vụ nó.
- Mỗi event phải có **schema rõ ràng**, mang `eventId`, `correlationId`/`traceId`, và `version`.

### 6.8 Frontend

Angular SPA gồm **hai khu vực**: Customer Portal và Admin Portal, phân quyền theo role Keycloak.
Frontend **không được** gọi `/internal/**`. Token **không được** lưu trong `localStorage`.

### 6.9 Vận hành

- Toàn bộ hệ thống chạy **100% bằng Docker Compose** với **một lệnh duy nhất**.
- Mọi container phải có **healthcheck**. `depends_on` phải dùng `condition: service_healthy`,
  **không dùng `sleep`**.
- Khởi tạo phải **tự động**: import realm Keycloak, tạo topic Kafka và `.DLT`, tạo schema PostgreSQL,
  chạy Liquibase. **Không còn bước thao tác tay nào** giữa lệnh khởi động và luồng chạy được.
- Dữ liệu phải **sống qua restart** container.

---

## 7. Đặc tả từng service

Với mỗi service, đề cho **ranh giới** và **trách nhiệm**. Chi tiết bảng, cột, index, API payload là
phần bạn thiết kế.

### 7.1 Customer Service

| | |
|---|---|
| **Bounded context** | Danh tính và thông tin khách hàng |
| **Sở hữu** | Hồ sơ khách hàng: liên kết tới danh tính Keycloak, họ tên, email, điện thoại, trạng thái hoạt động |
| **API công khai** | Khách hàng xem thông tin cá nhân của mình |
| **API nội bộ** | Trả lời service khác: khách hàng này có tồn tại và có được phép gửi hồ sơ không |
| **Event phát** | — |
| **Event tiêu thụ** | — |
| **Lưu ý** | Khách hàng bị vô hiệu hoá phải bị từ chối ngay tại bước gửi hồ sơ |

### 7.2 Loan Service

| | |
|---|---|
| **Bounded context** | Hồ sơ vay và vòng đời trạng thái của nó |
| **Sở hữu** | Hồ sơ vay, lịch sử chuyển trạng thái |
| **API công khai** | Gửi hồ sơ · xem danh sách hồ sơ của mình · xem chi tiết và trạng thái · huỷ hồ sơ |
| **API nội bộ** | Trả bản ghi hồ sơ cho service khác |
| **Event phát** | Hồ sơ mới được gửi · hồ sơ bị huỷ |
| **Event tiêu thụ** | Kết quả đánh giá tín dụng · quyết định phê duyệt · kết quả giải ngân |
| **Lưu ý** | Đây là service duy nhất được chuyển trạng thái hồ sơ. BR-01, BR-02, BR-03, BR-10, BR-12, BR-13 đều hội tụ ở đây |

### 7.3 Credit Scoring Service

| | |
|---|---|
| **Bounded context** | Đánh giá tín dụng (giả lập) |
| **Sở hữu** | Bản ghi đánh giá: điểm, khung điểm, thời điểm đánh giá, version của bộ quy tắc |
| **API công khai** | **Không có.** BR-09 không cho khách hàng thấy điểm, và BR theo mục 3.3 làm việc đánh giá tự động |
| **API nội bộ** | Trả bản ghi đánh giá · trả bộ quy tắc đang dùng (phục vụ tài liệu và test) |
| **Event phát** | Kết quả đánh giá · đánh giá thất bại vĩnh viễn |
| **Event tiêu thụ** | Hồ sơ mới được gửi |
| **Lưu ý** | Bản ghi đánh giá là **bất biến**: không update, không delete. Công thức phải tất định (BR-17) và phải ghi rõ trong code là giả lập |

### 7.4 Approval Service

| | |
|---|---|
| **Bounded context** | Hàng chờ phê duyệt và quyết định cuối cùng |
| **Sở hữu** | Hàng chờ · quyết định phê duyệt (người quyết định, thời điểm, lý do từ chối) |
| **API công khai** | Nhân viên xem hàng chờ · nhân viên phê duyệt hoặc từ chối |
| **API nội bộ** | Trả quyết định cho service khác |
| **Event phát** | Hồ sơ vào hàng chờ · hồ sơ được duyệt · hồ sơ bị từ chối |
| **Event tiêu thụ** | Kết quả đánh giá tín dụng |
| **Lưu ý** | BR-04, BR-05, BR-06, BR-07 hội tụ ở đây. Cả ba khung điểm vào cùng hàng chờ (mục 3.4) |

### 7.5 Disbursement Service

| | |
|---|---|
| **Bounded context** | Giải ngân (giả lập) |
| **Sở hữu** | Bản ghi giải ngân với vòng đời riêng của nó |
| **API công khai** | Khách hàng xem kết quả giải ngân hồ sơ của mình |
| **API nội bộ** | Trả bản ghi giải ngân · thực hiện bù trừ |
| **Event phát** | Giải ngân thành công · giải ngân thất bại · đã bù trừ |
| **Event tiêu thụ** | Quyết định phê duyệt (chỉ phản ứng với kết quả "đã duyệt") |
| **Lưu ý** | Phải có cơ chế **ép thất bại tất định** (ví dụ theo cấu hình) để nhánh bù trừ test được theo yêu cầu, không phải chờ lỗi thật xảy ra. BR-15, BR-16 ở đây |

### 7.6 Notification Service

| | |
|---|---|
| **Bounded context** | Thông báo tới khách hàng |
| **Sở hữu** | Bản ghi thông báo: người nhận, hồ sơ, loại thông báo, nội dung, thời điểm |
| **API công khai** | Khách hàng xem thông báo của mình |
| **API nội bộ** | Trả danh sách thông báo của một hồ sơ (phục vụ kiểm chứng BR-11) |
| **Event phát** | — |
| **Event tiêu thụ** | Quyết định phê duyệt · kết quả giải ngân · đánh giá thất bại vĩnh viễn |
| **Lưu ý** | Kênh gửi là log hoặc mock, có nhãn giả lập. Quyết định phê duyệt vẫn phải đứng vững khi service này đang chết, và thông báo phải được gửi khi nó sống lại |

### 7.7 Admin Service

| | |
|---|---|
| **Bounded context** | Quản trị danh tính và vận hành hệ thống |
| **Sở hữu** | Read model tổng hợp hồ sơ toàn hệ thống · log thay đổi quyền · log replay event lỗi |
| **API công khai** | Tạo/vô hiệu tài khoản · cấp và thu hồi quyền · xem toàn bộ hồ sơ của mọi khách hàng · xem event lỗi vĩnh viễn · yêu cầu replay event lỗi |
| **API nội bộ** | — |
| **Event phát** | — |
| **Event tiêu thụ** | Cả bốn topic nghiệp vụ |
| **Lưu ý** | **Thử thách thiết kế**: mục 6.2 cấm đọc schema của service khác, mục 6.5 cấm làm gateway. Vậy read model tổng hợp xây bằng cách nào? Nó phải **đọc được khi một service khác đang chết**. Ngoài ra: replay một event **không được** làm sống lại hồ sơ đã ở trạng thái `FAILED` |

---

## 8. Hợp đồng tích hợp

Đây là ranh giới giữa các service nên đề cố định phần khung. Payload cụ thể do bạn thiết kế.

### 8.1 Event envelope

Mọi message trên Kafka phải bọc trong một envelope chung, chứa tối thiểu:

| Trường | Ý nghĩa |
|---|---|
| `eventId` | Duy nhất cho mỗi event. Là khoá để dedup theo BR-11 — một lần redelivery mang lại chính giá trị này |
| `eventType` | Loại event |
| `version` | Phiên bản hợp đồng của event |
| `occurredAt` | Thời điểm event xảy ra |
| `traceId` | Để lần theo một giao dịch xuyên các service |
| `correlationId` | Không đổi trong toàn bộ saga của một hồ sơ |
| `aggregateId` | Mã hồ sơ. **Cũng là Kafka message key** |
| `producer` | Service phát event |
| `payload` | Nội dung riêng của từng loại event |

**Yêu cầu**: envelope này là mối quan tâm cắt ngang (mục 6.6) — bốn service phát event và bốn service
tiêu thụ. Nếu mỗi service tự định nghĩa một envelope riêng, bài làm bị trừ điểm.

**Message key luôn là mã hồ sơ.** Hãy tự giải thích: điều này bảo đảm tính chất gì cho vòng đời trạng
thái, và tại sao thiếu nó thì BR-04 và BR-13 có thể sai?

### 8.2 Topic và hướng đi của event

| Topic | Producer | Consumer |
|---|---|---|
| `loan-applications` | Loan | Credit Scoring, Admin |
| `scoring-results` | Credit Scoring | Loan, Approval, Admin |
| `approval-decisions` | Approval | Loan, Notification, Disbursement, Admin |
| `disbursements` | Disbursement | Loan, Notification, Admin |

Cộng bốn topic `.DLT` tương ứng.

**Lưu ý thiết kế**: việc khách hàng huỷ hồ sơ cần được Admin biết để read model không hiển thị sai
mãi mãi. Nhưng mục 6.3 **cấm thêm topic thứ năm**, và mục 6.5 cấm Admin gọi fan-out đồng bộ. Giải
quyết thế nào?

### 8.3 Error envelope

Mọi response lỗi của mọi service dùng một dạng thân chung, tối thiểu: mã lỗi máy đọc được, thông báo
an toàn để hiển thị cho người dùng, `traceId`, thời điểm. Lỗi validate phải chỉ rõ trường nào sai
(BR-02). **Không bao giờ chứa stack trace.**

---

## 9. Yêu cầu phi chức năng

| # | Yêu cầu |
|---|---|
| **NFR-01** | Mỗi service khởi động, dừng, restart độc lập được, không làm sập service khác |
| **NFR-02** | Toàn hệ thống khởi động bằng một lệnh duy nhất, không có bước thao tác tay nào theo sau |
| **NFR-03** | Mọi service và mọi thành phần hạ tầng có health signal báo đã sẵn sàng phục vụ hay chưa |
| **NFR-04** | Lỗi tạm thời được retry; message không xử lý được sau khi hết retry phải được **giữ lại để kiểm tra**, không bị bỏ và không bị retry vô hạn |
| **NFR-05** | Dữ liệu sống qua restart và recreate container |
| **NFR-06** | Có thể lần theo **một hồ sơ** từ đầu đến cuối qua log của tất cả các service tham gia |
| **NFR-07** | Hồ sơ hợp lệ (không bị huỷ) đạt trạng thái chờ quyết định trong vòng 1 phút kể từ lúc gửi, không cần can thiệp tay |
| **NFR-08** | Khách hàng thấy kết quả trong vòng 1 phút kể từ lúc nhân viên quyết định |

---

## 10. Kiểm thử bắt buộc

| # | Yêu cầu |
|---|---|
| **T-01** | Test tích hợp phải dùng **Testcontainers** với PostgreSQL, Kafka và Keycloak thật. **Không dùng embedded broker, không mock JWT decoder.** |
| **T-02** | Mỗi luồng saga phải có test end-to-end cho **cả nhánh thành công và nhánh bù trừ/DLT**. |
| **T-03** | Phải có test chứng minh ranh giới dữ liệu ở mục 6.2 là **do database cưỡng chế**, không phải do quy ước code. |
| **T-04** | Phải có test cho mọi quy tắc nghiệp vụ ở mục 4 có chữ "**đồng thời**" — test phải thực sự chạy song song, không giả lập tuần tự. |
| **T-05** | Phải có test ở **biên** của ba khung điểm (mục 3.3) và ở **biên** của mọi giới hạn đầu vào (mục 4). |
| **T-06** | Test đang fail **không được** skip, xoá, làm yếu, hay nhồi dữ liệu giả để build xanh. |

---

## 11. Nghiệm thu

Bài làm được coi là chạy đúng khi tất cả các mục sau đều quan sát được trên hệ thống đang chạy:

1. Khởi động toàn hệ thống bằng một lệnh, mọi container healthy, không thao tác tay.
2. Khách hàng đăng nhập được qua Keycloak.
3. Khách hàng gửi được hồ sơ hợp lệ và nhận mã hồ sơ ngay.
4. Hồ sơ tự động được đánh giá và vào hàng chờ trong vòng 1 phút, **không phân biệt khung điểm**.
5. Hồ sơ thuộc khung "không đủ điều kiện" vẫn có mặt trong hàng chờ và nhân viên quyết định được.
6. Nhân viên phê duyệt hoặc từ chối được; hệ thống ghi đúng người, thời điểm, lý do.
7. Khách hàng thấy kết quả trong vòng 1 phút và nhận được thông báo.
8. Giải ngân mô phỏng chạy; khi ép thất bại thì có bù trừ, có thông báo, và hồ sơ **vẫn** ở trạng thái đã duyệt.
9. Khách hàng huỷ được hồ sơ ở giai đoạn cho phép, và bị từ chối khi đã quá giai đoạn đó.
10. Gửi lại request y hệt chỉ cho một hồ sơ; gửi lại event y hệt chỉ cho một tác động.
11. Hai request đồng thời không phá được BR-03 và BR-04.
12. Dừng một service bất kỳ: không hồ sơ nào bị mất, và tất cả hoàn tất khi service đó sống lại.
13. Ép lỗi vĩnh viễn: hồ sơ vào trạng thái thất bại đúng một lần, khách hàng được thông báo đúng một lần, bản ghi lỗi nằm trong `.DLT` và Admin xem được.
14. `down` rồi `up` lại (không xoá volume): mọi hồ sơ, đánh giá, quyết định, thông báo còn nguyên.
15. Lấy một `traceId` từ response và lần được một giao dịch qua log của mọi service tham gia.
16. Mọi kiểm tra bảo mật ở mục 6.5 đều đúng, gồm: token người dùng bị chặn ở `/internal/**`, token S2S sai audience bị chặn, khách hàng không đọc được hồ sơ của khách khác, Admin không duyệt được hồ sơ, không cấp được tổ hợp quyền vi phạm BR-07, và không có token nào trong `localStorage`.
17. Một service dùng credential của mình **không** truy vấn được schema của service khác.

---

## 12. Những chỗ đề để mở — bạn phải tự chốt

Đề cố ý không trả lời những câu sau. Hãy tự chốt và **ghi lại quyết định kèm lý do** trong đặc tả
của bạn. Chốt thế nào cũng được, miễn nhất quán và bảo vệ được.

1. Công thức điểm tín dụng giả lập. Đầu vào nào, trọng số thế nào? (ràng buộc: BR-17 và T-05)
2. Hạn mức retry là bao nhiêu lần, backoff ra sao?
3. Định dạng mã hồ sơ cụ thể. (ràng buộc: BR-01)
4. Khách hàng có được sửa hồ sơ đã gửi không, hay phải huỷ rồi gửi lại?
5. Nhân viên có được chỉ định hồ sơ cho nhau, hay mọi nhân viên thấy chung một hàng chờ?
6. Thông báo có cần xác nhận đã đọc không?
7. Hồ sơ và thông báo lưu bao lâu?
8. Giao diện dùng tiếng Việt hay tiếng Anh, và mức độ hỗ trợ accessibility đến đâu?
