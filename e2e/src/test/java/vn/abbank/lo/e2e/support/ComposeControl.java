package vn.abbank.lo.e2e.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;

/** Drives the real Docker Compose stack as an OS process (no Docker SDK, no database writes). */
public final class ComposeControl {

  private static final ObjectMapper JSON = new ObjectMapper();

  private ComposeControl() {}

  public record Result(int exit, String output) {}

  public static Result compose(Duration timeout, String... args) {
    List<String> cmd = new ArrayList<>(List.of("docker", "compose", "-f", E2eEnv.composeFile()));
    cmd.addAll(List.of(args));
    return run(timeout, cmd, null);
  }

  private static Result run(Duration timeout, List<String> cmd, String stdin) {
    try {
      ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
      Process p = pb.start();
      if (stdin != null) {
        p.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
      }
      p.getOutputStream().close();
      // read before waitFor so a full pipe never blocks the child
      java.util.concurrent.CompletableFuture<String> out = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
        try {
          return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
          return "";
        }
      });
      if (!p.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
        p.destroyForcibly();
        throw new IllegalStateException("timeout running " + String.join(" ", cmd));
      }
      return new Result(p.exitValue(), out.get(10, TimeUnit.SECONDS));
    } catch (Exception e) {
      if (e instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new IllegalStateException("cannot run " + String.join(" ", cmd), e);
    }
  }

  /** service -> "state/health" taken from {@code docker compose ps --all --format json} (NDJSON or array). */
  public static Map<String, String> status() {
    Result r = compose(Duration.ofSeconds(60), "ps", "--all", "--format", "json");
    Map<String, String> out = new LinkedHashMap<>();
    try {
      String text = r.output().strip();
      List<JsonNode> nodes = new ArrayList<>();
      if (text.startsWith("[")) {
        JSON.readTree(text).forEach(nodes::add);
      } else {
        for (String line : text.split("\n")) {
          if (line.strip().startsWith("{")) {
            nodes.add(JSON.readTree(line));
          }
        }
      }
      for (JsonNode n : nodes) {
        out.put(n.path("Service").asText(), n.path("State").asText() + "/" + n.path("Health").asText() + "/exit=" + n.path("ExitCode").asInt());
      }
    } catch (IOException e) {
      throw new IllegalStateException("cannot parse compose ps: " + r.output(), e);
    }
    return out;
  }

  /** Long-running services must be running+healthy; one-shot init jobs must have exited 0. */
  public static List<String> unhealthy() {
    List<String> bad = new ArrayList<>();
    status().forEach((svc, st) -> {
      boolean oneShot = svc.endsWith("-init");
      boolean ok = oneShot ? st.startsWith("exited/") && st.endsWith("exit=0") : st.startsWith("running/healthy");
      if (!ok) {
        bad.add(svc + "=" + st);
      }
    });
    return bad;
  }

  public static void stop(String service) {
    Result r = compose(Duration.ofSeconds(120), "stop", service);
    if (r.exit() != 0) {
      throw new IllegalStateException("stop " + service + ": " + r.output());
    }
  }

  /** Starts the service and waits until its healthcheck passes. */
  public static void start(String service) {
    Result r = compose(Duration.ofSeconds(120), "start", service);
    if (r.exit() != 0) {
      throw new IllegalStateException("start " + service + ": " + r.output());
    }
    awaitHealthy(service, Duration.ofSeconds(180));
  }

  public static void awaitHealthy(String service, Duration cap) {
    Awaitility.await(service + " healthy").atMost(cap).pollInterval(Duration.ofSeconds(2))
        .until(() -> {
          String st = status().get(service);
          return st != null && st.startsWith("running/healthy");
        });
  }

  /** {@code down} without {@code -v}: containers and network go, named volumes (data) stay. */
  public static void down() {
    Result r = compose(Duration.ofSeconds(240), "down");
    if (r.exit() != 0) {
      throw new IllegalStateException("down: " + r.output());
    }
  }

  public static void upAndWait() {
    Result r = compose(Duration.ofSeconds(600), "up", "-d", "--wait", "--wait-timeout", "420");
    if (r.exit() != 0) {
      throw new IllegalStateException("up --wait: " + r.output());
    }
  }

  public static String logs(String service) {
    return compose(Duration.ofSeconds(60), "logs", "--no-color", service).output();
  }

  /** Runs psql inside the postgres container as the given role; read-only probes only. */
  public static Result psql(String user, String password, String database, String sql) {
    List<String> cmd = new ArrayList<>(List.of("docker", "compose", "-f", E2eEnv.composeFile(), "exec", "-T",
        "-e", "PGPASSWORD=" + password, "postgres", "psql", "-h", "localhost", "-U", user, "-d", database,
        "-v", "ON_ERROR_STOP=1", "-tA", "-c", sql));
    return run(Duration.ofSeconds(30), cmd, null);
  }
}
