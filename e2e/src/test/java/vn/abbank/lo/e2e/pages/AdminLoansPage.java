package vn.abbank.lo.e2e.pages;

import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import vn.abbank.lo.e2e.support.E2eEnv;

/** Admin area of the SPA: Keycloak sign-in, all-loans table and failed-events table (selectors are data-testid). */
public class AdminLoansPage {

  private final Page page;

  public AdminLoansPage(Page page) {
    this.page = page;
  }

  public AdminLoansPage signIn(String username, String password) {
    page.navigate(E2eEnv.frontendUrl() + "/admin/loans");
    page.waitForSelector("#username");
    page.fill("#username", username);
    page.fill("#password", password);
    page.click("#kc-login");
    page.waitForSelector("[data-testid=admin-tab-loans]");
    return this;
  }

  public AdminLoansPage openLoans() {
    page.click("[data-testid=admin-tab-loans]");
    page.waitForSelector("[data-testid=aloans-table], [data-testid=aloans-empty]");
    return this;
  }

  public AdminLoansPage refreshLoans() {
    page.click("[data-testid=aloans-refresh]");
    page.waitForSelector("[data-testid=aloans-table]");
    return this;
  }

  public boolean hasLoanRow(String loanId) {
    return page.locator("[data-testid=aloan-row-" + loanId + "]").count() > 0;
  }

  public String statusOf(String loanId) {
    return page.locator("[data-testid=aloan-row-" + loanId + "] [data-testid=aloan-status]").innerText().strip();
  }

  public AdminLoansPage openFailedEvents() {
    page.click("[data-testid=admin-tab-failed]");
    page.waitForSelector("[data-testid=fe-table], [data-testid=fe-empty]");
    return this;
  }

  public AdminLoansPage refreshFailedEvents() {
    page.click("[data-testid=fe-refresh]");
    page.waitForSelector("[data-testid=fe-table]", new Page.WaitForSelectorOptions().setState(WaitForSelectorState.VISIBLE));
    return this;
  }

  /** The table shows the first 8 characters of the loan id. */
  public boolean failedEventListed(String loanId) {
    return page.locator("[data-testid=fe-table] tbody tr", new Page.LocatorOptions().setHasText(loanId.substring(0, 8))).count() > 0;
  }
}
