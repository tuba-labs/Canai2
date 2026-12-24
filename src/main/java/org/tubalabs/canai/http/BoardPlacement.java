package org.tubalabs.canai.http;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;

/** The pinned inputs and lane rules shared by navigation and the open board. */
record BoardPlacement(TicketGitRepoStorage store, DependencyGate.Snapshot dependencies,
                      Set<TicketId> workers) {
  static Set<TicketId> members(List<ReleaseMemberDbo> records) {
    return records.stream().map(ReleaseMemberDbo::included).collect(Collectors.toSet());
  }

  record Revision(Path checkout, UUID tickets, UUID proofs, Set<TicketId> workers) {
  }

  Revision revision() {
    return new Revision(store.checkout(), store.displayRevision(), dependencies.displayRevision(),
        workers);
  }

  Optional<Decision> blocked(BoardCard card) {
    if (!card.dependencies().needsCheck() || workers.contains(card.ticket().id())) {
      return Optional.empty();
    }
    return Optional.of(dependencies.forCard(card.ticket())).filter(d -> !d.allowed());
  }

  static Optional<TicketAttentionView> attention(BoardCard card, Optional<Decision> blocked) {
    return card.attention().or(() -> blocked.filter(Decision::needsInput)
        .filter(d -> card.ticket().status() == TicketStatus.RUNNING)
        .map(d -> TicketAttentionView.dependency(card.ticket())));
  }

  static String lane(TicketMetadata ticket, boolean attention) {
    return attention ? "NEEDS_INPUT" : ticket.status().name();
  }
}
