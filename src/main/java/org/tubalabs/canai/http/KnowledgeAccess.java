package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;

@Component
@RequiredArgsConstructor
final class KnowledgeAccess implements WebMvcConfigurer, HandlerInterceptor {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this)
        .addPathPatterns("/r/*/knowledge/**", "/r/*/dreams/**", "/r/*/setup/discovery")
        .excludePathPatterns("/r/*/knowledge/categories/**", "/r/*/knowledge/skills/**",
            "/r/*/knowledge/instructions/**");
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
      Object handler) throws IOException {
    final Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
    if (variables instanceof Map<?, ?> params && params.get("id") instanceof String id) {
      final BoardBaseDbo board = boards.find(id).orElse(null);
      if (board != null && settings.knowledgeDisabled(board)) {
        request.setAttribute("knowledgeDisabled", true);
        if (request.getMethod().equals("POST")) {
          response.sendError(409, "Enable Knowledge in Board settings first.");
          return false;
        }
      }
    }
    return true;
  }
}
