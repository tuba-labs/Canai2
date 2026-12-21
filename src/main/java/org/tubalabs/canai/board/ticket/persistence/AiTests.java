package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo.Decision;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo.Verdict;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

@RequiredArgsConstructor
public final class AiTests {
  private final ChildRecords<AiTestDbo> results;
  private final ChildRecords<AiReviewDbo> reviews;
  private final ChildRecords<TicketMergeDbo> merges;
  private final TicketGoalService goals;

  public List<AiTestDbo> history(TicketId id) {
    return results.list(id).stream().sorted(Comparator.comparing(AiTestDbo::created)
        .reversed().thenComparing(item -> item.verdict() != Verdict.FAILED)).toList();
  }

  public List<AiReviewDbo> decisions(TicketId id) {
    return reviews.list(id).stream().sorted(Comparator.comparing(AiReviewDbo::created)
        .reversed()).toList();
  }

  public Optional<ImplementationRevision> revision(TicketId id) {
    return merges.find(id, TicketMergeDbo.key(id)).flatMap(merge ->
        merge.implementation().filter(item -> item.source().equals(merge.source())));
  }

  public List<AiTestDbo> current(TicketMetadata ticket) {
    return ticket.aiTests() ? current(ticket, goals.list(ticket.id(), false)) : List.of();
  }

  public List<AiTestDbo> current(TicketMetadata ticket, List<TicketTestableGoalDbo> active) {
    final boolean manual = ticket.responseVersion() > 0
        && (ticket.status() == TicketStatus.TEST || ticket.status() == TicketStatus.DONE);
    if (!ticket.aiTests() || !manual && ticket.ticketSubState()
        .filter(TicketStatus.RUNNING.substate().MERGING::equals).isEmpty()) {
      return List.of();
    }
    final Map<UUID, String> texts = active.stream().collect(Collectors.toMap(
        TicketTestableGoalDbo::id, TicketTestableGoalDbo::text));
    return revision(ticket.id()).map(rev -> history(ticket.id()).stream()
        .filter(item -> item.implementation().equals(rev) && item.invalidatedAt().isEmpty())
        .filter(item -> item.testedGoalText().equals(texts.get(item.goalId())))
        .toList()).orElse(List.of());
  }

  Optional<TicketBlocker> blocker(TicketMetadata ticket) {
    if (!ticket.aiTests() || ticket.ticketSubState()
        .filter(TicketStatus.RUNNING.substate().MERGING::equals).isEmpty()) {
      return Optional.empty();
    }
    return revision(ticket.id()).filter(rev -> !confirmed(ticket.id(), rev))
        .filter(rev -> results.requireAll(ticket.id()).stream().anyMatch(item ->
            item.implementation().equals(rev) && item.verdict() == Verdict.FAILED))
        .map(rev -> new TicketBlocker(TicketBlocker.Kind.AI_TESTS, rev.exchange()));
  }

  public boolean confirmed(TicketId id, ImplementationRevision revision) {
    return reviews.find(id, revision.exchange())
        .filter(review -> review.decision() == Decision.MERGE
            && review.source().equals(revision.source())).isPresent();
  }

  public Optional<AiReviewDbo> revisionRequest(TicketId id) {
    return revision(id).flatMap(rev -> reviews.find(id, rev.exchange())
        .filter(review -> review.decision() == Decision.REVISE
            && review.source().equals(rev.source())));
  }

  void stage(TicketWrite write, List<AiTestDbo> evidence) throws IOException {
    for (final AiTestDbo test : evidence) {
      results.stage(write, test, Optional.empty());
    }
  }

  void stage(TicketWrite write, AiReviewDbo review) throws IOException {
    reviews.stage(write, review, Optional.empty());
  }

  public void invalidate(TicketMetadata ticket, List<UUID> invalidated, String head) {
    if (!invalidated.isEmpty()) {
      current(ticket).stream().filter(item -> invalidated.contains(item.goalId()))
          .forEach(item -> results.edit(ticket.id(), item.id(),
              saved -> saved.toBuilder().invalidatedAt(Optional.of(head)).build()));
    }
  }
}
