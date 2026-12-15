package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Page;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.List;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.pages.LoginPage;
import vn.abbank.lo.e2e.pages.SubmitLoanPage;
import vn.abbank.lo.e2e.support.LoanWorld;
import vn.abbank.lo.e2e.support.LoanWorld.Actor;
import vn.abbank.lo.e2e.support.PlaywrightSession;

/** SPA steps of US1 (login, submit by mouse and by keyboard, ARIA) shared by the other UI stories. */
public class LoanUiSteps {

  private static Page page() {
    return PlaywrightSession.page();
  }

  @When("{string} signs in to the SPA through the Keycloak login page")
  public void signIn(String alias) {
    Actor a = LoanWorld.actor(alias);
    LoginPage login = new LoginPage(page());
    login.signIn(a.user.username(), a.user.password());
    assertThat(login.shownUserName()).as("shell shows the signed-in user").contains(a.user.username());
  }

  // ------------------------------------------------------------ submit with the mouse

  @When("the customer opens the new loan form from the navigation and submits {long} VND over {int} months with monthly income {long} VND")
  public void submitWithMouse(long amount, int term, long income) {
    SubmitLoanPage form = new SubmitLoanPage(page());
    form.openFromNavigation();
    form.fill(amount, term, LoanWorld.VALID_PURPOSE, income);
    form.submit();
  }

  @Then("the SPA shows the detail of a new loan whose status becomes {string}")
  public void detailShowsStatus(String label) {
    SubmitLoanPage form = new SubmitLoanPage(page());
    form.awaitDetail();
    assertThat(form.urlPath()).matches("/customer/loans/[0-9a-f-]{36}");
    String shownId = form.loanIdOnDetail();
    Awaitility.await("loan status label " + label).atMost(LoanWorld.CAP).pollInterval(Duration.ofSeconds(1))
        .until(() -> form.listShows(label));
    form.openFirstLoanFromList();
    assertThat(form.statusLabel()).isEqualTo(label);
    assertThat(form.loanIdOnDetail()).isEqualTo(shownId);
  }

  @Then("the loan shown by the SPA is the only loan of {string} in the API and is not scored for the customer")
  public void spaLoanMatchesApi(String alias) {
    Actor a = LoanWorld.actor(alias);
    SubmitLoanPage form = new SubmitLoanPage(page());
    String shown = form.loanIdOnDetail();
    List<String> ids = LoanWorld.listLoans(a.token).path("id");
    assertThat(ids).containsExactly(shown);
    assertThat(page().content()).doesNotContainIgnoringCase("điểm tín dụng");
  }

  // ------------------------------------------------------------ validation messages

  @When("the customer submits an empty loan form from the navigation")
  public void submitEmpty() {
    SubmitLoanPage form = new SubmitLoanPage(page());
    form.openFromNavigation();
    form.submit();
  }

  @Then("every loan field is flagged invalid with a visible message")
  public void everyFieldFlagged() {
    SubmitLoanPage form = new SubmitLoanPage(page());
    for (String id : SubmitLoanPage.FIELD_TEST_IDS) {
      assertThat(form.attribute(id, "aria-invalid")).as("aria-invalid of " + id).isEqualTo("true");
    }
    for (String err : List.of("loan-amount-error", "loan-term-error", "loan-purpose-error", "loan-income-error")) {
      assertThat(form.isVisible(err)).as(err).isTrue();
      assertThat(form.text(err)).isNotBlank();
    }
  }

  @When("the customer submits {long} VND over {int} months with monthly income {long} VND from the new loan form")
  public void submitFromNewForm(long amount, int term, long income) {
    SubmitLoanPage form = new SubmitLoanPage(page());
    form.openFromNavigation();
    form.fill(amount, term, LoanWorld.VALID_PURPOSE, income);
    form.submit();
  }

  @Then("the amount field shows an error and no loan exists for {string}")
  public void amountError(String alias) {
    SubmitLoanPage form = new SubmitLoanPage(page());
    assertThat(form.isVisible("loan-amount-error")).isTrue();
    assertThat(form.urlPath()).isEqualTo("/customer/loans/new");
    assertThat(LoanWorld.listLoans(LoanWorld.actor(alias).token).<List<Object>>path("$")).isEmpty();
  }

  // ------------------------------------------------------------ keyboard only

  @When("the customer reaches the new loan form and submits {long} VND over {int} months with monthly income {long} VND using only the keyboard")
  public void submitKeyboardOnly(long amount, int term, long income) {
    SubmitLoanPage form = new SubmitLoanPage(page());
    form.openFormByKeyboard();
    form.fillByKeyboard(amount, term, LoanWorld.VALID_PURPOSE, income);
    form.submitByKeyboard();
  }

  // ------------------------------------------------------------ ARIA

  @When("the customer opens the new loan form from the navigation")
  public void openForm() {
    new SubmitLoanPage(page()).openFromNavigation();
  }

  @Then("each loan field is reachable by its visible label and described by its hint")
  public void fieldsLabelled() {
    SubmitLoanPage form = new SubmitLoanPage(page());
    for (int i = 0; i < SubmitLoanPage.FIELD_TEST_IDS.size(); i++) {
      String id = SubmitLoanPage.FIELD_TEST_IDS.get(i);
      String label = SubmitLoanPage.FIELD_LABELS.get(i);
      assertThat(form.accessibleLabelOf(id)).as("label element of " + id).isEqualTo(label);
      assertThat(form.controlsFoundByLabel(label)).as("controls resolved by label '" + label + "'").isEqualTo(1);
      assertThat(form.attribute(id, "required")).as("required on " + id).isNotNull();
      assertThat(form.describedByTexts(id)).as("hint text referenced by aria-describedby of " + id).isNotEmpty()
          .allSatisfy(t -> assertThat(t).isNotBlank());
    }
    assertThat(form.formAccessibleName()).isEqualTo("Gửi hồ sơ vay");
  }

  @Then("the invalid amount field exposes aria-invalid and an alert region names the problem after a failed submit")
  public void ariaAfterFailure() {
    SubmitLoanPage form = new SubmitLoanPage(page());
    form.fill(1_000, 24, LoanWorld.VALID_PURPOSE, 20_000_000);
    form.submit();
    assertThat(form.attribute("loan-amount-input", "aria-invalid")).isEqualTo("true");
    assertThat(form.describedByTexts("loan-amount-input")).anyMatch(t -> t.contains("tối thiểu"));
    assertThat(form.attribute("loan-term-input", "aria-invalid")).isNotEqualTo("true");
  }
}
