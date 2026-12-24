package vn.abbank.lo.e2e.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;

/** Officer queue and decision dialog ("Hàng chờ duyệt hồ sơ"). */
public class ApprovalQueuePage {

  private static final double WAIT_MS = 30_000;

  private final Page page;

  public ApprovalQueuePage(Page page) {
    this.page = page;
  }

  private Locator byId(String testId) {
    return page.locator("[data-testid='" + testId + "']");
  }

  public void open() {
    byId("nav-staff").click();
    page.locator("[data-testid=queue-table], [data-testid=queue-empty]")
        .first().waitFor(new Locator.WaitForOptions().setTimeout(WAIT_MS));
  }

  public void refresh() {
    byId("queue-refresh-button").click();
    page.locator("[data-testid=queue-table], [data-testid=queue-empty]")
        .first().waitFor(new Locator.WaitForOptions().setTimeout(WAIT_MS));
  }

  public void awaitRow(String loanId) {
    byId("queue-row-" + loanId).waitFor(new Locator.WaitForOptions().setTimeout(WAIT_MS));
  }

  public void awaitRowGone(String loanId) {
    byId("queue-row-" + loanId).waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.DETACHED).setTimeout(WAIT_MS));
  }

  public String scoreOf(String loanId) {
    return byId("queue-row-" + loanId).locator("[data-testid=queue-score]").innerText().trim();
  }

  public String bandOf(String loanId) {
    return byId("queue-row-" + loanId).locator("[data-testid=queue-band]").innerText().trim();
  }

  public void openDecision(String loanId) {
    byId("queue-decide-" + loanId).click();
    byId("decision-dialog").waitFor();
  }

  public void approve(String loanId) {
    openDecision(loanId);
    byId("decision-outcome-approved").check();
    confirm();
  }

  public void chooseReject() {
    byId("decision-outcome-rejected").check();
  }

  public void chooseReason(String label) {
    byId("decision-reason-select").selectOption(new com.microsoft.playwright.options.SelectOption().setLabel(label));
  }

  public void confirm() {
    byId("decision-confirm-button").click();
  }

  public boolean reasonErrorVisible() {
    return byId("decision-reason-error").isVisible();
  }

  public boolean dialogVisible() {
    return byId("decision-dialog").isVisible();
  }

  public String notice() {
    byId("queue-notice").waitFor(new Locator.WaitForOptions().setTimeout(WAIT_MS));
    return byId("queue-notice").innerText().trim();
  }
}
