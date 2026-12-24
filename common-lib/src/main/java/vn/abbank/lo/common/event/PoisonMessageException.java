package vn.abbank.lo.common.event;

/** The record cannot be understood (bad JSON, schema violation, unknown version). Never retried: goes to the DLT. */
public class PoisonMessageException extends RuntimeException {
  public PoisonMessageException(String message, Throwable cause) {
    super(message, cause);
  }

  public PoisonMessageException(String message) {
    super(message);
  }
}
