package vn.abbank.lo.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/** Common error body for every service (exam 8.3). Never contains a stack trace. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorEnvelope(
    String code, String message, String traceId, Instant timestamp, List<FieldError> fieldErrors) {

  public record FieldError(String field, String reason) {}
}
