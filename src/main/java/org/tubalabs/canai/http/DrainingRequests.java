package org.tubalabs.canai.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.integration.ai.McpEndpoint;

@Component
@RequiredArgsConstructor
class DrainingRequests extends OncePerRequestFilter {
  private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");
  private final RestartAdmission admission;

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return "GET".equals(request.getMethod())
        && request.getRequestURI().equals(request.getContextPath() + "/restart/status");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain chain) throws ServletException, IOException {
    // Managed workers continue calling their own listener until the final checkpoint.
    final boolean read = READ_METHODS.contains(request.getMethod())
        || "POST".equals(request.getMethod()) && McpEndpoint.isBoardPath(
            request.getRequestURI().substring(request.getContextPath().length()));
    final Optional<Permit> reservation = read ? admission.read() : admission.write();
    if (reservation.isEmpty() && "GET".equals(request.getMethod())) {
      final String uri = request.getRequestURI();
      try {
        // Only a GET that never reached a handler can follow the newly verified route.
        if (admission.awaitRoute() && uri.startsWith("/") && !uri.startsWith("//")
            && !uri.contains("\\")) {
          final String query = request.getQueryString();
          response.setStatus(HttpServletResponse.SC_TEMPORARY_REDIRECT);
          response.setHeader("Location", query == null ? uri : uri + "?" + query);
          response.setHeader("Cache-Control", "no-store");
          return;
        }
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
      final Optional<Permit> resumed = admission.read();
      if (resumed.isPresent()) {
        try (final Permit permit = resumed.orElseThrow()) {
          chain.doFilter(request, response);
        }
        return;
      }
    }
    if (reservation.isEmpty()) {
      response.setHeader("X-Canai-Restart", "RESTARTING");
      response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
      response.setContentType("text/plain;charset=UTF-8");
      response.getWriter().write("Canai is restarting. Retry after it starts.");
      return;
    }
    try (final Permit permit = reservation.orElseThrow()) {
      chain.doFilter(request, !read && "1".equals(request.getHeader("X-Canai-Form"))
          ? new FormRedirect(response) : response);
    }
  }
}
