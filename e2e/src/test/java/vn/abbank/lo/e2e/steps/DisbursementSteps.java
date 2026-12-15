package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.pages.NotificationsPage;
import vn.abbank.lo.e2e.support.LoanWorld;
import vn.abbank.lo.e2e.support.LoanWorld.Actor;
import vn.abbank.lo.e2e.support.PlaywrightSession;

/** US3: simulated disbursement, compensation and notifications (API and SPA). */
public class DisbursementSteps {

  private static final Map<String, Integer> UNREAD = new HashMap<>();

  // ------------------------------------------------------------ disbursement

  @Then("the disbursement of the loan of {string} reaches status {string} within 60 seconds")
  public void disbursementReaches(String owner, String status) {
    Actor a = LoanWorld.actor(owner);
    Awaitility.await("disbursement of " + a.loanId + " is " + status).atMost(LoanWorld.CAP).pollInterval(Duration.ofMillis(300))
        .until(() -> {
          Response r = LoanWorld.customerDisbursement(a.token, a.loanId);
          return r.statusCode() == 200 && status.equals(r.path("status"));
        });
  }

  @Then("the disbursement of the loan of {string} is flagged as simulated and carries the approved amount")
  public void disbursementSimulated(String owner) {
    Actor a = LoanWorld.actor(owner);
    Response r = LoanWorld.customerDisbursement(a.token, a.loanId);
    assertThat(r.<Boolean>path("simulated")).isTrue();
    assertThat(r.<Number>path("amount").longValue()).isEqualTo(LoanWorld.getLoan(a.token, a.loanId).<Number>path("amount").longValue());
    assertThat(LoanWorld.disbursementRecord(a.loanId).<String>path("loanId")).isEqualTo(a.loanId);
  }

  @Then("the loan of {string} is still APPROVED after the disbursement outcome")
  public void stillApproved(String owner) {
    Actor a = LoanWorld.actor(owner);
    assertThat(LoanWorld.getLoan(a.token, a.loanId).<String>path("status")).isEqualTo("APPROVED");
  }

  // ------------------------------------------------------------ notifications (API)

  @Then("the loan of {string} ends with exactly one {string} notification")
  public void exactlyOneNotification(String owner, String type) {
    String id = LoanWorld.actor(owner).loanId;
    Awaitility.await("notification " + type).atMost(LoanWorld.CAP).pollInterval(Duration.ofMillis(300))
        .until(() -> LoanWorld.notificationCount(id, type) >= 1);
    Awaitility.await("only one " + type).during(Duration.ofSeconds(4)).atMost(Duration.ofSeconds(20))
        .pollInterval(Duration.ofMillis(500)).until(() -> LoanWorld.notificationCount(id, type) == 1);
  }

  @Then("the loan of {string} has no {string} notification")
  public void noNotification(String owner, String type) {
    String id = LoanWorld.actor(owner).loanId;
    assertThat(LoanWorld.notificationCount(id, type)).isZero();
  }

  @Then("the notifications of the loan of {string} are all flagged as simulated")
  public void notificationsSimulated(String owner) {
    List<Map<String, Object>> list = LoanWorld.notificationsOfLoan(LoanWorld.actor(owner).loanId);
    assertThat(list).isNotEmpty().allSatisfy(n -> assertThat(n.get("simulated")).isEqualTo(true));
  }

  @When("{string} notes the unread notification count")
  public void noteUnread(String alias) {
    Actor a = LoanWorld.actor(alias);
    UNREAD.put(alias, LoanWorld.notifications(a.token).<Integer>path("unreadCount"));
  }

  @When("{string} marks the {string} notification of the loan of {string} as read")
  public void markRead(String alias, String type, String owner) {
    Actor a = LoanWorld.actor(alias);
    String loanId = LoanWorld.actor(owner).loanId;
    List<Map<String, Object>> items = LoanWorld.notifications(a.token).jsonPath().getList("items");
    String id = items.stream().filter(n -> loanId.equals(n.get("loanId")) && type.equals(n.get("type")))
        .map(n -> (String) n.get("id")).findFirst().orElseThrow(() -> new AssertionError("no " + type + " notification"));
    a.last = LoanWorld.markRead(a.token, id);
    assertThat(a.last.statusCode()).as(a.last.asString()).isEqualTo(200);
    assertThat(a.last.<String>path("readAt")).isNotNull();
  }

  @Then("the unread notification count of {string} is one lower than noted")
  public void unreadLower(String alias) {
    Actor a = LoanWorld.actor(alias);
    assertThat(LoanWorld.notifications(a.token).<Integer>path("unreadCount")).isEqualTo(UNREAD.get(alias) - 1);
  }

  @Then("the unread notification count of {string} reaches {int}")
  public void unreadReaches(String alias, int n) {
    Actor a = LoanWorld.actor(alias);
    Awaitility.await("unread count " + n).atMost(LoanWorld.CAP).pollInterval(Duration.ofMillis(300))
        .until(() -> LoanWorld.notifications(a.token).<Integer>path("unreadCount") == n);
  }

  @Then("{string} cannot mark a notification of {string} as read")
  public void cannotMarkForeign(String intruder, String owner) {
    Actor o = LoanWorld.actor(owner);
    int before = LoanWorld.notifications(o.token).<Integer>path("unreadCount");
    String foreign = LoanWorld.notifications(o.token).<String>path("items.find { it.readAt == null }.id");
    Response r = LoanWorld.markRead(LoanWorld.actor(intruder).token, foreign);
    assertThat(r.statusCode()).as(r.asString()).isIn(403, 404);
    assertThat(LoanWorld.notifications(o.token).<Integer>path("unreadCount")).isEqualTo(before);
  }

  // ------------------------------------------------------------ notifications (SPA)

  @When("the customer opens the notifications page in the SPA")
  public void openNotifications() {
    new NotificationsPage(PlaywrightSession.page()).open();
  }

  @Then("the SPA lists {int} notifications, all flagged as simulated, with {int} unread")
  public void spaLists(int items, int unread) {
    NotificationsPage p = new NotificationsPage(PlaywrightSession.page());
    Awaitility.await("SPA shows " + items + " notifications").atMost(LoanWorld.CAP).pollInterval(Duration.ofSeconds(1))
        .until(() -> p.listsItems(items));
    assertThat(p.simulatedChipCount()).isEqualTo(items);
    assertThat(p.simulatedNote()).contains("MÔ PHỎNG");
    assertThat(p.unreadCount()).isEqualTo(unread);
    assertThat(p.badgeText()).isEqualTo(String.valueOf(unread));
  }

  @When("the customer marks the {string} notification as read in the SPA")
  public void spaMarkRead(String typeLabel) {
    new NotificationsPage(PlaywrightSession.page()).markFirstUnreadRead(typeLabel);
  }

  @Then("the SPA shows {int} unread notification and the navigation badge shows {string}")
  public void spaUnread(int unread, String badge) {
    NotificationsPage p = new NotificationsPage(PlaywrightSession.page());
    Awaitility.await("unread count in SPA").atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
        .until(() -> p.unreadCount() == unread && p.badgeText().equals(badge));
    assertThat(p.navAccessibleName()).contains(unread + " thông báo chưa đọc");
  }
}
