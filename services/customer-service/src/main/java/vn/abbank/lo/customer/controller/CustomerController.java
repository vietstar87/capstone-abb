package vn.abbank.lo.customer.controller;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.customer.repository.CustomerRepository.CustomerRow;
import vn.abbank.lo.customer.service.CustomerService;
import vn.abbank.lo.customer.service.CustomerService.Eligibility;

@RestController
public class CustomerController {

  public record CustomerProfile(UUID id, String fullName, String email, String phone, boolean active) {
    static CustomerProfile of(CustomerRow r) {
      return new CustomerProfile(r.id(), r.fullName(), r.email(), r.phone(), r.active());
    }
  }

  private final CustomerService service;

  public CustomerController(CustomerService service) {
    this.service = service;
  }

  @GetMapping("/api/v1/customers/me")
  @PreAuthorize("hasRole('CUSTOMER')")
  public CustomerProfile me(@AuthenticationPrincipal Jwt jwt) {
    return CustomerProfile.of(service.me(parse(jwt.getSubject())));
  }

  /** Caller allowlist (azp=loan-service-client) is enforced by the internal filter chain via application.yml. */
  @GetMapping("/internal/customers/{sub}/eligibility")
  public Eligibility eligibility(@PathVariable String sub) {
    return service.eligibility(parse(sub));
  }

  private static UUID parse(String sub) {
    try {
      return UUID.fromString(sub);
    } catch (IllegalArgumentException e) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mã khách hàng không hợp lệ");
    }
  }
}
