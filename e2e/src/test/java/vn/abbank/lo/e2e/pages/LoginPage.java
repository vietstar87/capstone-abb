package vn.abbank.lo.e2e.pages;

import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import vn.abbank.lo.e2e.support.E2eEnv;

/** Real Keycloak login (authorization code flow started by the SPA). */
public class LoginPage {

  private final Page page;

  public LoginPage(Page page) {
    this.page = page;
  }

  /** Opens the SPA, follows the redirect to Keycloak, signs in and waits for the shell to show the user name. */
  public void signIn(String username, String password) {
    page.navigate(E2eEnv.frontendUrl());
    page.locator("#username").fill(username);
    page.locator("#password").fill(password);
    page.locator("#kc-login").click();
    page.locator("[data-testid=user-name]").waitFor(new com.microsoft.playwright.Locator.WaitForOptions()
        .setState(WaitForSelectorState.VISIBLE).setTimeout(30_000));
  }

  public String shownUserName() {
    return page.locator("[data-testid=user-name]").innerText().trim();
  }

  public void signOut() {
    page.locator("[data-testid=logout-button]").click();
  }
}
