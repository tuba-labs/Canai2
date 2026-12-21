package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

@Component
@RequiredArgsConstructor
@Slf4j
class BoardNavigation implements HandlerInterceptor, WebMvcConfigurer {
  private final BoardBaseService boards;
  private final PromptUpdateNotices promptUpdates;
  private final HarnessRegistry harnesses;
  private final RestartAdmission admission;
  private final BoardPoll poll;
  private final YoloAccess access;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this);
  }

  @Override
  public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
      @Nullable ModelAndView page) {
    if (page == null) {
      return;
    }
    final String view = page.getViewName();
    if (view == null || view.startsWith("redirect:")) {
      return;
    }
    page.addObject("restart", RestartNotice.from(admission.status()));
    if (page.getModel().containsKey("yolo")
        && page.getModel().get("board") instanceof BoardBaseDbo board) {
      page.addObject("canManageYolo", access.allowed(request, board));
    }
    page.addObject("installedHarnesses", harnesses.installed());
    if (view.equals("setup")) {
      return;
    }
    if (view.equals("settings") || view.equals("board/settings")) {
      promptUpdates.addTo(page);
    }
    if (view.equals("board/index") && page.getModel().containsKey("board")) {
      poll.prepare(request, response, page);
      if (page.wasCleared()) {
        return;
      }
    }
    if (page.getModel().containsKey("boards")) {
      return;
    }
    try {
      page.addObject("boards", boards.list());
    } catch (final IOException e) {
      log.warn("Could not load boards for navigation", e);
    }
  }
}
