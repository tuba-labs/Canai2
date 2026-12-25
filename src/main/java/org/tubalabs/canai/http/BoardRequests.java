package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.support.RequestContextUtils;
import org.tubalabs.canai.app.board.activity.BoardActivity;

@Component
@RequiredArgsConstructor
final class BoardRequests implements HandlerInterceptor, WebMvcConfigurer {
  private static final String PREFIX = "/r/{id}";
  private static final Set<String> MUTATIONS = Set.of("POST", "PUT", "PATCH", "DELETE");
  private final BoardActivity activity;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/r/**");
  }

  static boolean reconnect(HttpServletRequest request) {
    return "reconnect".equals(request.getHeader("X-Canai-Board"));
  }

  static boolean polling(HttpServletRequest request) {
    if (!"GET".equals(request.getMethod()) || request.getHeader("X-Canai-Board-Revision") != null
        || "poll".equals(request.getHeader("X-Canai-Board"))) {
      return true;
    }
    return !reconnect(request) && ("empty".equals(request.getHeader("Sec-Fetch-Dest"))
        || "prefetch".equals(request.getHeader("Sec-Purpose"))
        || "prefetch".equals(request.getHeader("Purpose")));
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())) {
      return true;
    }
    final String pattern = pattern(request);
    // A gesture can precede the next poll or stream notification by several seconds.
    final boolean probe = pattern.equals("/")
        && "activity".equals(request.getHeader("X-Canai-Board"));
    final boolean passive = switch (pattern) {
      case "/", "/tickets/{ticketId}" -> polling(request);
      case "/progress", "/tickets/release-candidate/review",
          "/tickets/{ticketId}/conversation" -> true;
      default -> false;
    };
    final boolean paused = (probe || passive) && activity.paused(board(request));
    if (probe || paused) {
      response.setHeader("Cache-Control", "no-store");
      if (paused) {
        response.setHeader("X-Canai-Board-Paused", "1");
      }
      response.setStatus(HttpServletResponse.SC_NO_CONTENT);
      return false;
    }
    return true;
  }

  @Override
  public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
      @Nullable ModelAndView page) {
    if (!MUTATIONS.contains(request.getMethod()) || response.getStatus() >= 400
        || !BoardMutation.matches(pattern(request), request)) {
      return;
    }
    // A rejected form can render validation errors or redirect with a flash error.
    if (page != null && (page.getViewName() == null
        || !page.getViewName().startsWith("redirect:/r/"))) {
      return;
    }
    if (RequestContextUtils.getOutputFlashMap(request).keySet().stream()
        .noneMatch(key -> key.endsWith("Error") || key.equals("error"))) {
      activity.written(board(request));
    }
  }

  private static String pattern(HttpServletRequest request) {
    final String path = String.valueOf(
        request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
    return path.startsWith(PREFIX + "/") ? path.substring(PREFIX.length()) : "";
  }

  private static String board(HttpServletRequest request) {
    final Map<?, ?> path = (Map<?, ?>) request.getAttribute(
        HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
    return (String) path.get("id");
  }
}
