package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Children;
import org.tubalabs.canai.board.ticket.persistence.testablegoal.FileGoals;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo.Decision;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

public record AiTestReview(long version, String childrenRevision, UUID exchange, String source,
                           String user, String comment) {
  void decide(TicketGitRepoStorage store, FileTickets core, FileGoals goals, TicketId id,
      Optional<Revision> revision) {
    store.readConsistently(id, () -> {
      final TicketDbo ticket = core.find(id).orElseThrow();
      final Children children = store.children(id);
      if (ticket.version() != version || !children.revision().equals(childrenRevision)
          || store.blocker(id).filter(item -> item.kind() == TicketBlocker.Kind.AI_TESTS
              && item.reference().equals(exchange)).isEmpty()
          || store.aiTests().revision(id)
              .filter(new ImplementationRevision(exchange, source)::equals).isEmpty()) {
        throw new TicketOptimisticLockingException("The reviewed implementation changed.");
      }
      final AiReviewDbo review = new AiReviewDbo(id, exchange, source,
          revision.isPresent() ? Decision.REVISE : Decision.MERGE, user, store.timeLog().now(),
          comment.strip());
      if (revision.isEmpty()) {
        return core.saveWithChildren(ticket.toBuilder().ready(true).build(),
            (saved, write) -> store.aiTests().stage(write, review));
      }
      final Revision edit = revision.orElseThrow();
      edit.validate(ticket, children, comment);
      final Set<UUID> history = goals.withHistory(id, children.goals());
      final TicketDbo next = ticket.toBuilder().text(edit.description()).ready(true)
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build();
      final TicketMergeDbo previous = store.merges().find(id, TicketMergeDbo.key(id)).orElseThrow();
      return core.saveWithChildren(next, (saved, write) -> {
        store.aiTests().stage(write, review);
        if (previous.reworkExchange().isPresent()) {
          store.merges().stage(write, previous.toBuilder().reworkExchange(Optional.empty()).build(),
              Optional.of(previous));
        }
        goals.stageEdits(write, id, edit.goals(), children.goals(), history, user,
            review.created());
      });
    });
  }

  public record Revision(String description, List<TicketGoalEdit> goals) {
    private void validate(TicketDbo ticket, Children children, String comment) {
      if (description == null) {
        throw new IllegalArgumentException("Provide the revised description.");
      }
      final List<String> before = children.goals().stream().map(TicketTestableGoalDbo::text)
          .map(Revision::normalized).sorted().toList();
      final List<String> after = goals.stream().map(TicketGoalEdit::text)
          .map(Revision::normalized).sorted().toList();
      if (comment.isBlank() && normalized(description).equals(normalized(ticket.text()))
          && before.equals(after)) {
        throw new IllegalArgumentException("Change the description or goals, or add instructions.");
      }
      final Set<UUID> files = children.attachments().stream().map(file -> file.id())
          .collect(Collectors.toSet());
      if (description.isBlank() || !files.containsAll(TicketAttachmentReferences.in(description))
          || goals.stream().anyMatch(goal -> goal.text().isBlank()
              || !files.containsAll(TicketAttachmentReferences.in(goal.text())))) {
        throw new IllegalArgumentException(
            "Check the description, goals and attachment references.");
      }
    }

    private static String normalized(String text) {
      return text.strip().replaceAll("\\s+", " ");
    }
  }
}
