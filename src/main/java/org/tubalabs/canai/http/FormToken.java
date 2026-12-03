package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;

public final class FormToken {
  private static final String SESSION_ATTRIBUTE = FormToken.class.getName();

  private FormToken() {
  }

  public static String forSession(HttpSession session) {
    synchronized (WebUtils.getSessionMutex(session)) {
      if (session.getAttribute(SESSION_ATTRIBUTE) instanceof String existing) {
        return existing;
      }
      final String token = UUID.randomUUID().toString();
      session.setAttribute(SESSION_ATTRIBUTE, token);
      return token;
    }
  }

  public static void require(HttpSession session, String token, String message) {
    if (!token.equals(session.getAttribute(SESSION_ATTRIBUTE))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }
  }
}
