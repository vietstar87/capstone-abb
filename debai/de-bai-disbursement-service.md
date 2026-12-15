# Đề bài: Disbursement Service

**Port đề xuất**: 8085 · **Schema**: `disbursement_svc`

> Phần kiến trúc bắt buộc (schema-per-service, Keycloak, Kafka choreography, Outbox/Inbox,
> `common-lib`, Docker Compose) áp dụng như mô tả ở mục 6 của
> [đề thi gốc](../de-thi-capstone-loan-origination-microservices.md). Không lặp lại ở đây.

**Nhắc lại ràng buộc của đề**: giải ngân ở đây là **giả lập hoàn toàn** — không chuyển tiền thật,
không tích hợp core banking. Phải ghi rõ trong code và tài liệu là giả lập.

## 1. Bounded context

Giải ngân giả lập cho một hồ sơ đã được phê duyệt, với vòng đời riêng của chính nó (tách khỏi vòng
đời trạng thái hồ sơ vay — xem câu hỏi mở ở mục 5 của đề Loan Service).

## 2. Dữ liệu sở hữu

Bản ghi giải ngân: trạng thái riêng của nó (ví dụ đang xử lý / thành công / thất bại / đã bù trừ),
số tiền, thời điểm. Cột, kiểu dữ liệu, index cụ thể do bạn thiết kế.

## 3. API công khai (`/api/v1/**`, cần token người dùng, role CUSTOMER)

Khách hàng xem kết quả giải ngân của hồ sơ **của chính mình** (BR-08).

## 4. API nội bộ (`/internal/**`, cần token `SERVICE` + đúng audience)

- Trả bản ghi giải ngân của một hồ sơ cho service khác cần tham chiếu.
- Thực hiện hành động bù trừ (nếu thiết kế của bạn cần một service khác kích hoạt bù trừ qua
  `/internal/**` — hoặc bạn có thể chọn tự kích hoạt nội bộ khi phát hiện thất bại; tự quyết định và
  giải thích).

## 5. Event

- **Phát**: giải ngân thành công · giải ngân thất bại · đã bù trừ (cả ba lên topic `disbursements`,
  dạng `eventType` khác nhau).
- **Tiêu thụ**: quyết định phê duyệt (từ `approval-decisions`) — **chỉ phản ứng với event "đã
  duyệt"**, bỏ qua event "hồ sơ vào hàng chờ" và "từ chối" trên cùng topic đó.

## 6. Luồng nghiệp vụ bắt buộc (mục 3.5 đề gốc)

Hồ sơ được phê duyệt chuyển sang bước giải ngân mô phỏng, không cần hành động thêm của khách hàng.
Nếu giải ngân thất bại, hệ thống phải thực hiện **hành động bù trừ** và thông báo cho khách hàng.
**Quyết định phê duyệt của nhân viên vẫn giữ nguyên hiệu lực** — lỗi chuyển tiền không hủy phê duyệt.
Đây là lý do vòng đời giải ngân phải tách khỏi (hoặc không ghi đè lên) trạng thái `APPROVED` của hồ
sơ vay.

## 7. Quy tắc nghiệp vụ hội tụ ở đây

| BR | Nội dung |
|---|---|
| **BR-15** | Mỗi hồ sơ được phê duyệt có tối đa một lần giải ngân. Hồ sơ không được phê duyệt thì không có giải ngân. |
| **BR-16** | Hành động bù trừ phải idempotent: thực hiện hai lần để lại đúng một bản ghi bù trừ và đúng một thông báo. |
| **BR-11** | Event redelivery (quyết định phê duyệt gửi lại) không được tạo ra hai lần giải ngân cho cùng một hồ sơ. |
| **BR-14** | Lỗi tạm thời phải retry có hạn mức; hết hạn mức thì vào trạng thái thất bại tường minh, không treo vô thời hạn. |

## 8. Yêu cầu bắt buộc riêng cho service này

Phải có **cơ chế ép thất bại tất định** (ví dụ theo cấu hình — một flag, một số tiền đặc biệt, hoặc
tương tự) để nhánh bù trừ **test được theo yêu cầu**, không phải chờ lỗi thật ngẫu nhiên xảy ra
(T-02 yêu cầu test end-to-end cho cả nhánh thành công và nhánh bù trừ/DLT).

## 9. Điểm bạn phải tự quyết định

1. Cơ chế ép thất bại tất định cụ thể là gì (ví dụ: số tiền kết thúc bằng một chữ số cụ thể, hoặc
   một cờ cấu hình riêng cho môi trường test)?
2. Hạn mức retry trước khi coi là thất bại và kích hoạt bù trừ, backoff ra sao.
3. Vòng đời giải ngân có là một state machine riêng không, hay chỉ một vài cột trạng thái đơn giản?

## 10. Thử thách thiết kế cụ thể cho service này

- **BR-16 — bù trừ idempotent**: nếu event "đã duyệt" bị redeliver sau khi bù trừ đã chạy một lần,
  làm sao đảm bảo không chạy bù trừ lần hai? (gợi ý: Inbox dedup theo `eventId`, kết hợp ràng buộc
  duy nhất trên bản ghi bù trừ của một hồ sơ).
- **Tách vòng đời**: giải thích rõ trong đặc tả của bạn — nếu giải ngân thất bại, hồ sơ vay ở Loan
  Service có đổi trạng thái không? Nếu có, đổi thành gì, và điều đó có mâu thuẫn với "quyết định phê
  duyệt vẫn giữ nguyên hiệu lực" không?
