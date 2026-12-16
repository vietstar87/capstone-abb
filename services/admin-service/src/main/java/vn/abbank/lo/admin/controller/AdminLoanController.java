package vn.abbank.lo.admin.controller;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.admin.dto.LoanOverviewView;
import vn.abbank.lo.admin.service.LoanOverviewService;

/** Read-only view of the Admin's own read model. There is deliberately no endpoint that decides a loan (BR-06). */
@RestController
@RequestMapping("/api/v1/admin/loans")
@PreAuthorize("hasRole('ADMIN')")
public class AdminLoanController {

  private final LoanOverviewService overview;

  public AdminLoanController(LoanOverviewService overview) {
    this.overview = overview;
  }

  @GetMapping
  public List<LoanOverviewView> list(
      @RequestParam(required = false) String status, @RequestParam(defaultValue = "500") int limit) {
    return overview.list(status, limit);
  }
}
