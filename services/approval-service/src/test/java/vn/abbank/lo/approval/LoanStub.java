package vn.abbank.lo.approval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-test Loan service implementing exactly POST /internal/loans/status of contracts/openapi/loan-service.yaml:
 * bearer token with azp=approval-service-client and aud loan-service, body {loanIds[]} (non-empty), answer
 * [{loanId,status}] for the loans it knows. Can be stopped and restarted on the same port.
 */
final class LoanStub {

  private static final ObjectMapper M = new ObjectMapper();

  private final int port;
  private final Map<UUID, String> statuses = new ConcurrentHashMap<>();
  final AtomicInteger calls = new AtomicInteger();
  private volatile HttpServer server;

  LoanStub() {
    try (ServerSocket s = new ServerSocket(0)) {
      port = s.getLocalPort();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    start();
  }

  String baseUrl() {
    return "http://localhost:" + port;
  }

  void set(UUID loanId, String status) {
    statuses.put(loanId, status);
  }

  synchronized void start() {
    if (server != null) {
      return;
    }
    try {
      HttpServer s = HttpServer.create(new InetSocketAddress(port), 0);
      s.createContext("/internal/loans/status", this::handle);
      s.start();
      server = s;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized void stop() {
    if (server != null) {
      server.stop(0);
      server = null;
    }
  }

  private void handle(HttpExchange ex) throws IOException {
    calls.incrementAndGet();
    try {
      if (!"POST".equals(ex.getRequestMethod())) {
        reply(ex, 405, "{\"code\":\"METHOD_NOT_ALLOWED\"}");
        return;
      }
      String auth = ex.getRequestHeaders().getFirst("Authorization");
      if (auth == null || !auth.startsWith("Bearer ") || !callerIsApproval(auth.substring(7))) {
        reply(ex, 403, "{\"code\":\"FORBIDDEN\"}");
        return;
      }
      JsonNode body = M.readTree(ex.getRequestBody());
      JsonNode ids = body.get("loanIds");
      if (ids == null || !ids.isArray() || ids.isEmpty()) {
        reply(ex, 400, "{\"code\":\"VALIDATION_FAILED\"}");
        return;
      }
      ArrayNode out = M.createArrayNode();
      for (JsonNode id : ids) {
        String status = statuses.get(UUID.fromString(id.asText()));
        if (status != null) {
          out.addObject().put("loanId", id.asText()).put("status", status);
        }
      }
      reply(ex, 200, M.writeValueAsString(out));
    } catch (RuntimeException e) {
      reply(ex, 400, "{\"code\":\"VALIDATION_FAILED\"}");
    }
  }

  private static boolean callerIsApproval(String jwt) {
    try {
      JsonNode p = M.readTree(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
      boolean aud = false;
      JsonNode a = p.get("aud");
      if (a != null) {
        if (a.isArray()) {
          for (JsonNode n : a) {
            aud |= "loan-service".equals(n.asText());
          }
        } else {
          aud = "loan-service".equals(a.asText());
        }
      }
      return aud && "approval-service-client".equals(p.path("azp").asText());
    } catch (IOException | RuntimeException e) {
      return false;
    }
  }

  private static void reply(HttpExchange ex, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().add("Content-Type", "application/json");
    ex.sendResponseHeaders(status, bytes.length);
    try (var os = ex.getResponseBody()) {
      os.write(bytes);
    }
  }
}
