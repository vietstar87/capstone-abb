package vn.abbank.lo.disbursement.controller;

import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.disbursement.model.DisbursementView;
import vn.abbank.lo.disbursement.service.DisbursementQueryService;

@RestController
public class DisbursementController {

  private final DisbursementQueryService disbursements;

  public DisbursementController(DisbursementQueryService disbursements) {
    this.disbursements = disbursements;
  }

  @GetMapping("/api/v1/disbursements")
  @PreAuthorize("hasRole('CUSTOMER')")
  public DisbursementView mine(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID loanId) {
    return disbursements.forCustomer(loanId, UUID.fromString(jwt.getSubject()));
  }

  @GetMapping("/internal/disbursements/{loanId}")
  public DisbursementView internal(@PathVariable UUID loanId) {
    return disbursements.any(loanId);
  }
}
