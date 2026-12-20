package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;

public interface ReportPublisher {
  default void initialize(BoardBaseDbo board, boolean hasPosts) throws IOException {
  }

  default void requestBuild(BoardBaseDbo board) throws IOException {
  }

  /** Return the permanent article URL only after the destination confirms publication. */
  URI publish(BoardBaseDbo board, ReportSnapshot snapshot) throws IOException;

  /** Resolve a lost acknowledgement before recomputing the first publication settings. */
  default Optional<URI> recover(BoardBaseDbo board, TicketId ticket, int revision,
      Optional<UUID> videos) throws IOException {
    return Optional.empty();
  }
}
