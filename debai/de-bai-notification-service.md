# Đề bài: Notification Service

**Port đề xuất**: 8086 · **Schema**: `notification_svc`

> Phần kiến trúc bắt buộc (schema-per-service, Keycloak, Kafka choreography, Outbox/Inbox,
> `common-lib`, Docker Compose) áp dụng như mô tả ở mục 6 của
> [đề thi gốc](../de-thi-capstone-loan-origination-microservices.md). Không lặp lại ở đây.

**Nhắc lại ràng buộc của đề**: kênh gửi ở đây là **giả lập** — log hoặc mock mailbox là chấp nhận
được, không gọi provider SMS/email thật. Phải ghi rõ trong code và tài liệu là giả lập.

## 1. Bounded context

Thông báo kết quả tới khách hàng, hoàn toàn phản ứng theo event — không có hành động người dùng nào
kích hoạt trực tiếp một thông báo.

## 2. Dữ liệu sở hữu

Bản ghi thông báo: người nhận, hồ sơ liên quan, loại thông báo, nội dung, thời điểm gửi. Cột, kiểu
dữ liệu, index cụ thể do bạn thiết kế.

## 3. API công khai (`/api/v1/**`, cần token người dùng, role CUSTOMER)

Khách hàng xem thông báo của chính mình (BR-08).

## 4. API nội bộ (`/internal/**`, cần token `SERVICE` + đúng audience)

Trả danh sách thông báo đã gửi cho một hồ sơ cụ thể — mục đích chính là **phục vụ việc kiểm chứng
BR-11** (một event redelivery không được gây ra thông báo lần hai; test hoặc Admin cần xem lại được
để xác minh điều này).

## 5. Event

- **Phát**: không có.
- **Tiêu thụ**: quyết định phê duyệt (từ `approval-decisions`) · kết quả giải ngân (từ
  `disbursements`) · đánh giá thất bại vĩnh viễn (từ `scoring-results`).

## 6. Luồng nghiệp vụ bắt buộc (mục 3.6 đề gốc)

Khi có kết quả (duyệt, từ chối, giải ngân xong, giải ngân thất bại đã bù trừ, hoặc đánh giá thất bại
vĩnh viễn), hệ thống thông báo cho khách hàng.

**Yêu cầu bắt buộc riêng cho service này**: quyết định phê duyệt vẫn phải đứng vững khi Notification
Service đang chết (service này dừng không được làm sập hay làm mất quyết định của Approval Service),
và thông báo phải được gửi khi Notification Service sống lại — tức là nó phải xử lý được backlog
message tích lại trong lúc nó offline (nhờ consumer group offset của Kafka).

## 7. Quy tắc nghiệp vụ hội tụ ở đây

| BR | Nội dung |
|---|---|
| **BR-08** | Khách hàng không xem được thông báo của khách hàng khác. |
| **BR-11** | Một event redelivery không được gây ra tác động lần hai — ở đây cụ thể là: không gửi hai thông báo cho cùng một kết quả. |
| **BR-14** | Nếu việc "gửi thông báo giả lập" tự nó có lỗi tạm thời (ví dụ ghi log thất bại), phải retry có hạn mức rồi vào DLT, không nuốt lỗi. |

## 8. Điểm bạn phải tự quyết định

1. **Thông báo có cần xác nhận đã đọc không?** Nếu có, trạng thái "đã đọc" lưu ở đâu và ai được phép
   đổi nó.
2. Thông báo lưu bao lâu.
3. Nội dung thông báo có khác nhau theo loại kết quả (duyệt / từ chối / giải ngân xong / giải ngân
   thất bại / đánh giá thất bại) không — và nội dung cụ thể là gì?
4. Hạn mức retry khi "gửi" (log/mock) thất bại tạm thời, backoff ra sao.

## 9. Thử thách thiết kế cụ thể cho service này

- **BR-11 cho bốn loại event khác nhau**: dedup theo `eventId` (Inbox table) phải áp dụng đều cho cả
  bốn loại event tiêu thụ ở trên, không chỉ một loại. Viết test redeliver mỗi loại và xác nhận đúng
  một thông báo mỗi loại.
- **Service chết rồi sống lại**: viết test dừng Notification Service, gửi vài quyết định phê duyệt,
  rồi khởi động lại — xác nhận không mất thông báo nào, và không có thông báo bị gửi lặp cho các
  event mà có thể đã được xử lý trước lúc dừng.
