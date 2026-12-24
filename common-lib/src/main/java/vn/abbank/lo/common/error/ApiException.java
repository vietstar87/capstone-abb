package vn.abbank.lo.common.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/** Business error with a stable machine-readable code and a message that is safe to show to users. */
public class ApiException extends RuntimeException {
  private final HttpStatus status;
  private final String code;
  private final List<ErrorEnvelope.FieldError> fieldErrors;

  public ApiException(HttpStatus status, String code, String safeMessage) {
    this(status, code, safeMessage, List.of());
  }

  public ApiException(
      HttpStatus status, String code, String safeMessage, List<ErrorEnvelope.FieldError> fieldErrors) {
    super(safeMessage);
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
  }

  public HttpStatus status() {
    return status;
  }

  public String code() {
    return code;
  }

  public List<ErrorEnvelope.FieldError> fieldErrors() {
    return fieldErrors;
  }
}
