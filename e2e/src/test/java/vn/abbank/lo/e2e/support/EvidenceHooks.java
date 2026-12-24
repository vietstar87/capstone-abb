package vn.abbank.lo.e2e.support;

import io.cucumber.java.After;
import io.cucumber.java.Scenario;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * On a failed scenario, keeps evidence under e2e/target/evidence/<scenario>/: container logs (and, through
 * {@link PlaywrightSession}, screenshots and traces). REST request/response logging is attached by the steps via
 * {@link #note(String)}. Evidence is never required for a pass.
 */
public class EvidenceHooks {

  private static final ThreadLocal<StringBuilder> NOTES = ThreadLocal.withInitial(StringBuilder::new);
  private static final List<String> SERVICES = List.of(
      "customer-service", "loan-service", "scoring-service", "approval-service",
      "disbursement-service", "notification-service", "admin-service", "keycloak", "kafka");

  public static void note(String line) {
    NOTES.get().append(line).append('\n');
  }

  @After(order = 100)
  public void collect(Scenario scenario) {
    StringBuilder notes = NOTES.get();
    try {
      if (scenario.isFailed()) {
        Path dir = Path.of("target/evidence").resolve(scenario.getName().replaceAll("[^A-Za-z0-9._-]+", "_"));
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("rest.log"), notes.toString(), StandardCharsets.UTF_8);
        for (String svc : SERVICES) {
          Process p = new ProcessBuilder("docker", "compose", "-f", E2eEnv.composeFile(), "logs", "--no-color", "--tail", "400", svc)
              .redirectErrorStream(true).redirectOutput(dir.resolve(svc + ".log").toFile()).start();
          p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS);
        }
        PlaywrightSession.saveEvidence(dir);
      }
    } catch (IOException | InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      notes.setLength(0);
    }
  }
}
