# Đề bài: Admin Service

**Port đề xuất**: 8087 · **Schema**: `admin_svc`

> Phần kiến trúc bắt buộc (schema-per-service, Keycloak, Kafka choreography, Outbox/Inbox,
> `common-lib`, Docker Compose) áp dụng như mô tả ở mục 6 của
> [đề thi gốc](../de-thi-capstone-loan-origination-microservices.md). Không lặp lại ở đây.

## 1. Bounded context

Quản trị danh tính (tài khoản, quyền) và vận hành hệ thống (xem lỗi vĩnh viễn, replay). Admin
**không bao giờ** là một phần của luồng quyết định hồ sơ vay.

## 2. Dữ liệu sở hữu

- Read model tổng hợp hồ sơ toàn hệ thống (xây từ event, không đọc schema của service khác).
- Log thay đổi quyền (ai cấp/thu quyền gì, cho ai, khi nào).
- Log replay event lỗi (ai yêu cầu replay event nào trong DLT, khi nào, kết quả).

## 3. API công khai (`/api/v1/**`, cần token người dùng, role ADMIN)

- Tạo tài khoản mới, vô hiệu hoá tài khoản.
- Cấp quyền và thu hồi quyền.
- Xem toàn bộ hồ sơ của mọi khách hàng (qua read model của chính Admin Service, không gọi sang
  Loan Service).
- Xem event lỗi vĩnh viễn (nội dung các message đang nằm trong `.DLT`).
- Yêu cầu replay một event lỗi.

## 4. API nội bộ

Không có — Admin Service không bị gọi nội bộ bởi service khác trong phạm vi đề này.

## 5. Event

- **Phát**: không có.
- **Tiêu thụ**: **cả bốn topic nghiệp vụ** — `loan-applications`, `scoring-results`,
  `approval-decisions`, `disbursements`. Đây là service duy nhất tiêu thụ toàn bộ bốn topic.

## 6. Quy tắc nghiệp vụ hội tụ ở đây

| BR | Nội dung |
|---|---|
| **BR-06** | Quyền quản trị không bao hàm quyền phê duyệt — Admin Service không được có API nào cho phép một token ADMIN quyết định hồ sơ. |
| **BR-07** | Không tài khoản nào được đồng thời giữ quyền phê duyệt và quyền quản trị. **Tại thời điểm cấp quyền**, Admin Service phải từ chối việc cấp tổ hợp quyền này (lớp chặn đầu tiên trong hai lớp — lớp thứ hai nằm ở Approval Service, xem [đề bài Approval](de-bai-approval-service.md) mục 9). |
| **BR-14** | Khi tiêu thụ bốn topic, lỗi tạm thời phải retry có hạn mức rồi vào DLT — không khác biệt so với service khác. |

## 7. Thử thách thiết kế bắt buộc — đọc kỹ

Đây là service có **thử thách thiết kế khó nhất** trong toàn đề:

> Mục 6.2 cấm đọc schema của service khác. Mục 6.5 cấm Admin Service làm gateway (không có lệnh gọi
> đồng bộ fan-out tới các service khác để "lấy dữ liệu mới nhất" mỗi lần có người xem read model).
> **Vậy read model tổng hợp xây bằng cách nào?**

Gợi ý hướng suy nghĩ (không phải câu trả lời): read model chỉ có thể được xây từ những gì Admin
Service **tự nhận được** — tức là từ bốn topic Kafka nó tiêu thụ. Điều đó có hai hệ quả bạn phải xử
lý:

1. **Phải đọc được khi một service khác đang chết.** Read model của Admin không được phụ thuộc vào
   việc gọi sống service khác tại thời điểm đọc — nó phải tự đủ dữ liệu từ các event đã tiêu thụ
   trước đó.
2. **Việc khách hàng huỷ hồ sơ** (xem [đề bài Loan Service](de-bai-loan-service.md)) cần được Admin
   biết, để read model không hiển thị sai mãi mãi — nhưng mục 6.3 cấm thêm topic thứ năm, và việc
   huỷ hồ sơ đã được thiết kế để đi chung topic `loan-applications` với event "hồ sơ mới được gửi",
   dưới dạng `eventType` khác. Admin Service phải tiêu thụ và xử lý đúng cả hai loại event trên cùng
   topic đó.

## 8. Ràng buộc riêng cho việc replay

**Replay một event không được làm sống lại hồ sơ đã ở trạng thái `FAILED`.** Nếu Admin yêu cầu
replay một message từ `.DLT` của một hồ sơ mà từ đó tới nay hồ sơ đã rơi vào `FAILED` (do hết hạn
mức retry ở service khác), việc replay không được "hồi sinh" hồ sơ đó về một trạng thái đang xử lý.
Tự thiết kế cơ chế kiểm tra này — thường là kiểm tra trạng thái hiện tại trước khi áp dụng lại tác
động của event được replay.

## 9. Điểm bạn phải tự quyết định

1. Read model cụ thể lưu những trường gì, cập nhật theo cơ chế nào khi một event mới tới (upsert
   theo `aggregateId`)?
2. Replay event lỗi hoạt động thế nào — Admin đọc trực tiếp từ `.DLT` rồi gửi lại vào topic gốc, hay
   gọi một API riêng của service đã làm rơi message đó?
3. Log thay đổi quyền và log replay lưu bao lâu, có cần bất biến (không sửa/xoá) không?

## 10. Thử thách thiết kế cụ thể cho service này

- Viết test: dừng Loan Service, vẫn gửi được event `scoring-results`/`approval-decisions` cho một
  hồ sơ cũ (nếu kịch bản của bạn cho phép), và xác nhận Admin's read model vẫn đọc được trạng thái
  hồ sơ đó mà không cần Loan Service đang sống.
- Viết test: ép một hồ sơ vào `FAILED` (hết hạn mức retry ở Credit Scoring hoặc Disbursement), sau
  đó yêu cầu replay message tương ứng trong `.DLT`, và xác nhận hồ sơ **không** bị đẩy trở lại trạng
  thái đang xử lý.
