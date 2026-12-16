package vn.abbank.lo.notification.service;

import java.util.Map;

/**
 * Customer-facing Vietnamese texts. The reject text is built only from the fixed {@code rejectReasonCode} label:
 * never the score and never the officer's internal note (BR-09). Everything is a SIMULATED notification.
 */
public final class Messages {

  private static final String SIM = " (Thông báo giả lập - SIMULATED)";

  private static final Map<String, String> REJECT_LABELS = Map.of(
      "INSUFFICIENT_INCOME", "thu nhập chưa đáp ứng yêu cầu",
      "HIGH_DEBT_RATIO", "tỷ lệ nợ trên thu nhập quá cao",
      "INCOMPLETE_INFORMATION", "thông tin hồ sơ chưa đầy đủ",
      "POLICY", "không phù hợp chính sách cho vay",
      "OTHER", "lý do khác theo chính sách của ngân hàng");

  private Messages() {}

  public static String approved(java.util.UUID loanId) {
    return "Hồ sơ vay " + loanId + " đã được phê duyệt." + SIM;
  }

  public static String rejected(java.util.UUID loanId, String reasonCode) {
    return "Hồ sơ vay " + loanId + " chưa được chấp thuận: " + REJECT_LABELS.getOrDefault(reasonCode, REJECT_LABELS.get("OTHER")) + "." + SIM;
  }

  public static String disbursed(java.util.UUID loanId, long amount) {
    return "Khoản vay " + loanId + " đã được giải ngân " + amount + " VND." + SIM;
  }

  public static String compensated(java.util.UUID loanId) {
    return "Giải ngân khoản vay " + loanId + " không thành công và đã được hoàn tác. Hồ sơ vẫn ở trạng thái đã duyệt." + SIM;
  }

  public static String loanFailed(java.util.UUID loanId) {
    return "Hồ sơ vay " + loanId + " không xử lý được do lỗi hệ thống. Vui lòng thử gửi lại hồ sơ." + SIM;
  }
}
