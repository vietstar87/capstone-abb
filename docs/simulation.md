# Thành phần mô phỏng (SIMULATED)

Hệ thống này là bài tập capstone. Ba thành phần dưới đây là **mô phỏng**; không có tiền thật, thư thật hay mô hình tín dụng thật.
Mỗi thành phần được ghi nhãn trong mã (comment `SIMULATED`) và trong nội dung hiển thị cho người dùng.

| Thành phần | Mô phỏng gì | Nhãn trong mã | Nhãn người dùng thấy |
|---|---|---|---|
| Chấm điểm tín dụng (`scoring-service`) | Công thức xác định v1, chỉ dùng số nguyên: `300 + ratioPoints + incomePoints + termPoints`; band ELIGIBLE ≥ 700, REVIEW 500–699, NOT_ELIGIBLE < 500 (`research.md` A1) | `ScoringRules`, `Band`, `LoanApplicationsConsumer` | Officer/Admin thấy điểm và band; khách hàng không bao giờ thấy điểm (BR-08) |
| Giải ngân (`disbursement-service`) | Không chuyển tiền; ghi bản ghi `disbursement` rồi phát `DisbursementSucceeded` | `DisbursementService`, `CompensationService` | `label` = "Giải ngân giả lập (SIMULATED), không có chuyển tiền thật" |
| Kênh thông báo (`notification-service`) | Không gửi email/SMS; ghi vào hộp thư trong ứng dụng và log | `SimulatedChannel`, `Messages` | Mọi nội dung kết thúc bằng "(Thông báo giả lập - SIMULATED)"; API trả `simulated: true` |

## Công tắc ép lỗi

Chỉ hoạt động khi Spring profile `sim` bật (Compose bật `SPRING_PROFILES_ACTIVE=sim`). Không có profile `sim` thì công tắc không tồn tại.

| Số tiền vay (VND) | Điều kiện | Kết quả |
|---|---|---|
| `amount % 1000 == 666` | Giải ngân mô phỏng thất bại | `DisbursementFailed` → bù trừ → `DisbursementCompensated`; hồ sơ giữ nguyên `APPROVED` (BR-15, BR-16) |
| `amount % 1000 == 999` | Chấm điểm thất bại vĩnh viễn | Thử lại có giới hạn, rồi bản ghi vào `loan-applications.DLT`, `ScoringFailed`, hồ sơ `FAILED` đúng một lần, một thông báo (BR-14) |

Ví dụ nhanh: `50000666` (bù trừ giải ngân), `50000999` (chấm điểm hỏng). Quy trình kiểm chứng: `specs/001-loan-origination/quickstart.md`.
