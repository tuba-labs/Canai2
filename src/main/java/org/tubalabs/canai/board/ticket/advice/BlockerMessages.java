package org.tubalabs.canai.board.ticket.advice;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;

/** Advice never participates in workflow prompt selection or interview readiness. */
@RequiredArgsConstructor
public final class BlockerMessages {
  private final ChildRecords<BlockerMessageDbo> records;

  public List<BlockerMessageDbo> history(AdviceSubject subject) {
    return records.requireAll(subject.ticketId()).stream()
        .filter(row -> row.subject().equals(subject))
        .sorted(Comparator.comparingLong(BlockerMessageDbo::sequence)).toList();
  }

  /** Called with the ticket lock held after checking the subject and conversation revision. */
  public BlockerMessageDbo begin(AdviceSubject subject, long sequence, String message,
      EngineChoice engine, String prompt) {
    return records.create(subject.ticketId(), () -> new BlockerMessageDbo(subject.ticketId(),
        UUID.randomUUID(), subject.reference(), subject.question(), sequence, records.board().now(),
        message, engine, prompt, Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty()));
  }

  public void finish(BlockerMessageDbo request, Optional<HarnessResult> result,
      Optional<String> answer, Optional<String> error) {
    records.edit(request.ticketId(), request.id(), saved -> {
      if (!saved.equals(request) || !saved.pending() || answer.isPresent() == error.isPresent()) {
        throw new IllegalStateException("Expected one result for the original advice request.");
      }
      return saved.toBuilder().answer(answer).error(error)
          .thread(answer.isPresent() ? result.flatMap(HarnessResult::threadId) : Optional.empty())
          .usage(result.flatMap(HarnessResult::usage)).build();
    });
  }
}
