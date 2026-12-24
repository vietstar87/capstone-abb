package vn.abbank.lo.common.security;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SecurityTestController {
  @GetMapping("/api/v1/ping")
  String api() { return "api"; }

  @GetMapping("/internal/ping")
  String internal() { return "internal"; }
}
