package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

/** Pending memory proposals for one board. */
public interface MemorySuggestionService {

  static MemorySuggestionService open(Path boardDirectory, MemoryService approved)
      throws IOException {
    return new RepositoryMemorySuggestionService(new MemorySuggestionFiles(boardDirectory),
        approved);
  }

  UUID submit(MemoryProposal proposal, Optional<TicketId> ticket) throws IOException;

  Queue queue() throws IOException;

  void reject(UUID id) throws IOException;

  void accept(UUID id, String revision, MemoryReview.Edit edit) throws IOException;

  record Queue(int size, Optional<MemoryReview> next) {
  }
}
