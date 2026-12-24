package vn.abbank.lo.e2e.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

/** Customer notification list with unread count, "Mô phỏng" chips and mark-as-read buttons. */
public class NotificationsPage {

  private static final double WAIT_MS = 30_000;

  private final Page page;

  public NotificationsPage(Page page) {
    this.page = page;
  }

  private Locator byId(String testId) {
    return page.locator("[data-testid='" + testId + "']");
  }

  public void open() {
    byId("nav-notifications").click();
    page.locator("[data-testid=notif-list], [data-testid=notif-empty]")
        .first().waitFor(new Locator.WaitForOptions().setTimeout(WAIT_MS));
  }

  /** Reloads the list (navigation click) until it shows {@code count} items; used inside Awaitility. */
  public boolean listsItems(int count) {
    byId("nav-customer").click();
    open();
    return page.locator("[data-testid^='notif-item-']").count() == count;
  }

  public int unreadCount() {
    String text = byId("notif-unread-count").innerText();
    return Integer.parseInt(text.replaceAll("\\D+", ""));
  }

  public int itemCount() {
    return page.locator("[data-testid^='notif-item-']").count();
  }

  public int simulatedChipCount() {
    return page.locator("[data-testid=notif-simulated-chip]").count();
  }

  public String simulatedNote() {
    return byId("notif-simulated-note").innerText().trim();
  }

  /** Marks the first unread item as read (button inside the item whose title contains {@code typeLabel}). */
  public void markFirstUnreadRead(String typeLabel) {
    Locator item = page.locator("[data-testid^='notif-item-']").filter(new Locator.FilterOptions().setHasText(typeLabel))
        .filter(new Locator.FilterOptions().setHas(page.locator("[data-testid=notif-unread-chip]"))).first();
    item.locator("button[data-testid^='notif-read-']").click();
  }

  public String badgeText() {
    Locator badge = byId("nav-notifications-badge");
    return badge.count() == 0 ? "" : badge.innerText().trim();
  }

  public String navAccessibleName() {
    return byId("nav-notifications").getAttribute("aria-label");
  }
}
