package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationService;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptDiagnostics;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRequests;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRetries;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.board.ticket.recovery.TicketRecoveries;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@RequiredArgsConstructor
final class FileTicketCancellations implements TicketCancellationService {
  private final TicketBoard board;
  private final FileTickets tickets;
  private final ChildRecords<TicketCancellationDbo> records;
  private final FilePromptRequests prompts;
  private final FilePromptRetries retries;
  private final FilePromptDiagnostics diagnostics;
  private final TicketPromptResponseService responses;
  private final Function<TicketId, Optional<TicketBlocker>> blockers;
  private final TicketRecoveries recoveries;
  private final AiTests aiTests;
  private final TicketWithdrawals withdrawals;

  @Override
  public List<TicketCancellationDbo> history(TicketId id) {
    return records.list(id).stream()
        .sorted(Comparator.comparingLong(TicketCancellationDbo::ticketVersion)
            .thenComparing(TicketCancellationDbo::id)).toList();
  }

  @Override
  public Optional<TicketCancellationDbo> current(TicketId id) {
    return board.readAt(id, dir -> {
      final TicketMetadata ticket = board.metadata(dir);
      if (ticket.status() != TicketStatus.DONE && ticket.ticketSubState()
          .filter(step -> step == TicketStatus.RUNNING.substate().CANCELING).isEmpty()) {
        return Optional.empty();
      }
      return records.list(id).stream()
          .filter(cancellation -> cancellation.ticketVersion() == ticket.version())
          .max(Comparator.comparing(TicketCancellationDbo::requestedAt));
    });
  }

  @Override
  public void request(TicketId id, long version, UUID blocker, String user, String comment) {
    board.at(id, dir -> {
      final TicketDbo ticket = tickets.find(id).orElseThrow();
      if (ticket.version() != version
          || ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().REVERTING::equals)
              .isPresent()
          || ticket.releaseCandidate().isPresent() || ticket.maintenance().isPresent()
          || ticket.type() == TicketType.YOLO || ticket.type() == TicketType.DREAMING
          || ticket.health().filter(state -> state.investigating()).isPresent()
          || blockers.apply(id).filter(current -> current.reference().equals(blocker)).isEmpty()) {
        throw changed();
      }
      if (ticket.type() == TicketType.TEST_FEATURE) {
        if (ticket.ready()) {
          throw changed();
        }
        final TicketDbo archive = ticket.toBuilder().status(TicketStatus.DONE)
            .ticketSubState(Optional.empty()).build();
        tickets.saveWithChildren(archive, (saved, write) -> records.stage(write,
            new TicketCancellationDbo(id, UUID.randomUUID(), saved.version(), user, board.now(),
                ticket.ticketSubState(), State.CANCELED, Optional.empty(),
                "Read-only check canceled. No repository cleanup required.", Optional.empty()),
            Optional.empty()));
        return null;
      }
      final TicketDbo canceling = ticket.toBuilder()
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().CANCELING))
          .ready(true).build();
      final TicketCancellationDbo queued = new TicketCancellationDbo(id, UUID.randomUUID(),
          Math.incrementExact(version), user, board.now(), ticket.ticketSubState(), State.QUEUED,
          Optional.empty(), "", Optional.empty());
      final Optional<AiReviewDbo> decision = aiTests.blocker(ticket.metadata()).map(item ->
          new AiReviewDbo(id, blocker, aiTests.revision(id).orElseThrow().source(),
              AiReviewDbo.Decision.CANCEL, user, board.now(), comment.strip()));
      tickets.saveWithChildren(canceling, (saved, write) -> {
        records.stage(write, queued, Optional.empty());
        if (decision.isPresent()) {
          aiTests.stage(write, decision.orElseThrow());
        }
      });
      return null;
    });
  }

  @Override
  public void archive(TicketCancellationDbo job, Optional<String> published) {
    final TicketId id = job.ticketId();
    board.at(id, directory -> {
      if (current(id).filter(job::equals).isEmpty()
          || job.state() != State.QUEUED && job.state() != State.RUNNING) {
        throw changed();
      }
      final TicketDbo ticket = tickets.find(id).orElseThrow();
      final Optional<TicketId> withdrawal = published.map(commit ->
          withdrawals.queue(ticket, job, commit, key -> records.edit(id, job.id(), previous ->
              previous.toBuilder().withdrawal(Optional.of(key)).build())));
      final String explanation = withdrawal.map(key -> "Withdrawal queued in " + key.value() + ".")
          .orElse("Canceled. No ticket changes were published to testing.");
      final TicketCancellationDbo pending = current(id).orElseThrow();
      final TicketDbo archive = ticket.toBuilder().status(TicketStatus.DONE)
          .ticketSubState(Optional.empty()).ready(false).build();
      tickets.saveWithChildren(archive, (saved, write) -> records.stage(write,
          pending.toBuilder().ticketVersion(saved.version()).state(State.CANCELED)
              .explanation(explanation).build(), Optional.of(pending)));
      return null;
    });
  }

  @Override
  public void retry(TicketId id, long version, UUID exchange, String confirmation) {
    board.at(id, dir -> {
      final TicketCancellationDbo failed = current(id).filter(TicketCancellationDbo::failed)
          .filter(job -> job.ticketVersion() == version
              && job.exchange().equals(Optional.of(exchange)))
          .orElseThrow(FileTicketCancellations::changed);
      return recoveries.retry(id, exchange, confirmation, () -> board.at(id, directory -> {
        try (final TicketWrite write = board.writes().begin(id, directory)) {
          final long queuedVersion = board.stageReadiness(write, directory, true);
          retries.stage(write, id, exchange, queuedVersion, PromptType.CANCEL);
          final TicketCancellationDbo queued = failed.toBuilder().state(State.QUEUED)
              .ticketVersion(queuedVersion).exchange(Optional.empty()).explanation("").build();
          records.stage(write, queued, Optional.of(failed));
          write.update();
          return queued;
        }
      }));
    });
  }

  @Override
  public Optional<TicketPromptRequestDbo> claim(TicketCancellationDbo queued, EngineChoice engine,
      RenderedPrompt prompt) {
    if (prompt.type() != PromptType.CANCEL
        || (queued.state() != State.QUEUED && queued.state() != State.RUNNING)) {
      throw new IllegalArgumentException("Expected queued cancellation work.");
    }
    final TicketId id = queued.ticketId();
    return board.at(id, dir -> current(id).filter(queued::equals)
        .isEmpty() ? Optional.empty() : Optional.of(claim(dir, queued, engine, prompt)));
  }

  private TicketPromptRequestDbo claim(Path dir, TicketCancellationDbo queued, EngineChoice engine,
      RenderedPrompt prompt) throws IOException {
    final TicketId id = queued.ticketId();
    final TicketPromptRequestDbo request = new TicketPromptRequestDbo(id, UUID.randomUUID(),
        PromptType.CANCEL, prompt.text(), engine, prompts.nextTime(id), prompt.contextRevision());
    try (final TicketWrite write = board.writes().begin(id, dir)) {
      final long version = board.stageReadiness(write, dir, false);
      final TicketCancellationDbo running = queued.toBuilder().state(State.RUNNING)
          .ticketVersion(version).exchange(Optional.of(request.id())).build();
      prompts.stageInitial(write, id, List.of(new TicketPromptAttempt(request, Optional.empty())));
      records.stage(write, running, Optional.of(queued));
      write.update();
    }
    return request;
  }

  @Override
  public void complete(TicketPromptRequestDbo request, PromptReply.Cancellation reply) {
    final TicketId id = request.ticketId();
    board.at(id, dir -> {
      final TicketCancellationDbo running = requireClaim(request);
      responses.find(id, request.id()).filter(TicketPromptResponseDbo::successfullyCalled)
          .orElseThrow(FileTicketCancellations::changed);
      final TicketDbo ticket = tickets.find(id).orElseThrow();
      final TicketDbo archive = ticket.toBuilder().status(TicketStatus.DONE)
          .ticketSubState(Optional.empty()).ready(false).build();
      tickets.saveWithChildren(archive, (saved, write) -> records.stage(write,
          running.toBuilder().ticketVersion(saved.version()).state(State.CANCELED)
              .explanation(reply.summary()).build(), Optional.of(running)));
      return null;
    });
  }

  @Override
  public void fail(TicketPromptRequestDbo request, State state, String explanation,
      Optional<TicketDiagnosticDbo> diagnostic) {
    if (state != State.FAILED && state != State.INVALID_REPLY) {
      throw new IllegalArgumentException("Expected a cancellation failure.");
    }
    board.at(request.ticketId(), dir -> {
      final TicketCancellationDbo running = requireClaim(request);
      return diagnostics.update(dir, records,
          running.toBuilder().state(state).explanation(explanation).build(), Optional.of(running),
          request.id(), diagnostic, true);
    });
  }

  private TicketCancellationDbo requireClaim(TicketPromptRequestDbo request) {
    if (request.type() != PromptType.CANCEL) {
      throw changed();
    }
    return current(request.ticketId()).filter(job -> job.state() == State.RUNNING)
        .filter(job -> job.exchange().filter(request.id()::equals).isPresent())
        .orElseThrow(FileTicketCancellations::changed);
  }

  private static TicketOptimisticLockingException changed() {
    return new TicketOptimisticLockingException("The ticket's pending operation changed.");
  }
}
