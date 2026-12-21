package org.tubalabs.canai.http.investigation;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.util.WebUtils;

/** Bounds per-tab streams left open across an upgrade to the shared worker. */
final class LegacyStreams {
  private static final String ATTRIBUTE = LegacyStreams.class.getName();
  private final Counter anonymous = new Counter();

  Counter forRequest(HttpServletRequest request) {
    // Never race the session renewal endpoint by issuing a new cookie on a stream.
    final HttpSession session = request.getSession(false);
    if (session == null) {
      return anonymous;
    }
    synchronized (WebUtils.getSessionMutex(session)) {
      if (session.getAttribute(ATTRIBUTE) instanceof Counter existing) {
        return existing;
      }
      final Counter counter = new Counter();
      session.setAttribute(ATTRIBUTE, counter);
      return counter;
    }
  }

  static final class Counter {
    private int active;

    // Even two old anonymous streams plus two renewed ones leave HTTP/1.1 slots
    // for the shared stream and short requests in a six-connection browser.
    synchronized boolean reserve() {
      if (active >= 2) {
        return false;
      }
      active++;
      return true;
    }

    synchronized void release() {
      active--;
    }
  }
}
