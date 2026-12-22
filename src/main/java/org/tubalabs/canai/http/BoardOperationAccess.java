package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

/** Maintenance review and YOLO management currently share the resolved board's access. */
@Component
public final class BoardOperationAccess {
  public void require(HttpServletRequest request, BoardBaseDbo board) {
    if (!allowed(request, board)) {
      throw new ActionForbidden("Access denied. Reopen this board and try again.");
    }
  }

  public boolean allowed(HttpServletRequest request, BoardBaseDbo board) {
    return authorization(request, board).getAsBoolean();
  }

  /** Workers and live feeds must never retain the servlet request. */
  public BooleanSupplier authorization(HttpServletRequest request, BoardBaseDbo board) {
    final boolean allowed = board != null && sameOrigin(request);
    return () -> allowed;
  }

  private static boolean sameOrigin(HttpServletRequest request) {
    final String site = request.getHeader("Sec-Fetch-Site");
    if (!"GET".equals(request.getMethod())
        && ("cross-site".equalsIgnoreCase(site) || "same-site".equalsIgnoreCase(site))) {
      return false;
    }
    final List<String> origins = Collections.list(request.getHeaders("Origin"));
    if (origins.isEmpty()) {
      return true;
    }
    final String host = request.getHeader("Host");
    final String scheme = request.isSecure() ? "https://" : "http://";
    return host != null && origins.size() == 1
        && origins.getFirst().equalsIgnoreCase(scheme + host);
  }
}
