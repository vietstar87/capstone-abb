# Đề bài: Credit Scoring Service

**Port đề xuất**: 8083 · **Schema**: `scoring_svc`

> Phần kiến trúc bắt buộc (schema-per-service, Keycloak, Kafka choreography, Outbox/Inbox,
> `common-lib`, Docker Compose) áp dụng như mô tả ở mục 6 của
> [đề thi gốc](../de-thi-capstone-loan-origination-microservices.md). Không lặp lại ở đây.

**Nhắc lại ràng buộc của đề**: đây là thành phần **tự động**, không phải người. Mọi tích hợp tín
dụng ở đây là **giả lập** — không gọi CIC hay bureau tín dụng thật. Phải ghi rõ trong code và tài
liệu là giả lập.

## 1. Bounded context

Đánh giá tín dụng giả lập cho một hồ sơ vay, kích hoạt tự động ngay sau khi hồ sơ được tạo, không
cần hành động của ai (mục 3.3 đề gốc).

## 2. Dữ liệu sở hữu

Bản ghi đánh giá: điểm, khung điểm, thời điểm đánh giá, version của bộ quy tắc dùng để tính. **Bản
ghi đánh giá là bất biến — không update, không delete.** Nếu cần đánh giá lại, tạo bản ghi mới, không
sửa bản ghi cũ.

## 3. API công khai

**Không có.** BR-09 không cho khách hàng thấy điểm tín dụng, và việc đánh giá là tự động theo mục
3.3 — không có hành động người dùng nào cần một API công khai ở đây.

## 4. API nội bộ (`/internal/**`, cần token `SERVICE` + đúng audience)

- Trả bản ghi đánh giá của một hồ sơ (cho service khác cần tham chiếu, ví dụ Admin).
- Trả bộ quy tắc đang dùng (phục vụ tài liệu và test — người đánh giá đề cần xác minh được công thức
  đang áp dụng version nào).

## 5. Event

- **Phát**: kết quả đánh giá (lên `scoring-results`) · đánh giá thất bại vĩnh viễn (cũng lên
  `scoring-results`, dạng `eventType` khác, sau khi hết hạn mức retry — xem BR-14 ở đề gốc mục 4).
- **Tiêu thụ**: hồ sơ mới được gửi (từ `loan-applications`). **Chỉ phản ứng với event "hồ sơ mới
  được gửi"**, không phản ứng với event huỷ hồ sơ trên cùng topic đó.

## 6. Ba khung điểm (mục 3.3 đề gốc)

| Khung điểm | Ý nghĩa |
|---|---|
| ≥ 700 | Đủ điều kiện đề xuất phê duyệt |
| 500 – 699 | Cần xem xét thủ công |
| < 500 | Không đủ điều kiện |

Lưu ý: **cả ba khung điểm đều đi vào cùng một hàng chờ phê duyệt** (mục 3.4) — Credit Scoring Service
không tự động từ chối hồ sơ thuộc khung "không đủ điều kiện"; nó chỉ gắn nhãn, Approval Service mới
là nơi quyết định.

## 7. Quy tắc nghiệp vụ hội tụ ở đây

| BR | Nội dung |
|---|---|
| **BR-09** | Khách hàng không bao giờ thấy điểm tín dụng — thực thi bằng việc không có API công khai nào trả điểm số. |
| **BR-11** | Một event được gửi lại (redelivery) không được gây ra tác động lần hai — nếu `loan-applications` bị redeliver, Credit Scoring không được tạo bản ghi đánh giá thứ hai cho cùng một hồ sơ. |
| **BR-14** | Lỗi tạm thời phải retry có hạn mức. Hết hạn mức thì phát event "đánh giá thất bại vĩnh viễn", không để hồ sơ treo vô thời hạn ở trạng thái đang đánh giá. |
| **BR-17** | Công thức điểm tín dụng chỉ mang tính giả lập, phải **tất định** (deterministic): cùng đầu vào luôn cho cùng điểm. Không dùng số ngẫu nhiên, không phụ thuộc đồng hồ hệ thống. |

## 8. Điểm bạn phải tự quyết định

1. **Công thức điểm tín dụng giả lập** — đầu vào nào (số tiền vay? thời hạn? thu nhập tự khai? tỉ lệ
   vay/thu nhập?), trọng số thế nào? Ràng buộc: BR-17 (tất định) và yêu cầu kiểm thử T-05 (phải có
   test ở đúng biên của ba khung điểm 700 và 500).
2. Hạn mức retry khi việc tính điểm thất bại tạm thời (ví dụ lỗi I/O giả lập), và backoff ra sao.
3. "Version của bộ quy tắc" lưu dưới dạng gì — một số nguyên tăng dần, một chuỗi semver, hay khác?

## 9. Thử thách thiết kế cụ thể cho service này

- Công thức tất định nghĩa là: nếu bạn test gọi hai lần với cùng input, phải ra đúng cùng điểm —
  viết test chứng minh điều này trước khi viết công thức (T-01: test tích hợp dùng Testcontainers
  thật, không mock).
- Vì bản ghi đánh giá bất biến, khi redelivery xảy ra (BR-11), thiết kế dedup (Inbox table, mục 6.4)
  phải chặn được việc tạo bản ghi thứ hai *trước khi* chạm tới ràng buộc unique ở database — hoặc
  bạn dùng chính ràng buộc unique đó làm lớp chặn cuối cùng. Giải thích lựa chọn.
