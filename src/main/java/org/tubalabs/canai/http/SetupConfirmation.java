package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.util.WebUtils;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

/** Only the latest preview of each step may be submitted, once, by its original session. */
record SetupConfirmation(BoardBaseDbo board, UUID key, Object value) {
  private static String attribute(BoardBaseDbo board, Class<?> type) {
    return SetupConfirmation.class.getName() + "." + board.id() + "." + type.getName();
  }

  void offer(HttpSession session) {
    synchronized (WebUtils.getSessionMutex(session)) {
      session.setAttribute(attribute(board, value.getClass()), this);
    }
  }

  static <T> Optional<T> take(HttpSession session, BoardBaseDbo board, UUID key, Class<T> type) {
    synchronized (WebUtils.getSessionMutex(session)) {
      final String name = attribute(board, type);
      if (session.getAttribute(name) instanceof SetupConfirmation offered
          && offered.board.equals(board) && offered.key.equals(key)) {
        session.removeAttribute(name);
        return Optional.of(type.cast(offered.value));
      }
      return Optional.empty();
    }
  }
}
