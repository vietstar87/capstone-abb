# Đề bài: Loan Service

**Port đề xuất**: 8082 · **Schema**: `loan_svc`

> Phần kiến trúc bắt buộc (schema-per-service, Keycloak, Kafka choreography, Outbox/Inbox,
> `common-lib`, Docker Compose) áp dụng như mô tả ở mục 6 của
> [đề thi gốc](../de-thi-capstone-loan-origination-microservices.md). Không lặp lại ở đây.

## 1. Bounded context

Hồ sơ vay và **toàn bộ vòng đời trạng thái** của nó. Đây là service trung tâm của saga — mọi service
khác phản ứng với event do Loan Service phát ra hoặc gửi kết quả về cho Loan Service xử lý tiếp.
**Đây là service duy nhất được phép chuyển trạng thái hồ sơ.**

## 2. Dữ liệu sở hữu

Hồ sơ vay (số tiền, thời hạn, mục đích, thu nhập tự khai, trạng thái hiện tại, các mốc thời gian) và
lịch sử chuyển trạng thái của nó. Cột, kiểu dữ liệu, index cụ thể do bạn thiết kế.

## 3. API công khai (`/api/v1/**`, cần token người dùng, role CUSTOMER)

- Gửi hồ sơ vay mới
- Xem danh sách hồ sơ của chính mình
- Xem chi tiết và trạng thái một hồ sơ của chính mình
- Huỷ hồ sơ của chính mình (trong giai đoạn còn cho phép — xem mục 7 dưới)

Theo BR-08: khách hàng không được xem được hồ sơ của khách hàng khác, dù biết mã hồ sơ.

## 4. API nội bộ (`/internal/**`, cần token `SERVICE` + đúng audience)

Trả bản ghi hồ sơ cho service khác cần tham chiếu tới nó (ví dụ Admin xây read model, hoặc service
khác cần xác minh một hồ sơ còn hợp lệ).

## 5. Event

- **Phát**: hồ sơ mới được gửi (lên topic `loan-applications`) · hồ sơ bị huỷ (cũng lên
  `loan-applications` — xem mục 8.2 của đề gốc: không được thêm topic thứ năm, nên huỷ hồ sơ phải đi
  chung topic với việc gửi hồ sơ, dưới dạng một `eventType` khác).
- **Tiêu thụ**: kết quả đánh giá tín dụng (từ `scoring-results`) · quyết định phê duyệt (từ
  `approval-decisions`) · kết quả giải ngân (từ `disbursements`).

## 6. Trạng thái hồ sơ (mục 5 của đề gốc)

Bạn phải tự định nghĩa **tập chuyển trạng thái hợp lệ** từ `PENDING`, `SCORING`,
`WAITING_APPROVAL`, `APPROVED`, `REJECTED`, `CANCELLED`, `FAILED`, và cơ chế từ chối mọi chuyển
trạng thái ngoài tập đó — thực thi ở đúng nơi (database hay code) sao cho chịu được race condition
(xem BR-13 dưới). Câu hỏi đề cố ý để mở: **kết quả giải ngân có nên là một trạng thái của hồ sơ vay
hay không?** Tự quyết định và bảo vệ bằng BR-04, BR-15 và mục 3.5 của đề gốc.

## 7. Quy tắc nghiệp vụ hội tụ ở đây

| BR | Nội dung |
|---|---|
| **BR-01** | Mỗi hồ sơ vay có một mã định danh duy nhất. Mã này phải không để lộ số lượng hồ sơ trong hệ thống, và phải sắp xếp được theo thời gian tạo. |
| **BR-02** | Khách hàng không tạo được hồ sơ với số tiền hoặc thời hạn không hợp lệ. Thông báo lỗi phải chỉ rõ trường nào sai. |
| **BR-03** | Mỗi khách hàng chỉ được có đúng một hồ sơ đang xử lý tại một thời điểm. Hồ sơ đã có kết quả cuối thì không tính. Hai request gửi hồ sơ đồng thời của cùng một khách hàng phải cho đúng một hồ sơ được tạo. |
| **BR-08** | Khách hàng không xem được hồ sơ, thông báo, hay kết quả giải ngân của khách hàng khác (phần hồ sơ do Loan Service thực thi). |
| **BR-09** | Khách hàng không bao giờ thấy điểm tín dụng — Loan Service chỉ trả trạng thái và kết quả, không trả điểm số nhận từ Credit Scoring. |
| **BR-10** | Client gửi lại request do timeout không được tạo hồ sơ trùng. Lần gửi lại phải trả về chính mã hồ sơ đã tạo lần đầu. **Ưu tiên cao hơn BR-03** — một lần retry không bao giờ bị hiểu thành "hồ sơ thứ hai". |
| **BR-12** | Hồ sơ đã huỷ không bao giờ xuất hiện trong hàng chờ phê duyệt, không được quyết định, không sinh giải ngân — phần Loan Service phải làm: phát event huỷ đúng lúc và đúng cách để các service sau không còn xử lý hồ sơ đó. |
| **BR-13** | Khi việc huỷ hồ sơ và việc đánh giá tín dụng hoàn tất xảy ra cùng lúc, đúng một bên thắng. Bên thua phải bị từ chối tường minh, không được âm thầm bỏ qua. |

## 8. Giới hạn dữ liệu đầu vào (áp dụng tại bước gửi hồ sơ)

| Trường | Giới hạn |
|---|---|
| Số tiền vay | 10.000.000 – 2.000.000.000 VND, số nguyên |
| Thời hạn vay | 6 – 60 tháng, số nguyên |
| Mục đích vay | 10 – 500 ký tự |
| Thu nhập hàng tháng | 5.000.000 – 500.000.000 VND, số nguyên |
| Tiền tệ | Chỉ VND |

## 9. Điểm bạn phải tự quyết định

1. **Định dạng mã hồ sơ cụ thể** (ràng buộc: BR-01 — không lộ số lượng hồ sơ, sắp xếp được theo
   thời gian tạo).
2. Khách hàng có được sửa hồ sơ đã gửi không, hay phải huỷ rồi gửi lại?
3. Hồ sơ lưu bao lâu sau khi đạt trạng thái cuối?
4. Hạn mức retry khi gọi `/internal/**` tới Customer Service thất bại tạm thời, và khi xử lý event
   từ Kafka thất bại tạm thời — backoff ra sao?
5. Cơ chế từ chối chuyển trạng thái ngoài tập hợp lệ: ràng buộc ở database (ví dụ CHECK constraint,
   conditional UPDATE) hay ở code? Giải thích lựa chọn dưới áp lực đồng thời (BR-13).

## 10. Thử thách thiết kế cụ thể cho service này

- **BR-03 dưới tải đồng thời**: hai request gửi hồ sơ cùng lúc của cùng một khách hàng — thiết kế gì
  đảm bảo đúng một thành công? (gợi ý: ràng buộc duy nhất ở database trên tập hồ sơ "đang xử lý",
  không phải kiểm tra-rồi-ghi ở tầng ứng dụng).
- **BR-10 ưu tiên hơn BR-03**: làm sao phân biệt "đây là lần gửi lại của request cũ" với "đây là
  request thứ hai thật"? Idempotency key là gì, lưu ở đâu, cùng transaction với việc tạo hồ sơ hay
  không (mục 6.2 yêu cầu bắt buộc)?
- **BR-13 — huỷ và đánh giá xong cùng lúc**: nếu khách hàng bấm huỷ đúng lúc Credit Scoring trả kết
  quả về, ai thắng? Thiết kế một cơ chế tường minh (không im lặng bỏ qua bên thua) và viết test chạy
  song song thật (không giả lập tuần tự) để chứng minh.
