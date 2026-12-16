package vn.abbank.lo.loan.controller;

import vn.abbank.lo.loan.dto.SubmitLoanRequest;
import vn.abbank.lo.loan.dto.LoanView;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.loan.service.CancelLoanService;
import vn.abbank.lo.loan.service.LoanQueryService;
import vn.abbank.lo.loan.service.SubmitLoanService;

@RestController
@PreAuthorize("hasRole('CUSTOMER')")
public class LoanController {

  private final SubmitLoanService submit;
  private final LoanQueryService queries;
  private final CancelLoanService cancel;

  public LoanController(SubmitLoanService submit, LoanQueryService queries, CancelLoanService cancel) {
    this.submit = submit;
    this.queries = queries;
    this.cancel = cancel;
  }

  @PostMapping("/api/v1/loans")
  public ResponseEntity<LoanView> submit(
      @AuthenticationPrincipal Jwt jwt,
      @RequestHeader("Idempotency-Key") String key,
      @RequestBody SubmitLoanRequest body) {
    SubmitLoanService.Result r = submit.submit(UUID.fromString(jwt.getSubject()), key, body);
    return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(r.loan());
  }

  @GetMapping("/api/v1/loans")
  public List<LoanView> list(@AuthenticationPrincipal Jwt jwt) {
    return queries.listFor(UUID.fromString(jwt.getSubject()));
  }

  /** 404 (not 403) when the loan is not the caller's, so existence is not leaked (BR-08). */
  @GetMapping("/api/v1/loans/{id}")
  public LoanView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    UUID me = UUID.fromString(jwt.getSubject());
    return queries.detail(id).filter(v -> v.customerId().equals(me))
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy hồ sơ"));
  }

  /** Cancel own loan while PENDING/SCORING; 409 LOAN_NOT_CANCELLABLE otherwise (404 for someone else's loan). */
  @PostMapping("/api/v1/loans/{id}/cancel")
  public LoanView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return cancel.cancel(UUID.fromString(jwt.getSubject()), id);
  }
}
