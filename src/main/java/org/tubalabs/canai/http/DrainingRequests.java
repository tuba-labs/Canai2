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
    // Active workers still initialize sessions and read board tools while a restart waits.
    final String method = request.getMethod();
    return READ_METHODS.contains(method) || ("POST".equals(method)
        && McpEndpoint.isBoardPath(request.getRequestURI().substring(
            request.getContextPath().length())));
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain chain) throws ServletException, IOException {
    final Optional<Permit> write = admission.write();
    if (write.isEmpty()) {
      response.setHeader("X-Canai-Restart", "RESTARTING");
      response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
      response.setContentType("text/plain;charset=UTF-8");
      response.getWriter().write("Canai is restarting. Retry after it starts.");
      return;
    }
    try (final Permit permit = write.orElseThrow()) {
      chain.doFilter(request, "1".equals(request.getHeader("X-Canai-Form"))
          ? new FormRedirect(response) : response);
    }
  }
}
