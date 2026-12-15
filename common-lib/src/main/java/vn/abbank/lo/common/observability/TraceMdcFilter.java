package vn.abbank.lo.common.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Puts traceId/userId into MDC and returns {@code X-Trace-Id} on every response (NT-15). */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class TraceMdcFilter extends OncePerRequestFilter {

  public static final String TRACE_ID = "traceId";
  public static final String USER_ID = "userId";
  public static final String EVENT_ID = "eventId";
  public static final String HEADER = "X-Trace-Id";

  private final Tracer tracer;

  public TraceMdcFilter(Tracer tracer) {
    this.tracer = tracer;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Span span = tracer.currentSpan();
    String traceId = span != null ? span.context().traceId() : null;
    if (traceId != null) {
      MDC.put(TRACE_ID, traceId);
      response.setHeader(HEADER, traceId);
    }
    try {
      chain.doFilter(request, response);
    } finally {
      Authentication auth = SecurityContextHolder.getContext().getAuthentication();
      if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
        MDC.put(USER_ID, jwt.getSubject());
      }
      MDC.remove(USER_ID);
      MDC.remove(TRACE_ID);
    }
  }
}
