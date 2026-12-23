package org.tubalabs.canai.board.ticket.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRequests;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRetries;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo.Operation;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo.State;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

/** Keep the original failure intact until independent checks authorize a normal retry or rework. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TicketRepairs {
  private final TicketGitRepoStorage store;
  private final ChildRecords<TicketRepairDbo> records;
  private final FileTickets tickets;
  private final FilePromptRequests prompts;
  private final FilePromptRetries retries;

  public List<TicketRepairDbo> history(TicketId id) {
    return records.requireAll(id).stream()
        .sorted(Comparator.comparingLong(TicketRepairDbo::ticketVersion)).toList();
  }

  public Optional<TicketRepairDbo> pending(TicketId id) {
    return history(id).reversed().stream().filter(TicketRepairDbo::pending).findFirst();
  }

  boolean handling(TicketId id) {
    final List<TicketRepairDbo> attempts = history(id);
    if (attempts.isEmpty()) {
      return false;
    }
    final TicketRepairDbo latest = attempts.getLast();
    return latest.pending() || latest.state() == State.VERIFIED
        && retries.current(id).filter(retry -> retry.id().equals(latest.blocker())).isPresent();
  }

  public Optional<Operation> offered(TicketMetadata ticket, UUID exchange) {
    if (pending(ticket.id()).isPresent() || store.recoveries().linked(ticket.id(), exchange)
        || store.leases().current(ticket.id()).isPresent()) {
      return Optional.empty();
    }
    return new RepairEligibility(store).operation(ticket, exchange);
  }

  public void queue(TicketId id, long version, UUID exchange) {
    queue(id, version, exchange, () -> false);
  }

  public void queue(TicketId id, long version, UUID exchange, IoSupplier<Boolean> buildEnabled) {
    store.readConsistently(id, () -> {
      final TicketDbo ticket = tickets.find(id).orElseThrow();
      if (ticket.version() != version) {
        throw changed();
      }
      final Operation operation = offered(ticket.metadata(), exchange).orElseThrow(
          TicketRepairs::changed);
      if (operation == Operation.BUILD && !buildEnabled.get()) {
        throw new IllegalArgumentException("Enable Verify build repair in Stage hooks or choose"
            + " Rework on latest testing branch.");
      }
      return tickets.saveWithChildren(ticket, (saved, write) -> {
        final TicketRepairDbo queued = new TicketRepairDbo(id, UUID.randomUUID(), saved.version(),
            exchange, operation, records.board().now(), State.QUEUED, "");
        records.stage(write, queued, Optional.empty());
        store.timeLog().stage(write, id, saved.version(), queued.requested(), Phase.QUEUED);
      });
    });
  }

  public void requireCurrent(TicketLeaseDbo lease, TicketRepairDbo attempt) {
    requireOwner(lease, attempt);
    final TicketMetadata ticket = store.metadata(lease.ticketId());
    if (ticket.version() != attempt.ticketVersion()
        || new RepairEligibility(store).operation(ticket, attempt.blocker())
            .filter(attempt.operation()::equals).isEmpty()) {
      throw changed();
    }
  }

  public TicketPromptRequestDbo start(TicketLeaseDbo lease, TicketRepairDbo attempt,
      RenderedPrompt prompt, EngineChoice engine) {
    final TicketId id = lease.ticketId();
    return store.readConsistently(id, () -> {
      requireCurrent(lease, attempt);
      if (attempt.state() != State.QUEUED || prompt.type() != PromptType.REPAIR
          || prompts.find(id, attempt.id()).isPresent()) {
        throw changed();
      }
      final TicketPromptRequestDbo request = new TicketPromptRequestDbo(id, attempt.id(),
          prompt.type(), prompt.text(), engine, prompts.nextTime(id), prompt.contextRevision());
      tickets.saveWithChildren(tickets.find(id).orElseThrow(), (saved, write) -> {
        records.stage(write, attempt.toBuilder().ticketVersion(saved.version()).state(State.RUNNING)
            .build(), Optional.of(attempt));
        prompts.stageInitial(write, id, List.of(new TicketPromptAttempt(request, Optional.empty())));
        store.timeLog().stage(write, id, saved.version(), records.board().now(), Phase.WORKING);
      });
      return request;
    });
  }

  public void fail(TicketLeaseDbo lease, TicketRepairDbo attempt, String reason) {
    final TicketId id = lease.ticketId();
    store.readConsistently(id, () -> {
      requireOwner(lease, attempt);
      return tickets.saveWithChildren(tickets.find(id).orElseThrow(), (saved, write) -> {
        records.stage(write, attempt.toBuilder().state(State.FAILED).result(reason).build(),
            Optional.of(attempt));
        store.timeLog().stage(write, id, saved.version(), records.board().now(), Phase.NEEDS_INPUT);
      });
    });
  }

  public void resume(TicketLeaseDbo lease, TicketRepairDbo attempt, String evidence) {
    final TicketId id = lease.ticketId();
    store.readConsistently(id, () -> {
      requireCurrent(lease, attempt);
      if (attempt.state() != State.RUNNING || store.promptResponses().find(id, attempt.id())
          .filter(response -> response.successfullyCalled()).isEmpty()) {
        throw changed();
      }
      final TicketDbo ticket = tickets.find(id).orElseThrow();
      final PromptType type = prompts.exchange(id, attempt.blocker()).orElseThrow().request().type();
      final Optional<TicketMergeDbo> merge = attempt.operation() == Operation.BUILD
          ? store.merges().find(id, TicketMergeDbo.key(id)) : Optional.empty();
      final TicketDbo next = ticket.toBuilder().ready(true).ticketSubState(merge.isPresent()
          ? Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)
          : ticket.ticketSubState()).build();
      return tickets.saveWithChildren(next, (saved, write) -> {
        records.stage(write, attempt.toBuilder().state(State.VERIFIED).result(evidence).build(),
            Optional.of(attempt));
        if (merge.isPresent()) {
          store.merges().stage(write, merge.get().toBuilder()
              .reworkExchange(Optional.of(attempt.blocker())).build(), merge);
        } else {
          retries.stage(write, id, attempt.blocker(), saved.version(), type);
        }
      });
    });
  }

  private void requireOwner(TicketLeaseDbo lease, TicketRepairDbo attempt) {
    store.leases().check(lease);
    if (pending(lease.ticketId()).filter(attempt::equals).isEmpty()) {
      throw changed();
    }
  }

  private static TicketOptimisticLockingException changed() {
    return new TicketOptimisticLockingException("The repair request or blocker changed.");
  }
}
