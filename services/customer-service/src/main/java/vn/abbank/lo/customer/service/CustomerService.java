package vn.abbank.lo.customer.service;

import vn.abbank.lo.customer.repository.CustomerRepository;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.keycloak.KeycloakAdminClient;
import vn.abbank.lo.common.resilience.ResilienceConfig.ResilientCaller;
import vn.abbank.lo.customer.dto.CustomerRow;
import vn.abbank.lo.customer.model.Customer;

/**
 * Customer identity lives in Keycloak; this service keeps a just-in-time copy (data-model.md customer.id) and
 * answers eligibility. Keycloak is read on every call (no cache) so a disable takes effect at once; when Keycloak
 * cannot answer, the answer is 503, never "eligible".
 */
@Service
public class CustomerService {

  private static final Logger log = LoggerFactory.getLogger(CustomerService.class);

  public record Eligibility(boolean exists, boolean active, UUID customerId) {}

  private final KeycloakAdminClient keycloak;
  private final ResilientCaller caller;
  private final CustomerRepository repository;

  public CustomerService(KeycloakAdminClient keycloak, ResilientCaller caller, CustomerRepository repository) {
    this.keycloak = keycloak;
    this.caller = caller;
    this.repository = repository;
  }

  /** Profile of the caller; creates/refreshes the local row. */
  public CustomerRow me(UUID sub) {
    return sync(sub).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy khách hàng"));
  }

  public Eligibility eligibility(UUID sub) {
    return sync(sub).map(c -> new Eligibility(true, c.active(), sub)).orElseGet(() -> new Eligibility(false, false, sub));
  }

  private Optional<CustomerRow> sync(UUID sub) {
    Optional<JsonNode> user = fetch(sub);
    if (user.isEmpty()) {
      return Optional.empty();
    }
    JsonNode u = user.get();
    boolean enabled = u.path("enabled").asBoolean(false);
    Customer c = repository.upsert(sub, fullName(u), text(u, "email"), phone(u), enabled);
    return Optional.of(new CustomerRow(c.getId(), c.getFullName(), c.getEmail(), c.getPhone(), c.isActive()));
  }

  private Optional<JsonNode> fetch(UUID sub) {
    try {
      // 404 is a legitimate answer (customer does not exist), so it must not count as a breaker failure.
      return caller.call("keycloak", () -> {
        try {
          return Optional.of(keycloak.getUser(sub.toString()));
        } catch (HttpClientErrorException.NotFound e) {
          return Optional.<JsonNode>empty();
        }
      });
    } catch (CallNotPermittedException | RestClientException e) {
      log.warn("keycloak unavailable for eligibility: {}", e.toString());
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
          "Hệ thống danh tính tạm thời không phản hồi, vui lòng thử lại sau");
    }
  }

  private static String fullName(JsonNode u) {
    String name = (text(u, "firstName") == null ? "" : text(u, "firstName"))
        + " " + (text(u, "lastName") == null ? "" : text(u, "lastName"));
    name = name.trim();
    if (!name.isEmpty()) {
      return name;
    }
    String username = text(u, "username");
    return username == null ? "(không tên)" : username;
  }

  private static String phone(JsonNode u) {
    JsonNode p = u.path("attributes").path("phone");
    if (p.isArray() && !p.isEmpty()) {
      return p.get(0).asText(null);
    }
    return p.isTextual() ? p.asText() : null;
  }

  private static String text(JsonNode n, String field) {
    JsonNode v = n.get(field);
    return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText();
  }
}
