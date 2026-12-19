package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.util.WebUtils;
import org.tubalabs.canai.app.restart.RestartCheckpoint;

@Component
@RequiredArgsConstructor
final class DraftSessions implements WebMvcConfigurer, HandlerInterceptor, RestartCheckpoint {
  private static final String COOKIE = "CanaiDrafts";
  private final DraftHandoff handoff;
  private final Map<TicketDraftSession, String> sessions = new WeakHashMap<>();
  private boolean saved;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/r/*/tickets", "/r/*/tickets/new",
        "/r/*/tickets/rewrite", "/r/*/tickets/release-candidate",
        "/r/*/tickets/release-candidate/new", "/restart/session");
  }

  @Override
  public synchronized boolean preHandle(HttpServletRequest request, HttpServletResponse response,
      Object handler) throws IOException {
    final HttpSession session = request.getSession();
    if (TicketDraftSession.get(session) == null) {
      final Cookie previous = WebUtils.getCookie(request, COOKIE);
      final TicketDraftSession drafts = previous == null ? new TicketDraftSession()
          : handoff.take(digest(previous.getValue()));
      final Cookie cookie = new Cookie(COOKIE, UUID.randomUUID().toString());
      cookie.setHttpOnly(true);
      cookie.setSecure(request.isSecure());
      cookie.setPath("/");
      cookie.setAttribute("SameSite", "Strict");
      response.addCookie(cookie);
      drafts.attach(session);
      sessions.put(drafts, digest(cookie.getValue()));
    }
    return true;
  }

  @Override
  public synchronized void postHandle(HttpServletRequest request, HttpServletResponse response,
      Object handler, ModelAndView page) {
    // A read-only GET can still open a release form after the drain checkpoint.
    if (saved && request.getRequestURI().endsWith("/release-candidate/new")) {
      final TicketDraftSession drafts = TicketDraftSession.get(request.getSession());
      handoff.save(drafts, sessions.get(drafts));
    }
  }

  @Override
  public synchronized void save() {
    if (!saved) {
      sessions.forEach(handoff::save);
      saved = true;
    }
  }

  private static String digest(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
