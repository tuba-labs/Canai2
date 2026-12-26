package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.codebase.CodebaseMemory;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceDbo;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceService;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

@Component
@RequiredArgsConstructor
@Slf4j
class BoardNavigation implements HandlerInterceptor, WebMvcConfigurer {
  private final PromptUpdateNotices promptUpdates;
  private final HarnessRegistry harnesses;
  private final RestartAdmission admission;
  private final BoardPoll poll;
  private final DisplaySession display;
  private final BoardAppearanceService appearance;
  private final CodebaseMemory codebase;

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
    if (view == null || view.startsWith("redirect:") || view.equals("error")) {
      return;
    }
    page.addObject("restart", RestartNotice.from(admission.status()));
    page.addObject("installedHarnesses", harnesses.installed());
    if (view.equals("setup")) {
      return;
    }
    page.addObject("displayScope", display.partition());
    if (view.equals("settings") || view.equals("board/settings")) {
      promptUpdates.addTo(page);
    }
    final BoardAppearanceDbo current = activeAppearance(page);
    page.addObject("autoHideNeedsInput", current.autoHideNeedsInput());
    page.addObject("autoHideRunning", current.autoHideRunning());
    if (view.equals("board/index") && page.getModel().containsKey("board")) {
      if (request.getHeader("X-Canai-Board-Revision") == null
          && page.getModel().get("board") instanceof BoardBaseDbo board) {
        page.addObject("codebase", codebase.status(board));
      }
      poll.prepare(request, response, page);
      if (page.wasCleared()) {
        return;
      }
    }
    if (!page.getModel().containsKey("boards")) {
      try {
        page.addObject("boards", display.navigation());
      } catch (final IOException e) {
        log.warn("Could not load boards for navigation", e);
      }
    }
    addAppearance(page, current);
  }

  private void addAppearance(ModelAndView page, BoardAppearanceDbo current) {
    final Map<String, String> icons = new HashMap<>();
    page.addObject("tabIcons", icons);
    final String active = page.getModel().get("board") instanceof BoardBaseDbo board
        ? board.id() : "";
    if (page.getModel().get("boards") instanceof List<?> entries) {
      for (final Object entry : entries) {
        if (entry instanceof BoardBaseDbo board) {
          final BoardAppearanceDbo value = board.id().equals(active)
              ? current : appearance.display(board);
          if (!value.iconBase64().isEmpty()) {
            icons.put(board.id(), "data:image/png;base64," + value.iconBase64());
          }
        }
      }
    }
    page.addObject("boardTheme", current.theme());
    page.addObject("boardIcon", icons.get(active));
  }

  private BoardAppearanceDbo activeAppearance(ModelAndView page) {
    if (page.getModel().get("boardAppearance") instanceof BoardAppearanceDbo cached) {
      return cached;
    }
    return page.getModel().get("board") instanceof BoardBaseDbo board
        ? appearance.display(board) : BoardAppearanceDbo.DEFAULT;
  }
}
