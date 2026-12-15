# Đề bài: Customer Service

**Port đề xuất**: 8081 · **Schema**: `customer_svc`

> Phần kiến trúc bắt buộc (schema-per-service, Keycloak, Kafka choreography, Outbox/Inbox,
> `common-lib`, Docker Compose) áp dụng như mô tả ở mục 6 của
> [đề thi gốc](../de-thi-capstone-loan-origination-microservices.md). Không lặp lại ở đây.

## 1. Bounded context

Danh tính và thông tin khách hàng. Service này là nguồn sự thật duy nhất cho câu hỏi "khách hàng
này là ai, có tồn tại, và có được phép gửi hồ sơ vay không".

## 2. Dữ liệu sở hữu

Hồ sơ khách hàng: liên kết tới danh tính Keycloak (subject), họ tên, email, điện thoại, trạng thái
hoạt động (hoạt động / vô hiệu hoá). Cột cụ thể, kiểu dữ liệu, index — bạn thiết kế.

Service khác (Loan, Approval, …) **không được** đọc trực tiếp bảng này qua JOIN hay view xuyên
schema. Mọi truy vấn từ bên ngoài phải qua API nội bộ của chính service này.

## 3. API công khai (`/api/v1/**`, cần token người dùng)

Khách hàng xem thông tin cá nhân của chính mình (profile hiện tại). Không có API nào khác được yêu
cầu ở đây — không có API tạo/sửa khách hàng công khai (việc đó là của Admin, xem
[đề bài Admin Service](de-bai-admin-service.md)).

## 4. API nội bộ (`/internal/**`, cần token `SERVICE` + đúng audience)

Trả lời cho service gọi đến (chủ yếu là Loan Service): khách hàng này có tồn tại không, và có được
phép gửi hồ sơ vay không (tức là có đang hoạt động hay đã bị vô hiệu hoá). Đây là lệnh gọi REST
đồng bộ duy nhất được phép trong toàn hệ thống (mục 6.3) — vì tạo hồ sơ trước rồi vô hiệu hoá sau sẽ
phát hành một mã hồ sơ cho một khách hàng chưa bao giờ hợp lệ, điều này mâu thuẫn trực tiếp với yêu
cầu "kiểm tra khách hàng" ở mục 3.2.

## 5. Event

- **Phát**: không có. Customer Service không publish event nào lên Kafka trong phạm vi đề này.
- **Tiêu thụ**: không có.

## 6. Quy tắc nghiệp vụ hội tụ ở đây

Không có BR nào mang số hiệu gắn trực tiếp vào Customer Service, nhưng service này là nơi **thực
thi** điều kiện tiên quyết cho BR-03 và cho mục 3.2: nếu khách hàng không tồn tại hoặc đã bị vô hiệu
hoá, Loan Service phải bị chặn tạo hồ sơ ngay tại bước gọi `/internal/**` này.

**Lưu ý bắt buộc**: khách hàng bị vô hiệu hoá phải bị từ chối **ngay tại bước gửi hồ sơ** — không
phải sau khi hồ sơ đã được tạo rồi mới phát hiện và hủy ngược lại.

## 7. Điểm bạn phải tự quyết định

- Việc vô hiệu hoá khách hàng là hành động của Admin (xem đề Admin) — ranh giới API chính xác giữa
  "Admin vô hiệu hoá" và "Customer Service lưu trạng thái" do bạn thiết kế.
- Có cache kết quả "khách hàng hợp lệ" ở phía gọi (Loan Service) không? Nếu có, làm sao đảm bảo một
  khách hàng vừa bị vô hiệu hoá không còn gửi được hồ sơ ngay lập tức (mục 6.2: Redis chỉ cache-aside,
  không phải nguồn sự thật)?
