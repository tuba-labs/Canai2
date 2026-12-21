package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

interface ReportPublisher {
  default void initialize(BoardBaseDbo board, boolean hasPosts) throws IOException {
  }

  default void dreams(BoardBaseDbo board, List<PublicationDbo> catalog) throws IOException {
  }

  /** True only when GitHub acknowledged a new dispatch in this check. */
  default boolean requestBuild(BoardBaseDbo board) throws IOException {
    return false;
  }

  /** Return the permanent article URL only after the destination confirms publication. */
  URI publish(BoardBaseDbo board, ReportSnapshot snapshot) throws IOException;

  /** Resolve a lost acknowledgement before recomputing the first publication settings. */
  default Optional<URI> recover(BoardBaseDbo board, PublicationDbo attempt) throws IOException {
    return Optional.empty();
  }
}
