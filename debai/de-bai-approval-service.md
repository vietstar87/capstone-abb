# Đề bài: Approval Service

**Port đề xuất**: 8084 · **Schema**: `approval_svc`

> Phần kiến trúc bắt buộc (schema-per-service, Keycloak, Kafka choreography, Outbox/Inbox,
> `common-lib`, Docker Compose) áp dụng như mô tả ở mục 6 của
> [đề thi gốc](../de-thi-capstone-loan-origination-microservices.md). Không lặp lại ở đây.

## 1. Bounded context

Hàng chờ phê duyệt và quyết định cuối cùng trên một hồ sơ vay. Đây là nơi **con người** (Approval
Officer) can thiệp vào một luồng mà mọi bước trước và sau đều tự động.

## 2. Dữ liệu sở hữu

Hàng chờ phê duyệt, và quyết định phê duyệt (người quyết định, thời điểm, lý do từ chối). Cột, kiểu
dữ liệu, index cụ thể do bạn thiết kế.

## 3. API công khai (`/api/v1/**`, cần token người dùng, role OFFICER)

- Nhân viên xem hàng chờ phê duyệt.
- Nhân viên phê duyệt hoặc từ chối một hồ sơ trong hàng chờ. Từ chối phải kèm lý do.

## 4. API nội bộ (`/internal/**`, cần token `SERVICE` + đúng audience)

Trả quyết định phê duyệt của một hồ sơ cho service khác cần tham chiếu tới nó.

## 5. Event

- **Phát**: hồ sơ vào hàng chờ · hồ sơ được duyệt · hồ sơ bị từ chối (cả ba lên topic
  `approval-decisions`, dạng `eventType` khác nhau).
- **Tiêu thụ**: kết quả đánh giá tín dụng (từ `scoring-results`) — **cả ba khung điểm đều phải được
  đưa vào hàng chờ** (mục 3.4), Approval Service không được tự lọc bỏ hồ sơ thuộc khung "không đủ
  điều kiện".

## 6. Luồng nghiệp vụ bắt buộc (mục 3.4 đề gốc)

Hệ thống **không** tự động duyệt hay tự động từ chối bất kỳ hồ sơ nào — nhân viên xác nhận mọi kết
quả. Khung điểm Credit Scoring trả về chỉ là thông tin tham khảo; nhân viên được ghi nhận kết quả
nào cũng được, kể cả duyệt một hồ sơ thuộc khung "không đủ điều kiện". Từ chối phải có lý do, và hệ
thống phải ghi nhận người quyết định, thời điểm, lý do từ chối.

## 7. Quy tắc nghiệp vụ hội tụ ở đây

| BR | Nội dung |
|---|---|
| **BR-04** | Mỗi hồ sơ chỉ được ghi nhận đúng một quyết định phê duyệt cuối cùng. Hai nhân viên bấm quyết định cùng lúc trên cùng hồ sơ: đúng một người thành công, người còn lại nhận lỗi "đã được xử lý". |
| **BR-05** | Hồ sơ đã bị từ chối không bao giờ được phê duyệt lại. |
| **BR-06** | Chỉ người có quyền phê duyệt mới được quyết định hồ sơ. Quyền quản trị không bao hàm quyền phê duyệt. |
| **BR-07** | Không tài khoản nào được đồng thời giữ quyền phê duyệt và quyền quản trị. Approval Service phải **từ chối quyết định** của một token mang cả hai quyền, kể cả khi tổ hợp quyền đó bị tạo trực tiếp trong identity provider, không qua ứng dụng. |
| **BR-11** | Một event redelivery (đánh giá tín dụng gửi lại) không được tạo ra hai bản ghi hàng chờ cho cùng một hồ sơ. |
| **BR-12** | Hồ sơ đã huỷ không bao giờ xuất hiện trong hàng chờ phê duyệt, không được quyết định. |

## 8. Điểm bạn phải tự quyết định

1. Nhân viên có được **chỉ định hồ sơ cho nhau**, hay mọi nhân viên thấy chung một hàng chờ (và ai
   bấm quyết định trước thì thắng, theo BR-04)?
2. Hạn mức retry khi xử lý event `scoring-results` thất bại tạm thời, backoff ra sao.
3. Lý do từ chối lưu dưới dạng tự do (free text) hay theo danh mục cố định?

## 9. Thử thách thiết kế cụ thể cho service này

- **BR-04 dưới tải đồng thời**: hai nhân viên bấm quyết định cùng lúc trên cùng một hồ sơ — thiết kế
  ràng buộc duy nhất ở database (ví dụ `UNIQUE(application_id)` trên bảng quyết định) để đảm bảo đúng
  một request thành công, người thua nhận lỗi rõ ràng (không phải lỗi 500 chung).
- **BR-07, lớp bảo vệ thứ hai**: ngay cả khi identity provider (Keycloak) bị ai đó cấp trực tiếp tổ
  hợp quyền vi phạm (phê duyệt + quản trị), Approval Service **tại thời điểm quyết định** vẫn phải từ
  chối request đó — đọc claim nào trong JWT để biết, và kiểm tra ở đâu trong luồng xử lý request?
- Liên kết với Admin Service (xem [đề bài Admin](de-bai-admin-service.md)): BR-07 còn có một lớp
  chặn khác — tại thời điểm **cấp quyền**. Hai lớp chặn này độc lập, không lớp nào thay được lớp kia;
  giải thích vì sao chỉ một lớp là không đủ.
