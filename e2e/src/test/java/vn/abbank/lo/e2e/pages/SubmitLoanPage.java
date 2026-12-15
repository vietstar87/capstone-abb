package vn.abbank.lo.e2e.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import java.util.ArrayList;
import java.util.List;

/** The "Gửi hồ sơ vay" form and the loan list/detail screens reached from it. */
public class SubmitLoanPage {

  public static final List<String> FIELD_TEST_IDS =
      List.of("loan-amount-input", "loan-term-input", "loan-purpose-input", "loan-income-input");
  public static final List<String> FIELD_LABELS =
      List.of("Số tiền vay (VND)", "Kỳ hạn (tháng)", "Mục đích vay", "Thu nhập hàng tháng (VND)");

  private final Page page;

  public SubmitLoanPage(Page page) {
    this.page = page;
  }

  private Locator byId(String testId) {
    return page.locator("[data-testid=" + testId + "]");
  }

  // ------------------------------------------------------------ mouse flow

  public void openFromNavigation() {
    byId("nav-customer").click();
    byId("loan-new-link").click();
    byId("loan-form").waitFor();
  }

  public void fill(long amount, int term, String purpose, long income) {
    byId("loan-amount-input").fill(String.valueOf(amount));
    byId("loan-term-input").fill(String.valueOf(term));
    byId("loan-purpose-input").fill(purpose);
    byId("loan-income-input").fill(String.valueOf(income));
  }

  public void submit() {
    byId("loan-submit-button").click();
  }

  // ------------------------------------------------------------ keyboard flow (no pointer events at all)

  /** Moves focus with Tab until the element with the data-testid is focused (fails after 60 presses). */
  public void tabTo(String testId) {
    for (int i = 0; i < 60; i++) {
      String active = (String) page.evaluate("document.activeElement && document.activeElement.getAttribute('data-testid')");
      if (testId.equals(active)) {
        return;
      }
      page.keyboard().press("Tab");
    }
    throw new AssertionError("keyboard focus never reached " + testId);
  }

  public void openFormByKeyboard() {
    tabTo("nav-customer");
    page.keyboard().press("Enter");
    tabTo("loan-new-link");
    page.keyboard().press("Enter");
    byId("loan-form").waitFor();
  }

  public void fillByKeyboard(long amount, int term, String purpose, long income) {
    tabTo("loan-amount-input");
    page.keyboard().type(String.valueOf(amount));
    page.keyboard().press("Tab");
    page.keyboard().type(String.valueOf(term));
    page.keyboard().press("Tab");
    page.keyboard().type(purpose);
    page.keyboard().press("Tab");
    page.keyboard().type(String.valueOf(income));
  }

  public void submitByKeyboard() {
    tabTo("loan-submit-button");
    page.keyboard().press("Enter");
  }

  // ------------------------------------------------------------ result

  public void awaitDetail() {
    byId("loan-status").waitFor();
  }

  public String loanIdOnDetail() {
    byId("loan-id").waitFor();
    return byId("loan-id").innerText().replace("Mã hồ sơ:", "").trim();
  }

  public String statusLabel() {
    return byId("loan-status").innerText().trim();
  }

  /** Re-opens the list through the navigation (in-app, tokens stay in memory) and compares the first row's status. */
  public boolean listShows(String expected) {
    byId("nav-customer").click();
    byId("loan-table").waitFor();
    return expected.equals(byId("loan-table").locator("[data-testid=loan-status]").first().innerText().trim());
  }

  public void openFirstLoanFromList() {
    byId("loan-table").locator("a").first().click();
    byId("loan-id").waitFor();
  }

  public String urlPath() {
    return java.net.URI.create(page.url()).getPath();
  }

  // ------------------------------------------------------------ accessibility

  public String accessibleLabelOf(String testId) {
    Locator input = byId(testId);
    String id = input.getAttribute("id");
    Locator label = page.locator("label[for=" + id + "]");
    return label.count() == 1 ? label.innerText().trim() : null;
  }

  public int controlsFoundByLabel(String label) {
    return page.getByLabel(label, new Page.GetByLabelOptions().setExact(true)).count();
  }

  /** Text of every element referenced by aria-describedby of the control; fails when a referenced id is missing. */
  public List<String> describedByTexts(String testId) {
    String ids = byId(testId).getAttribute("aria-describedby");
    List<String> out = new ArrayList<>();
    if (ids == null) {
      return out;
    }
    for (String ref : ids.trim().split("\\s+")) {
      Locator target = page.locator("[id='" + ref + "']");
      if (target.count() == 1) {
        out.add(target.innerText().trim());
      } else if (!ref.endsWith("-err")) {
        throw new AssertionError("aria-describedby of " + testId + " points to missing #" + ref);
      }
    }
    return out;
  }

  public String attribute(String testId, String name) {
    return byId(testId).getAttribute(name);
  }

  public String formAccessibleName() {
    String labelledBy = byId("loan-form").getAttribute("aria-labelledby");
    return page.locator("[id='" + labelledBy + "']").innerText().trim();
  }

  public String focusedTestId() {
    return (String) page.evaluate("document.activeElement && document.activeElement.getAttribute('data-testid')");
  }

  public boolean isVisible(String testId) {
    return byId(testId).isVisible();
  }

  public String text(String testId) {
    return byId(testId).innerText().trim();
  }

  public String roleOf(String testId) {
    return byId(testId).getAttribute("role");
  }
}
