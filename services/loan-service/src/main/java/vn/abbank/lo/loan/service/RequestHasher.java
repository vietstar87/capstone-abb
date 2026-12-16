package vn.abbank.lo.loan.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import vn.abbank.lo.loan.dto.SubmitLoanRequest;

/**
 * Canonical form of a submit request for {@code idempotency_key.request_hash}: fixed field order
 * (alphabetical), integers printed with {@link Long#toString} (no grouping, locale-free), the free text last
 * so it cannot blur field boundaries. SHA-256 as 64 lowercase hex characters.
 */
public final class RequestHasher {

  private RequestHasher() {}

  public static String canonical(SubmitLoanRequest r) {
    return "amount=" + r.amount()
        + "\ncurrency=" + r.currency()
        + "\ndeclaredMonthlyIncome=" + r.declaredMonthlyIncome()
        + "\ntermMonths=" + r.termMonths()
        + "\npurpose=" + r.purpose();
  }

  public static String hash(SubmitLoanRequest r) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(canonical(r).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
