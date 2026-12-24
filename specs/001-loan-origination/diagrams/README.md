# Sơ đồ Mermaid: Loan Origination

Nguồn: `plan.md`, `research.md`, `data-model.md`, `contracts/events.md`. Sơ đồ kiến trúc tổng thể nằm ở `architecture.svg` / `architecture.png` cùng thư mục.

Chọn loại sơ đồ theo nội dung: vòng đời trạng thái dùng `stateDiagram-v2`; luồng chính giữa nhiều bên theo thời gian dùng `sequenceDiagram`; luồng sự kiện và đường lỗi giữa service và topic dùng `flowchart`; dữ liệu theo schema dùng `erDiagram`.

## 1. Máy trạng thái hồ sơ (Loan)

Chỉ Loan Service chuyển trạng thái. Bảng luật `loan_transition_rule` trong DB là định nghĩa duy nhất; trigger từ chối mọi cặp ngoài bảng.

```mermaid
stateDiagram-v2
    direction LR
    [*] --> PENDING: gửi hồ sơ hợp lệ
    PENDING --> SCORING: relay phát LoanSubmitted
    PENDING --> CANCELLED: khách hàng huỷ
    PENDING --> FAILED: ScoringFailed hoặc lỗi xử lý ở Loan
    SCORING --> WAITING_APPROVAL: ScoringCompleted
    SCORING --> CANCELLED: khách hàng huỷ
    SCORING --> FAILED: ScoringFailed hoặc ApprovalEnqueueFailed
    WAITING_APPROVAL --> APPROVED: ApprovalApproved
    WAITING_APPROVAL --> REJECTED: ApprovalRejected
    WAITING_APPROVAL --> FAILED: ApprovalEnqueueFailed khi chưa có quyết định
    APPROVED --> [*]
    REJECTED --> [*]
    CANCELLED --> [*]
    FAILED --> [*]

    note right of WAITING_APPROVAL
        Không huỷ được từ trạng thái này
        Giải ngân thất bại không đổi APPROVED
    end note
```

## 2. Luồng chính: gửi hồ sơ, chấm điểm, duyệt, giải ngân, thông báo

Nhánh giải ngân thất bại ép bằng cấu hình: `amount % 1000 == 666`. Mọi bước chấm điểm, giải ngân, thông báo là giả lập.

```mermaid
sequenceDiagram
    autonumber
    actor C as Khách hàng (SPA)
    participant L as Loan
    participant CU as Customer
    participant K as Kafka
    participant S as Credit Scoring
    participant A as Approval
    actor O as Nhân viên (SPA)
    participant D as Disbursement
    participant N as Notification

    C->>L: POST /api/v1/loans (Idempotency-Key)
    L->>L: tra khoá chống trùng
    L->>CU: GET /internal/customers/sub/eligibility
    CU-->>L: active
    L->>L: một giao dịch: khoá, hồ sơ PENDING, outbox
    L-->>C: 201 loanId
    L-)K: LoanSubmitted (loan-applications), PENDING sang SCORING
    K-)S: LoanSubmitted
    S-)K: ScoringCompleted (scoring-results)
    K-)L: SCORING sang WAITING_APPROVAL
    K-)A: ghi hàng chờ QUEUED

    O->>A: GET /api/v1/approvals/queue
    A->>L: POST /internal/loans/status
    L-->>A: WAITING_APPROVAL
    A-->>O: hàng chờ (điểm, khung điểm)
    O->>A: POST decision (APPROVED)
    A->>L: kiểm lại trạng thái, vai trò, tự duyệt
    A-)K: ApprovalApproved (approval-decisions)
    K-)L: WAITING_APPROVAL sang APPROVED
    K-)N: thông báo APPROVED
    K-)D: bắt đầu giải ngân (sim)

    alt giải ngân thành công
        D-)K: DisbursementSucceeded (disbursements)
        K-)N: thông báo DISBURSED
    else thất bại ép buộc
        D-)K: DisbursementFailed và DisbursementCompensated
        K-)N: thông báo DISBURSEMENT_COMPENSATED
        Note over L: hồ sơ vẫn APPROVED
    end
    K-)L: ghi chú timeline giải ngân
```

## 3. Luồng sự kiện, đường lỗi và `.DLT`

Loan là nguồn duy nhất của `FAILED`. `ScoringFailed` và `ApprovalEnqueueFailed` chỉ là tín hiệu cho Loan; Loan phát `LoanFailed` khi thắng chuyển trạng thái. Notification nghe thêm `loan-applications` chỉ để nhận `LoanFailed` (ngoại lệ D-2).

```mermaid
flowchart LR
    subgraph SV[Service]
        LOAN[Loan]
        SCO[Credit Scoring]
        APP[Approval]
        DIS[Disbursement]
        NOT[Notification]
        ADM[Admin]
    end

    subgraph TP[Topic Kafka, key = mã hồ sơ]
        T1[(loan-applications)]
        T2[(scoring-results)]
        T3[(approval-decisions)]
        T4[(disbursements)]
    end

    subgraph DL[Dead letter đặt theo topic nguồn]
        D1[(loan-applications.DLT)]
        D2[(scoring-results.DLT)]
        D3[(approval-decisions.DLT)]
        D4[(disbursements.DLT)]
    end

    LOAN -->|LoanSubmitted LoanCancelled LoanFailed| T1
    T1 -->|LoanSubmitted| SCO
    T1 -->|read model| ADM
    T1 -.->|chỉ LoanFailed, D-2| NOT

    SCO -->|ScoringCompleted ScoringFailed| T2
    T2 -->|nhận kết quả hoặc tín hiệu lỗi| LOAN
    T2 -->|ScoringCompleted| APP
    T2 -->|read model| ADM

    APP -->|ApprovalQueued Approved Rejected EnqueueFailed| T3
    T3 -->|chuyển trạng thái| LOAN
    T3 -->|Approved| DIS
    T3 -->|Approved Rejected| NOT
    T3 -->|read model| ADM

    DIS -->|Succeeded Failed Compensated| T4
    T4 -->|ghi chú timeline| LOAN
    T4 -->|Succeeded Compensated| NOT
    T4 -->|read model| ADM

    T1 -. hết hạn mức retry .-> D1
    T2 -. hết hạn mức retry .-> D2
    T3 -. hết hạn mức retry .-> D3
    T4 -. hết hạn mức retry .-> D4
    D1 --> ADM
    D2 --> ADM
    D3 --> ADM
    D4 --> ADM
    ADM -->|replay giữ eventId, x-replay| T1
```

Quy tắc xử lý của mọi consumer: một giao dịch DB gồm inbox, thay đổi nghiệp vụ, outbox; commit offset thủ công sau khi commit DB. Khi hết hạn mức retry, recoverer nguyên tử ghi inbox `DEAD_LETTERED`, event thất bại và bản sao sang `.DLT` trong một giao dịch.

## 4. Dữ liệu theo schema (ER)

Đường liền là quan hệ trong cùng schema (có khoá ngoại). Đường chấm là tham chiếu logic giữa các schema bằng giá trị: không có khoá ngoại, không JOIN, không view xuyên schema.

```mermaid
erDiagram
    CUSTOMER {
        uuid id PK "bằng sub của Keycloak, schema customer_svc"
        string full_name
        string email
        boolean active "đồng bộ từ enabled của Keycloak"
    }

    LOAN {
        uuid id PK "UUIDv7, schema loan_svc"
        uuid customer_id
        bigint amount
        int term_months
        string purpose
        bigint declared_monthly_income
        string currency
        string status
    }
    LOAN_STATUS_HISTORY {
        bigint id PK
        uuid loan_id FK
        string from_status
        string to_status
        string cause
    }
    IDEMPOTENCY_KEY {
        uuid customer_id PK
        string key PK
        string request_hash
        uuid loan_id FK "DEFERRABLE INITIALLY DEFERRED"
    }
    LOAN_EVENT_REJECTION {
        bigint id PK
        uuid loan_id FK
        uuid event_id
        string reason
    }
    LOAN_TRANSITION_RULE {
        string from_status PK
        string to_status PK
    }

    CREDIT_ASSESSMENT {
        uuid id PK "bất biến, schema scoring_svc"
        uuid loan_id UK
        int score
        string band
        int ruleset_version
    }
    SCORING_FAILURE {
        uuid loan_id PK
        string reason
    }

    APPROVAL_QUEUE_ENTRY {
        uuid loan_id PK "schema approval_svc"
        uuid customer_id
        int score
        string band
        string state
    }
    APPROVAL_DECISION {
        uuid loan_id PK
        string outcome
        uuid decided_by
        string reject_reason_code
        string internal_note
    }

    DISBURSEMENT {
        uuid id PK "schema disbursement_svc"
        uuid loan_id UK
        bigint amount
        string status
        boolean simulated
    }
    DISBURSEMENT_COMPENSATION {
        uuid loan_id PK
        timestamp compensated_at
    }

    NOTIFICATION {
        uuid id PK "schema notification_svc"
        uuid customer_id
        uuid loan_id
        string type
        timestamp read_at
    }

    LOAN_OVERVIEW {
        uuid loan_id PK "read model, schema admin_svc"
        uuid customer_id
        string status
        int score
        string failure_claim
    }
    FAILED_EVENT {
        bigint id PK
        string topic
        int partition
        bigint kafka_offset
        uuid loan_id
        string consumer_group
    }
    PERMISSION_CHANGE_LOG {
        bigint id PK
        string actor
        string target_subject
        string action
        string result
    }
    REPLAY_LOG {
        bigint id PK
        bigint failed_event_id
        string result
    }

    LOAN ||--o{ LOAN_STATUS_HISTORY : "co lich su"
    LOAN ||--o{ LOAN_EVENT_REJECTION : "ghi tu choi"
    LOAN ||--|| IDEMPOTENCY_KEY : "tao boi khoa"
    APPROVAL_QUEUE_ENTRY ||--o| APPROVAL_DECISION : "co quyet dinh"
    DISBURSEMENT ||--o| DISBURSEMENT_COMPENSATION : "co bu tru"
    FAILED_EVENT ||--o{ REPLAY_LOG : "duoc replay"

    CUSTOMER ||..o{ LOAN : "tham chieu bang gia tri"
    LOAN ||..o| CREDIT_ASSESSMENT : "tham chieu bang gia tri"
    LOAN ||..o| SCORING_FAILURE : "tham chieu bang gia tri"
    LOAN ||..o| APPROVAL_QUEUE_ENTRY : "tham chieu bang gia tri"
    LOAN ||..o| DISBURSEMENT : "tham chieu bang gia tri"
    LOAN ||..o{ NOTIFICATION : "tham chieu bang gia tri"
    LOAN ||..o| LOAN_OVERVIEW : "dung tu event"
```

Bảng dùng chung mọi service có Kafka (không vẽ để tránh rối): `outbox_event(seq, event_id, aggregate_id, topic, event_type, payload, sent_at)` và `inbox_event(event_id, consumer, outcome)` với khoá chính `(event_id, consumer)`. `loan_transition_rule` là nguồn định nghĩa duy nhất của tập chuyển trạng thái và được seed bằng Liquibase.
