package org.tubalabs.canai.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.tubalabs.canai.app.metrics.MetricsService;

@Component
@RequiredArgsConstructor
class RequestMetricsFilter extends OncePerRequestFilter {
  private final MetricsService metrics;

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain chain) throws ServletException, IOException {
    metrics.recordRequest(request.getRemoteAddr());
    chain.doFilter(request, response);
  }
}
