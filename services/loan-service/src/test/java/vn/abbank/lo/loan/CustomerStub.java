package vn.abbank.lo.loan;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Plain JDK HTTP server playing Customer's {@code GET /internal/customers/{sub}/eligibility} (contract response). */
public final class CustomerStub {

  public enum Mode { ACTIVE, INACTIVE, DOWN }

  private static final CustomerStub INSTANCE = new CustomerStub();

  public static CustomerStub get() {
    return INSTANCE;
  }

  private final HttpServer server;
  private volatile Mode mode = Mode.ACTIVE;
  private final AtomicInteger calls = new AtomicInteger();
  private volatile boolean sawBearer = true;

  private CustomerStub() {
    try {
      server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    server.setExecutor(Executors.newFixedThreadPool(8));
    server.createContext("/internal/customers/", ex -> {
      calls.incrementAndGet();
      String auth = ex.getRequestHeaders().getFirst("Authorization");
      if (auth == null || !auth.startsWith("Bearer ") || auth.length() < 40) {
        sawBearer = false;
      }
      String[] parts = ex.getRequestURI().getPath().split("/");
      String sub = parts[3];
      Mode m = mode;
      int status = m == Mode.DOWN ? 503 : 200;
      String body = m == Mode.DOWN ? "{\"code\":\"INTERNAL_ERROR\"}"
          : "{\"exists\":true,\"active\":" + (m == Mode.ACTIVE) + ",\"customerId\":\"" + sub + "\"}";
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("Content-Type", "application/json");
      ex.sendResponseHeaders(status, bytes.length);
      ex.getResponseBody().write(bytes);
      ex.close();
    });
    server.start();
  }

  public String baseUrl() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  public void reset() {
    mode = Mode.ACTIVE;
    calls.set(0);
    sawBearer = true;
  }

  public void mode(Mode m) {
    mode = m;
  }

  public int calls() {
    return calls.get();
  }

  public boolean everyCallCarriedAServiceToken() {
    return sawBearer;
  }
}
