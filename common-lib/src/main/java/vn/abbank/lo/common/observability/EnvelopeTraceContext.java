package vn.abbank.lo.common.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Keeps one traceId across asynchronous hops (research B7): the outbox relay rebuilds the trace from the
 * envelope's traceId, and consumers always put the envelope's traceId in MDC (the envelope wins over headers).
 */
@Component
public class EnvelopeTraceContext {

  private static final SecureRandom RANDOM = new SecureRandom();

  private final Tracer tracer;

  public EnvelopeTraceContext(Tracer tracer) {
    this.tracer = tracer;
  }

  /** TraceId of the current request/span, or a fresh one outside any span. */
  public String currentTraceId() {
    String mdc = MDC.get(TraceMdcFilter.TRACE_ID);
    if (mdc != null) {
      return mdc;
    }
    Span span = tracer.currentSpan();
    if (span != null) {
      return span.context().traceId();
    }
    return randomHex(16);
  }

  /** Runs {@code action} inside a span whose traceId equals {@code traceId} so Kafka observation propagates it. */
  public <T> T callWithTrace(String traceId, Supplier<T> action) {
    if (traceId == null || !traceId.matches("[0-9a-f]{32}")) {
      return action.get();
    }
    TraceContext parent =
        tracer.traceContextBuilder().traceId(traceId).spanId(randomHex(8)).sampled(true).build();
    Span span = tracer.spanBuilder().setParent(parent).name("outbox-relay").start();
    String previous = MDC.get(TraceMdcFilter.TRACE_ID);
    MDC.put(TraceMdcFilter.TRACE_ID, traceId);
    try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
      return action.get();
    } finally {
      span.end();
      if (previous == null) {
        MDC.remove(TraceMdcFilter.TRACE_ID);
      } else {
        MDC.put(TraceMdcFilter.TRACE_ID, previous);
      }
    }
  }

  /** Consumers call this first: the envelope's traceId and eventId go to MDC for every log line. */
  public static void bind(String traceId, String eventId) {
    if (traceId != null) {
      MDC.put(TraceMdcFilter.TRACE_ID, traceId);
    }
    if (eventId != null) {
      MDC.put(TraceMdcFilter.EVENT_ID, eventId);
    }
  }

  public static void unbind() {
    MDC.remove(TraceMdcFilter.TRACE_ID);
    MDC.remove(TraceMdcFilter.EVENT_ID);
  }

  private static String randomHex(int bytes) {
    byte[] b = new byte[bytes];
    RANDOM.nextBytes(b);
    return HexFormat.of().formatHex(b);
  }
}
