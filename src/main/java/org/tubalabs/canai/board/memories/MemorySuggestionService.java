package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.ProductFinding;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Pending proposals and permanent review history for one board. */
public interface MemorySuggestionService {

  static MemorySuggestionService open(Path boardDirectory, MemoryService approved)
      throws IOException {
    return approved.suggestions(boardDirectory);
  }

  default UUID submit(MemoryProposal proposal, Optional<TicketId> ticket) throws IOException {
    return submitAll(List.of(proposal), ticket).getFirst();
  }

  List<UUID> submitAll(List<MemoryProposal> proposals, Optional<TicketId> ticket)
      throws IOException;

  void propose(UUID exchange, KnowledgeRequest request) throws IOException;

  void propose(UUID exchange, Map<UUID, String> revisions, List<KnowledgeChange> products,
      List<KnowledgeChange> lessons) throws IOException;

  List<MemorySuggestionDbo> pendingChat(UUID exchange);

  void decide(EntryDecision decision, TicketGitRepoStorage store) throws IOException;

  void resolve(UUID id, ProductDecision decision, int factLimit, TicketGitRepoStorage store)
      throws IOException;

  ProductScope scope(String category, UUID id);

  int propose(ProductScope scope, List<ProductFinding> findings) throws IOException;

  KnowledgeSnapshot snapshot() throws IOException;

  void validate(KnowledgeBatch batch) throws IOException;

  TicketDbo beginManualTest(TicketGitRepoStorage store, TicketDbo ticket, KnowledgeBatch batch)
      throws IOException;

  void refresh(TicketGitRepoStorage store) throws IOException;

  void recover(TicketGitRepoStorage store) throws IOException;

  Queue queue() throws IOException;

  List<MemoryReview> pending() throws IOException;

  List<MemoryReview> pending(TicketId ticket) throws IOException;

  void refreshReviews();

  ReviewCounts reviewCounts() throws IOException;

  default Map<TicketId, Counts> counts() throws IOException {
    return reviewCounts().byTicket();
  }

  List<MemorySuggestionDbo> history() throws IOException;

  default void reject(UUID id) throws IOException {
    reject(id, Optional.empty());
  }

  void reject(UUID id, Optional<TicketId> ticket) throws IOException;

  MemoryDbo preview(UUID id, Optional<TicketId> ticket, String revision, MemoryReview.Edit edit)
      throws IOException;

  default void accept(UUID id, String revision, MemoryReview.Edit edit) throws IOException {
    accept(id, Optional.empty(), revision, edit);
  }

  void accept(UUID id, Optional<TicketId> ticket, String revision, MemoryReview.Edit edit)
      throws IOException;

  void acceptAsLesson(UUID id, Optional<TicketId> ticket, String revision, MemoryReview.Edit edit)
      throws IOException;

  record ReviewCounts(int pending, Map<TicketId, Counts> byTicket) {
  }

  record Counts(int reviewed, int total) {
    public static final Counts NONE = new Counts(0, 0);

    Counts plus(Counts other) {
      return new Counts(reviewed + other.reviewed, total + other.total);
    }
  }

  record Queue(int size, Optional<MemoryReview> next) {
  }
}
