# Feature Specification: Hệ thống Xử lý Khoản vay (Loan Origination)

**Feature Branch**: `001-loan-origination`

**Created**: 2026-12-15

**Status**: Draft

**Input**: User description: "thông tin tại @debai" — đề capstone `debai/de-thi-capstone-loan-origination-microservices.md` (nguồn sự thật cao nhất), kèm `debai/00-tong-quan-va-cach-dung.md`, `debai/de-bai-*.md`, `debai/openapi/`.

Mã quy tắc BR-xx, NFR-xx, T-xx và số mục nghiệm thu (NT-1..NT-17 = mục 11 của đề) dùng đúng theo đề. Spec này mô tả **cái gì và vì sao**; kiến trúc cố định (đề mục 6) và công nghệ do constitution và plan quy định, không lặp lại ở đây.

## Clarifications

### Session 2026-12-15

- Q: Làm sao nhận biết request gửi hồ sơ là "gửi lại y hệt" (retry), không phải hồ sơ mới? → A: Client gửi khoá chống trùng riêng cho mỗi lần gửi; cùng khoá và cùng nội dung thì trả mã hồ sơ cũ; cùng khoá nhưng khác nội dung thì bị từ chối bằng lỗi xung đột.
- Q: Nhân viên phê duyệt và Admin thấy điểm tín dụng chính xác hay chỉ khung điểm? → A: Cả nhân viên phê duyệt và Admin thấy điểm số và khung điểm; chỉ khách hàng không bao giờ thấy.
- Q: Khách hàng có được thông báo mỗi khi hồ sơ chuyển `FAILED`, bất kể nguyên nhân? → A: Có; mọi hồ sơ `FAILED` có đúng một thông báo cho khách hàng, bất kể nguyên nhân.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Khách hàng gửi hồ sơ vay và nhận kết quả (Priority: P1)

Khách hàng đã đăng nhập nhập số tiền vay, thời hạn, mục đích và thu nhập hàng tháng rồi gửi hồ sơ. Hệ thống trả ngay mã hồ sơ, tự đánh giá tín dụng, đưa hồ sơ tới nhân viên phê duyệt; khi có quyết định, khách hàng thấy kết quả và nhận thông báo.

**Why this priority**: Đây là giá trị cốt lõi; thiếu nó thì không có sản phẩm.

**Independent Test**: Đăng nhập là khách hàng, gửi một hồ sơ hợp lệ, xác nhận nhận được mã hồ sơ, hồ sơ chuyển sang chờ quyết định trong 1 phút (NFR-07), sau khi nhân viên quyết định thì khách hàng thấy kết quả trong 1 phút (NFR-08).

**Acceptance Scenarios**:

1. **Given** khách hàng đã đăng nhập và không có hồ sơ đang xử lý, **When** gửi hồ sơ hợp lệ, **Then** nhận mã hồ sơ ngay và hồ sơ ở trạng thái `PENDING` (NT-3).
2. **Given** hồ sơ vừa gửi, **When** không ai làm gì thêm, **Then** hồ sơ được tự đánh giá và đạt `WAITING_APPROVAL` trong 1 phút, với cả ba khung điểm (NT-4, NFR-07).
3. **Given** một số tiền, thời hạn hoặc trường khác ngoài giới hạn, **When** gửi hồ sơ, **Then** bị từ chối và thông báo chỉ rõ trường nào sai (BR-02).
4. **Given** khách hàng bị vô hiệu hoá, **When** gửi hồ sơ, **Then** bị từ chối ngay.
5. **Given** khách hàng A, **When** truy cập hồ sơ, thông báo hoặc kết quả giải ngân của khách hàng B, **Then** bị từ chối (BR-08).
6. **Given** hồ sơ đã được đánh giá, **When** khách hàng xem hồ sơ ở bất kỳ màn hình hoặc phản hồi nào, **Then** chỉ thấy trạng thái và kết quả, không bao giờ thấy điểm tín dụng (BR-09).

---

### User Story 2 - Nhân viên phê duyệt hoặc từ chối hồ sơ (Priority: P1)

Approval Officer xem hàng chờ chung chứa hồ sơ của cả ba khung điểm, xem khung điểm như thông tin tham khảo, rồi phê duyệt hoặc từ chối (từ chối phải có lý do). Hệ thống ghi người quyết định, thời điểm, lý do.

**Why this priority**: Không có quyết định thì hồ sơ không đi tiếp; hệ thống không bao giờ tự duyệt hay tự từ chối.

**Independent Test**: Với hồ sơ đang `WAITING_APPROVAL` ở từng khung điểm, nhân viên quyết định và bản ghi có đúng người, thời điểm, lý do.

**Acceptance Scenarios**:

1. **Given** hồ sơ thuộc khung "không đủ điều kiện" (< 500), **When** nhân viên xem hàng chờ, **Then** hồ sơ vẫn có mặt và nhân viên quyết định được tuỳ ý (NT-5).
2. **Given** hồ sơ chờ quyết định, **When** nhân viên từ chối mà không nêu lý do, **Then** bị từ chối thao tác.
3. **Given** hồ sơ chờ quyết định, **When** nhân viên phê duyệt hoặc từ chối hợp lệ, **Then** hồ sơ sang `APPROVED` hoặc `REJECTED` và ghi đúng người, thời điểm, lý do (NT-6).
4. **Given** hai nhân viên quyết định cùng lúc trên một hồ sơ, **When** cả hai gửi, **Then** đúng một người thành công, người kia nhận lỗi "đã được xử lý" (BR-04).
5. **Given** hồ sơ đã `REJECTED`, **When** có ai cố phê duyệt lại, **Then** bị từ chối (BR-05).
6. **Given** một tài khoản Admin, **When** cố phê duyệt hoặc từ chối hồ sơ, **Then** bị từ chối (BR-06).

---

### User Story 3 - Giải ngân mô phỏng, bù trừ và thông báo (Priority: P2)

Hồ sơ `APPROVED` tự chuyển sang giải ngân mô phỏng, không cần khách hàng làm gì. Nếu giải ngân thất bại, hệ thống bù trừ và thông báo; quyết định phê duyệt vẫn giữ nguyên hiệu lực. Khách hàng xem kết quả giải ngân và các thông báo của mình.

**Why this priority**: Hoàn thiện vòng đời sau phê duyệt và chứng minh nhánh bù trừ; phụ thuộc vào US1 và US2.

**Independent Test**: Phê duyệt một hồ sơ, quan sát giải ngân thành công; bật cơ chế ép thất bại theo cấu hình, quan sát bù trừ, thông báo, và hồ sơ vẫn `APPROVED` (NT-8).

**Acceptance Scenarios**:

1. **Given** hồ sơ `APPROVED`, **When** giải ngân chạy thành công, **Then** có đúng một bản ghi giải ngân và khách hàng được thông báo (BR-15).
2. **Given** cơ chế ép thất bại đang bật, **When** giải ngân chạy, **Then** thất bại, có bù trừ, khách hàng được thông báo, hồ sơ vẫn `APPROVED` (NT-8).
3. **Given** hành động bù trừ bị thực hiện hai lần, **When** hoàn tất, **Then** chỉ còn đúng một bản ghi bù trừ và đúng một thông báo (BR-16).
4. **Given** hồ sơ không được phê duyệt, **When** hệ thống chạy, **Then** không có giải ngân.
5. **Given** thông báo của khách hàng, **When** khách hàng đánh dấu đã đọc, **Then** thông báo chuyển sang đã đọc và số thông báo chưa đọc giảm tương ứng.

---

### User Story 4 - Khách hàng huỷ hồ sơ của mình (Priority: P2)

Khách hàng huỷ hồ sơ của chính mình khi hồ sơ chưa tới hàng chờ phê duyệt. Từ khi đã vào hàng chờ hoặc đã có kết quả cuối thì không huỷ được. Hồ sơ không có chức năng sửa; muốn đổi thông tin thì huỷ rồi gửi lại.

**Why this priority**: Là quyền cơ bản của khách hàng và là nguồn của nhiều tranh chấp đồng thời cần kiểm chứng.

**Independent Test**: Huỷ hồ sơ ở `PENDING` hoặc `SCORING` thành công; huỷ hồ sơ ở `WAITING_APPROVAL` hoặc trạng thái cuối bị từ chối (NT-9).

**Acceptance Scenarios**:

1. **Given** hồ sơ chưa vào hàng chờ, **When** khách hàng huỷ, **Then** hồ sơ sang `CANCELLED` và không bao giờ xuất hiện trong hàng chờ, không được quyết định, không sinh giải ngân (BR-12).
2. **Given** hồ sơ đã `WAITING_APPROVAL` hoặc ở trạng thái cuối, **When** khách hàng huỷ, **Then** bị từ chối tường minh.
3. **Given** việc huỷ và kết quả đánh giá hoàn tất xảy ra cùng lúc, **When** cả hai tới, **Then** đúng một bên thắng, bên thua nhận từ chối tường minh, không bị bỏ qua âm thầm (BR-13).
4. **Given** hồ sơ đã gửi, **When** khách hàng muốn đổi thông tin, **Then** không có thao tác sửa; khách hàng huỷ rồi gửi hồ sơ mới.

---

### User Story 5 - Chống trùng và đúng đắn dưới đồng thời (Priority: P1)

Dù có request trùng, event gửi lại, nhiều request đồng thời hay restart, hệ thống không tạo hồ sơ trùng và không gây tác động lần hai.

**Why this priority**: Đây là phần được chấm nặng nhất của đề (mục 4).

**Independent Test**: Gửi lặp cùng một request và gửi đồng thời hai hồ sơ cùng khách hàng; phát lại cùng một event; kiểm tra số bản ghi.

**Acceptance Scenarios**:

1. **Given** client gửi lại y hệt request do timeout, **When** hệ thống nhận, **Then** trả về chính mã hồ sơ đã tạo lần đầu, không tạo hồ sơ thứ hai; BR-10 ưu tiên hơn BR-03 (NT-10).
2. **Given** hai request gửi hồ sơ khác nhau đồng thời của cùng khách hàng, **When** xử lý, **Then** đúng một hồ sơ được tạo, request còn lại bị từ chối (BR-03, NT-11).
3. **Given** một event bị gửi lại, **When** xử lý lại, **Then** chỉ có một lần đánh giá, một quyết định, một thông báo, một lần giải ngân (BR-11, NT-10).
4. **Given** khách hàng có hồ sơ đã ở trạng thái cuối, **When** gửi hồ sơ mới, **Then** được chấp nhận vì hồ sơ cuối không tính là đang xử lý.

---

### User Story 6 - Lỗi vĩnh viễn, dừng và khởi động lại service (Priority: P2)

Khi một service ngừng hoặc lỗi kéo dài, không hồ sơ nào bị mất hay treo vô thời hạn. Lỗi tạm thời được thử lại có hạn mức; hết hạn mức thì hồ sơ vào `FAILED`, khách hàng được thông báo đúng một lần, và bản ghi lỗi được giữ để Admin kiểm tra.

**Why this priority**: Chứng minh độ tin cậy của saga; phụ thuộc US1–US3.

**Independent Test**: Dừng một service giữa chừng rồi bật lại; ép lỗi vĩnh viễn; chạy down rồi up giữ nguyên dữ liệu.

**Acceptance Scenarios**:

1. **Given** một service bất kỳ bị dừng, **When** hồ sơ đang đi qua, **Then** không hồ sơ nào bị mất và tất cả hoàn tất khi service sống lại (NT-12).
2. **Given** lỗi vĩnh viễn được ép, **When** hết hạn mức thử lại, **Then** hồ sơ sang `FAILED` đúng một lần, khách hàng được thông báo đúng một lần, bản ghi lỗi nằm trong `.DLT` và Admin xem được (NT-13, BR-14, NFR-04).
3. **Given** `down` rồi `up` lại không xoá dữ liệu, **When** hệ thống chạy lại, **Then** mọi hồ sơ, đánh giá, quyết định, thông báo còn nguyên (NT-14, NFR-05).
4. **Given** Notification đang chết lúc có quyết định, **When** nó sống lại, **Then** quyết định vẫn đứng vững và thông báo được gửi.
5. **Given** một hồ sơ đã `FAILED`, **When** Admin yêu cầu replay event lỗi, **Then** hồ sơ không được sống lại.

---

### User Story 7 - Admin quản trị tài khoản, quyền và vận hành (Priority: P3)

Admin tạo hoặc vô hiệu tài khoản, cấp và thu hồi quyền, xem toàn bộ hồ sơ của mọi khách hàng, xem event lỗi vĩnh viễn và yêu cầu replay. Admin không bao giờ quyết định hồ sơ.

**Why this priority**: Cần cho vận hành và bảo mật nhưng không nằm trên đường đi chính của hồ sơ.

**Independent Test**: Cấp quyền hợp lệ thành công; cấp tổ hợp phê duyệt + quản trị bị từ chối; xem tổng hợp hồ sơ khi một service khác đang chết.

**Acceptance Scenarios**:

1. **Given** Admin, **When** cấp quyền phê duyệt cho tài khoản đang có quyền quản trị (hoặc ngược lại), **Then** bị từ chối (BR-07).
2. **Given** tổ hợp quyền bị tạo trực tiếp trong hệ quản lý danh tính, **When** tài khoản đó cố phê duyệt, **Then** vẫn bị từ chối (BR-07, NT-16).
3. **Given** một service khác đang chết, **When** Admin xem danh sách hồ sơ toàn hệ thống, **Then** vẫn xem được và thấy cả hồ sơ bị huỷ đúng trạng thái.
4. **Given** thay đổi quyền, **When** hoàn tất, **Then** có bản ghi log thay đổi quyền; replay event cũng có log.

---

### User Story 8 - Bảo mật, truy vết và vận hành toàn hệ thống (Priority: P2)

Người vận hành khởi động toàn hệ thống bằng một lệnh, mọi thành phần báo sẵn sàng, và truy vết một hồ sơ qua log của mọi service; các kiểm tra bảo mật đều đúng.

**Why this priority**: Là điều kiện nghiệm thu NT-1, NT-15, NT-16, NT-17.

**Independent Test**: Chạy một lệnh khởi động; lấy `traceId` từ một phản hồi và lần theo log; chạy bộ kiểm tra bảo mật.

**Acceptance Scenarios**:

1. **Given** máy sạch, **When** chạy một lệnh khởi động, **Then** mọi thành phần healthy, không còn thao tác tay (NT-1, NFR-02, NFR-03).
2. **Given** khách hàng, **When** đăng nhập, **Then** vào được qua nhà cung cấp danh tính duy nhất (NT-2).
3. **Given** `traceId` của một phản hồi, **When** tìm trong log, **Then** thấy giao dịch qua mọi service tham gia (NT-15, NFR-06).
4. **Given** các kiểm tra mục 6.5 của đề, **When** chạy, **Then** token người dùng bị chặn ở đường nội bộ, token service sai đối tượng bị chặn, khách hàng không đọc được hồ sơ người khác, Admin không duyệt được, và không có token trong `localStorage` (NT-16).
5. **Given** thông tin đăng nhập của một service, **When** truy vấn dữ liệu của service khác, **Then** bị từ chối (NT-17).
6. **Given** bất kỳ service nào, **When** dừng, khởi động hoặc restart độc lập, **Then** không làm sập service khác (NFR-01).

---

### Edge Cases

- Khách hàng gửi hồ sơ ngay khi hồ sơ trước vừa sang trạng thái cuối: hồ sơ mới được chấp nhận; nếu hồ sơ trước chưa cuối thì bị từ chối (BR-03).
- Request gửi lại mang nội dung khác nhưng cùng khoá chống trùng: bị từ chối bằng lỗi xung đột (FR-007).
- Số liệu đúng biên: 10.000.000 và 2.000.000.000 VND; 6 và 60 tháng; mục đích 10 và 500 ký tự; thu nhập 5.000.000 và 500.000.000 VND; điểm đúng 500, 699, 700 (T-05).
- Tiền tệ khác VND hoặc số không nguyên bị từ chối.
- Huỷ đúng lúc đánh giá xong và đúng lúc vào hàng chờ: đúng một bên thắng (BR-13).
- Hồ sơ `CANCELLED` không bao giờ vào hàng chờ, không được quyết định, không sinh giải ngân (BR-12).
- Hồ sơ chuyển `FAILED` đúng lúc nhân viên bấm quyết định: đúng một bên thắng; nếu `FAILED` thắng, nhân viên nhận lỗi tường minh và không có giải ngân.
- Giải ngân thất bại sau phê duyệt: bù trừ mà không huỷ phê duyệt.
- Replay event lỗi trên hồ sơ `FAILED` không làm sống lại hồ sơ.
- Mọi chuyển trạng thái ngoài tập hợp lệ bị từ chối tường minh; trạng thái cuối bất biến.
- Notification, Approval hoặc Disbursement đang chết khi có event: xử lý hoàn tất khi sống lại, không mất, không xử lý hai lần.

## Requirements *(mandatory)*

### Functional Requirements

**Hồ sơ vay**

- **FR-001**: Hệ thống MUST chỉ cho khách hàng đã xác thực dùng chức năng vay (đề 3.1).
- **FR-002**: Khách hàng MUST gửi được hồ sơ gồm số tiền vay, thời hạn, mục đích, thu nhập hàng tháng; hệ thống MUST trả ngay mã hồ sơ.
- **FR-003**: Hệ thống MUST kiểm tra giới hạn: số tiền 10.000.000–2.000.000.000 VND (số nguyên); thời hạn 6–60 tháng (số nguyên); mục đích 10–500 ký tự; thu nhập 5.000.000–500.000.000 VND (số nguyên); chỉ VND; lỗi MUST chỉ rõ trường sai (BR-02).
- **FR-004**: Mã hồ sơ MUST duy nhất, không để lộ số lượng hồ sơ và sắp xếp được theo thời gian tạo (BR-01).
- **FR-005**: Hệ thống MUST từ chối ngay khách hàng bị vô hiệu hoá tại bước gửi hồ sơ.
- **FR-006**: Mỗi khách hàng MUST chỉ có tối đa một hồ sơ đang xử lý; hồ sơ ở trạng thái cuối không tính (BR-03).
- **FR-007**: Mỗi lần gửi hồ sơ MUST mang một khoá chống trùng do client tạo. Cùng khoá và cùng nội dung MUST trả về mã hồ sơ đã tạo lần đầu và MUST NOT được coi là hồ sơ thứ hai; cùng khoá nhưng khác nội dung MUST bị từ chối bằng lỗi xung đột; thiếu khoá MUST bị từ chối (BR-10 ưu tiên hơn BR-03).
- **FR-008**: Hệ thống MUST áp dụng đúng bảng chuyển trạng thái trong mục "Tập chuyển trạng thái hồ sơ", MUST từ chối tường minh mọi chuyển ngoài bảng, và các trạng thái cuối (`APPROVED`, `REJECTED`, `CANCELLED`, `FAILED`) MUST bất biến (BR-05, BR-12). Kết quả giải ngân MUST NOT làm đổi trạng thái hồ sơ đã duyệt.
- **FR-009**: Khách hàng MUST xem được danh sách, chi tiết và trạng thái hồ sơ của chính mình; MUST NOT xem hồ sơ, thông báo hay kết quả giải ngân của người khác (BR-08).
- **FR-010**: Hồ sơ đã gửi MUST NOT sửa được; khách hàng đổi thông tin bằng cách huỷ rồi gửi lại.
- **FR-011**: Khách hàng MUST huỷ được hồ sơ của mình khi chưa vào hàng chờ, và MUST bị từ chối tường minh khi đã vào hàng chờ hoặc đã có kết quả cuối (đề 3.7).

**Đánh giá tín dụng**

- **FR-012**: Hệ thống MUST tự đánh giá điểm tín dụng sau khi hồ sơ được tạo, không cần hành động của ai.
- **FR-013**: Điểm MUST xếp hồ sơ vào ba khung: ≥ 700, 500–699, < 500.
- **FR-014**: Công thức điểm MUST tất định (cùng đầu vào, cùng điểm), không ngẫu nhiên, không phụ thuộc đồng hồ, và MUST ghi nhãn giả lập (BR-17).
- **FR-015**: Bản ghi đánh giá MUST bất biến (không sửa, không xoá) và MUST NOT lộ cho khách hàng ở bất kỳ phản hồi nào (BR-09). Nhân viên phê duyệt và Admin MUST thấy được cả điểm số và khung điểm (thông tin tham khảo, không ràng buộc quyết định).
- **FR-016**: Khi huỷ và hoàn tất đánh giá xảy ra cùng lúc, đúng một bên MUST thắng và bên thua MUST bị từ chối tường minh (BR-13).

**Phê duyệt**

- **FR-017**: Cả ba khung điểm MUST vào cùng một hàng chờ chung; hệ thống MUST NOT tự duyệt hay tự từ chối.
- **FR-018**: Approval Officer MUST xem được hàng chờ và phê duyệt hoặc từ chối; từ chối MUST có lý do theo danh mục cố định (mã lý do) và có thể kèm ghi chú nội bộ; hệ thống MUST ghi người quyết định, thời điểm, mã lý do. Khách hàng MUST chỉ thấy mã lý do hiển thị (không thấy ghi chú nội bộ), để không lộ điểm tín dụng (BR-09). Nhân viên MUST NOT quyết định hồ sơ của chính mình.
- **FR-019**: Mỗi hồ sơ MUST có đúng một quyết định cuối cùng; bên thua tranh chấp MUST nhận lỗi "đã được xử lý" (BR-04).
- **FR-020**: Hồ sơ đã bị từ chối MUST NOT được phê duyệt lại (BR-05).
- **FR-021**: Chỉ người có quyền phê duyệt MUST quyết định được; quyền quản trị MUST NOT bao hàm quyền phê duyệt (BR-06).
- **FR-022**: Hồ sơ đã huỷ MUST NOT xuất hiện trong hàng chờ, MUST NOT được quyết định (BR-12).
- **FR-022a**: Hồ sơ `FAILED` MUST NOT xuất hiện trong hàng chờ, MUST NOT được quyết định, MUST NOT sinh giải ngân; khi `FAILED` và quyết định phê duyệt xảy ra cùng lúc, đúng một bên MUST thắng và bên thua MUST bị từ chối tường minh.

**Giải ngân và thông báo**

- **FR-023**: Hồ sơ được phê duyệt MUST tự chuyển sang giải ngân mô phỏng; mỗi hồ sơ MUST có tối đa một lần giải ngân, hồ sơ không được duyệt MUST không có giải ngân (BR-15).
- **FR-024**: Hệ thống MUST có cơ chế ép giải ngân thất bại theo cấu hình; khi thất bại MUST bù trừ, MUST thông báo khách hàng và MUST giữ nguyên hiệu lực phê duyệt.
- **FR-025**: Bù trừ MUST idempotent: thực hiện hai lần để lại đúng một bản ghi bù trừ và đúng một thông báo (BR-16).
- **FR-026**: Hệ thống MUST thông báo khách hàng khi có kết quả phê duyệt, kết quả giải ngân và mỗi khi hồ sơ chuyển `FAILED` (bất kể nguyên nhân, đúng một thông báo cho mỗi hồ sơ); kênh gửi chỉ là log hoặc hộp thư giả lập và MUST ghi nhãn giả lập.
- **FR-027**: Khách hàng MUST xem được thông báo của mình, đánh dấu đã đọc và thấy số thông báo chưa đọc.
- **FR-028**: Khách hàng MUST thấy kết quả trong vòng 1 phút kể từ lúc nhân viên quyết định (NFR-08).

**Độ tin cậy**

- **FR-029**: Xử lý event MUST có hiệu lực đúng một lần: event gửi lại không gây tác động lần hai (BR-11).
- **FR-030**: Lỗi tạm thời MUST được thử lại có hạn mức; hết hạn mức hồ sơ MUST sang `FAILED` tường minh, khách hàng được thông báo đúng một lần, hồ sơ đóng lại và khách hàng gửi hồ sơ mới (BR-14).
- **FR-031**: Message không xử lý được MUST được giữ lại để kiểm tra, không bị bỏ và không thử lại vô hạn (NFR-04).
- **FR-032**: Dừng một service bất kỳ MUST NOT làm mất hồ sơ; hồ sơ MUST hoàn tất khi service sống lại (NFR-01).
- **FR-033**: Dữ liệu MUST sống qua restart và recreate (NFR-05).

**Quản trị**

- **FR-034**: Admin MUST tạo/vô hiệu tài khoản và cấp/thu hồi quyền; hệ thống MUST từ chối cấp tổ hợp quyền phê duyệt + quản trị, và quy tắc "Admin không duyệt được hồ sơ" MUST đúng kể cả khi tổ hợp quyền bị tạo trực tiếp trong hệ quản lý danh tính (BR-07).
- **FR-035**: Admin MUST xem được toàn bộ hồ sơ của mọi khách hàng, kể cả khi một service khác đang chết, và trạng thái huỷ MUST phản ánh đúng.
- **FR-036**: Admin MUST xem được event lỗi vĩnh viễn và yêu cầu replay; replay MUST NOT làm sống lại hồ sơ `FAILED`; thay đổi quyền và replay MUST có log.

**Giao diện, bảo mật, vận hành**

- **FR-037**: Giao diện MUST gồm Customer Portal và Admin Portal (Admin Portal là khu nhân viên: khu Approval cho OFFICER và khu Quản trị cho ADMIN; mã nguồn đặt tên `staff`), hiển thị theo vai; MUST xử lý trạng thái loading, rỗng và lỗi; MUST hiển thị lỗi theo cấu trúc lỗi chung; giao diện bằng tiếng Việt.
- **FR-038**: Mọi lỗi trả về MUST theo một cấu trúc chung có mã lỗi, thông báo an toàn, `traceId`, thời điểm, MUST NOT lộ stack trace.
- **FR-039**: Toàn hệ thống MUST khởi động bằng một lệnh, mọi thành phần có tín hiệu sẵn sàng, không còn thao tác tay (NFR-02, NFR-03).
- **FR-040**: MUST lần theo được một hồ sơ từ đầu đến cuối qua log của mọi service tham gia bằng `traceId` (NFR-06).
- **FR-041**: Mọi tích hợp bên ngoài MUST là giả lập và MUST ghi nhãn giả lập trong code và tài liệu.
- **FR-042**: Mọi điểm đề để mở (mục 12) MUST được chốt và ghi kèm lý do (xem Quyết định cho các điểm đề để mở).

### Tập chuyển trạng thái hồ sơ

Chỉ Loan được thực hiện các chuyển này. Mọi cặp (từ, đến) không có trong bảng đều bị từ chối tường minh.

| Từ | Đến | Điều kiện kích hoạt |
|---|---|---|
| (khởi tạo) | `PENDING` | Hồ sơ hợp lệ được tạo |
| `PENDING` | `SCORING` | Hồ sơ được chuyển sang đánh giá |
| `SCORING` | `WAITING_APPROVAL` | Có kết quả đánh giá (mọi khung điểm) và hồ sơ chưa bị huỷ |
| `WAITING_APPROVAL` | `APPROVED` | Quyết định phê duyệt cuối cùng |
| `WAITING_APPROVAL` | `REJECTED` | Quyết định từ chối cuối cùng, có lý do |
| `PENDING`, `SCORING` | `CANCELLED` | Khách hàng huỷ khi chưa vào hàng chờ (BR-12, BR-13) |
| `PENDING`, `SCORING` | `FAILED` | Hết hạn mức thử lại ở bước chuyển/đánh giá (BR-14) |
| `WAITING_APPROVAL` | `FAILED` | Hết hạn mức thử lại khi đưa vào hàng chờ, và chưa có quyết định nào (BR-14) |

Không có chuyển nào đi ra khỏi `APPROVED`, `REJECTED`, `CANCELLED`, `FAILED`. `WAITING_APPROVAL` không huỷ được. Quyết định phê duyệt đã ghi thì `FAILED` không còn áp dụng.

Tranh chấp `FAILED` và quyết định phê duyệt (cùng tính chất BR-13): khi hồ sơ chuyển `FAILED` và nhân viên quyết định xảy ra cùng lúc, đúng một bên thắng; bên thua bị từ chối tường minh. Hồ sơ `FAILED` MUST NOT còn trong hàng chờ, MUST NOT được quyết định, MUST NOT sinh giải ngân.

### Quyết định cho các điểm đề để mở (đề mục 12)

| # | Điểm mở | Quyết định | Lý do |
|---|---|---|---|
| 4 | Sửa hồ sơ đã gửi | Không sửa; huỷ rồi gửi lại | Tránh thêm xung đột sửa–chấm điểm; giữ vòng đời trạng thái đơn giản |
| 5 | Hàng chờ | Một hàng chờ chung, không chỉ định | BR-04 đã giải quyết tranh chấp; không thêm trạng thái nhận hồ sơ |
| 6 | Xác nhận đã đọc | Có; đánh dấu đã đọc, đếm chưa đọc | Yêu cầu của người dùng dự án |
| 7 | Lưu trữ | Giữ vô thời hạn trong phạm vi bài tập | Đề không yêu cầu xoá; xoá làm phức tạp truy vết NFR-06 và NT-14 |
| 8 | Ngôn ngữ, accessibility | Tiếng Việt; hỗ trợ bàn phím và nhãn cho trình đọc màn hình ở mức cơ bản | Người dùng và tài liệu là tiếng Việt; selector kiểm thử dùng `data-testid` |
| §5 | Kết quả giải ngân có là trạng thái hồ sơ không | Không. Giải ngân có vòng đời riêng (thành công, thất bại, đã bù trừ) ở Disbursement | §3.5: lỗi chuyển tiền không huỷ phê duyệt, nên `APPROVED` phải là trạng thái cuối bất biến (BR-04, BR-05); thêm trạng thái "giải ngân lỗi" vào hồ sơ làm `APPROVED` không còn cuối và cho Loan nhận quyết định thứ hai. BR-15 (tối đa một giải ngân) do Disbursement tự cưỡng chế |
| 1, 2, 3 | Công thức điểm, retry, định dạng mã | Chốt trong plan | Là chi tiết thiết kế, không đổi hành vi nhìn thấy ở mức spec; BR-17, BR-14, BR-01 là ràng buộc |

### Key Entities *(include if feature involves data)*

- **Khách hàng**: liên kết với danh tính đăng nhập, họ tên, email, điện thoại, trạng thái hoạt động.
- **Hồ sơ vay**: mã hồ sơ, khách hàng, số tiền, thời hạn, mục đích, thu nhập, trạng thái, thời điểm tạo, lịch sử chuyển trạng thái.
- **Đánh giá tín dụng**: hồ sơ, điểm, khung điểm, thời điểm, phiên bản bộ quy tắc; bất biến và ẩn với khách hàng.
- **Quyết định phê duyệt**: hồ sơ, kết quả, người quyết định, thời điểm, mã lý do từ chối (danh mục cố định), ghi chú nội bộ; duy nhất cho mỗi hồ sơ.
- **Giải ngân**: hồ sơ, kết quả (thành công, thất bại, đã bù trừ), thời điểm; tối đa một cho mỗi hồ sơ.
- **Thông báo**: người nhận, hồ sơ, loại, nội dung, thời điểm, đã đọc hay chưa.
- **Tổng hợp hồ sơ (Admin)**: bản tổng hợp hồ sơ toàn hệ thống, đủ để xem khi service khác chết.
- **Sự kiện lỗi vĩnh viễn và log quản trị**: event không xử lý được, log thay đổi quyền, log replay.
- **Tài khoản và quyền**: Customer, Approval Officer, Admin; quyền phê duyệt và quyền quản trị loại trừ nhau.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Khách hàng nhận mã hồ sơ ngay sau khi gửi hồ sơ hợp lệ (NT-3).
- **SC-002**: 100% hồ sơ hợp lệ, không bị huỷ, đạt trạng thái chờ quyết định trong vòng 1 phút, ở cả ba khung điểm (NFR-07, NT-4).
- **SC-003**: Khách hàng thấy kết quả trong vòng 1 phút kể từ lúc nhân viên quyết định (NFR-08, NT-7).
- **SC-004**: Với 100% bộ ba (request trùng, event gửi lại, request đồng thời) trong bộ kiểm thử, số hồ sơ, quyết định, giải ngân, thông báo đúng bằng một (BR-03, BR-04, BR-10, BR-11).
- **SC-005**: 0 hồ sơ bị mất hay treo vô thời hạn sau khi dừng bất kỳ service nào rồi bật lại; hồ sơ lỗi vĩnh viễn vào `FAILED` đúng một lần (NT-12, NT-13).
- **SC-006**: 0 lần khách hàng thấy điểm tín dụng hoặc dữ liệu của người khác; 0 lần Admin quyết định được hồ sơ (BR-06..09).
- **SC-007**: Toàn hệ thống sẵn sàng bằng một lệnh, không thao tác tay; sau `down`/`up` không mất dữ liệu (NT-1, NT-14).
- **SC-008**: Một `traceId` lấy từ phản hồi lần được qua log của mọi service tham gia (NT-15).
- **SC-009**: 17/17 mục nghiệm thu (đề mục 11) quan sát được trên hệ thống đang chạy; mỗi BR truy vết được tới ít nhất một test.

## Assumptions

- Các tích hợp bên ngoài (core banking, CIC, chuyển tiền, SMS, email) đều là giả lập; thông báo chỉ là log hoặc hộp thư giả lập.
- Danh tính, vai trò, kiến trúc, công nghệ và kiểm thử theo đề mục 6, 9, 10 và constitution; không lặp lại ở spec này.
- Phạm vi gồm cả bảy service và hai portal như một tính năng đầu-cuối; phân việc theo service dùng `debai/de-bai-*.md`.
- Tiền tệ duy nhất là VND; thu nhập là tự khai, không xác minh.
- Công thức điểm, hạn mức retry và định dạng mã hồ sơ chốt ở plan, phải thoả BR-17, BR-14, BR-01.
- Khoá chống trùng MUST bền vững (BR-10); thời gian giữ và định dạng khoá đã chốt ở plan (giữ vô thời hạn cùng hồ sơ; 16-64 ký tự `[A-Za-z0-9_-]`, research B4).
- Đội 1 người, thời lượng 2 tuần; ưu tiên P1 trước.
