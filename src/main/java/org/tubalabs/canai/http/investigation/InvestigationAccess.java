package org.tubalabs.canai.http.investigation;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.http.LocalRequest;

/** Resolve access on the servlet thread, including before opening long-lived event feeds. */
@Component
@RequiredArgsConstructor
class InvestigationAccess {
  private final InvestigationManager investigations;
  private final HttpServletRequest request;

  boolean local() {
    return LocalRequest.direct(request);
  }

  void requireLocal() {
    if (!local()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Open Canai on the local machine.");
    }
  }

  boolean exists(BoardBaseDbo board, UUID id) throws IOException {
    if (investigations.privateChat(board, id)) {
      return local();
    }
    return investigations.exists(board, id);
  }

  InvestigationRoom room(BoardBaseDbo board, UUID id) throws IOException {
    final boolean yolo = investigations.privateChat(board, id);
    if (yolo) {
      requireLocal();
    }
    return investigations.room(board, id, yolo);
  }
}
