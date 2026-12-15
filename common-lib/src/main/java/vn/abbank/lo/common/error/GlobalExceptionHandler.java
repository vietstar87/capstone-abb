package vn.abbank.lo.common.error;

import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Maps every failure to the shared {@link ErrorEnvelope}. Internal details stay in the log only. */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  public static ErrorEnvelope envelope(String code, String message, List<ErrorEnvelope.FieldError> fields) {
    return new ErrorEnvelope(code, message, MDC.get("traceId"), Instant.now(), fields.isEmpty() ? null : fields);
  }

  private static ResponseEntity<ErrorEnvelope> respond(HttpStatus status, String code, String message) {
    return ResponseEntity.status(status).body(envelope(code, message, List.of()));
  }

  @ExceptionHandler(ApiException.class)
  ResponseEntity<ErrorEnvelope> api(ApiException e) {
    return ResponseEntity.status(e.status()).body(envelope(e.code(), e.getMessage(), e.fieldErrors()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<ErrorEnvelope> invalid(MethodArgumentNotValidException e) {
    List<ErrorEnvelope.FieldError> fields =
        e.getBindingResult().getFieldErrors().stream()
            .map(f -> new ErrorEnvelope.FieldError(f.getField(), String.valueOf(f.getDefaultMessage())))
            .toList();
    return ResponseEntity.badRequest().body(envelope("VALIDATION_FAILED", "Dữ liệu không hợp lệ", fields));
  }

  @ExceptionHandler(ConstraintViolationException.class)
  ResponseEntity<ErrorEnvelope> constraint(ConstraintViolationException e) {
    List<ErrorEnvelope.FieldError> fields =
        e.getConstraintViolations().stream()
            .map(v -> new ErrorEnvelope.FieldError(v.getPropertyPath().toString(), v.getMessage()))
            .toList();
    return ResponseEntity.badRequest().body(envelope("VALIDATION_FAILED", "Dữ liệu không hợp lệ", fields));
  }

  @ExceptionHandler(MissingRequestHeaderException.class)
  ResponseEntity<ErrorEnvelope> header(MissingRequestHeaderException e) {
    return ResponseEntity.badRequest()
        .body(
            envelope(
                "VALIDATION_FAILED",
                "Dữ liệu không hợp lệ",
                List.of(new ErrorEnvelope.FieldError(e.getHeaderName(), "bắt buộc"))));
  }

  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
  ResponseEntity<ErrorEnvelope> unreadable(Exception e) {
    return respond(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu gửi lên không đọc được");
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ErrorEnvelope> denied(AccessDeniedException e) {
    return respond(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền thực hiện thao tác này");
  }

  @ExceptionHandler(NoResourceFoundException.class)
  ResponseEntity<ErrorEnvelope> notFound(NoResourceFoundException e) {
    return respond(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy tài nguyên");
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  ResponseEntity<ErrorEnvelope> method(HttpRequestMethodNotSupportedException e) {
    return respond(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Phương thức không được hỗ trợ");
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  ResponseEntity<ErrorEnvelope> media(HttpMediaTypeNotSupportedException e) {
    return respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Kiểu nội dung không được hỗ trợ");
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ErrorEnvelope> any(Exception e) {
    log.error("unhandled error", e);
    return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Đã xảy ra lỗi, vui lòng thử lại sau");
  }
}
