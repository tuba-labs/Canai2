package org.tubalabs.canai.board.ticket.persistence;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.tubalabs.canai.tools.StrictDouble.strict;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Strict adapter for the supported subset of the concrete board store. */
public final class MemoryTickets {
  public final TicketGitRepoStorage store = strict(TicketGitRepoStorage.class);
  private final MemoryRecords records;
  private final MemoryRegistration registration;

  public enum Failure {
    BEFORE_REGISTRATION, AFTER_REGISTRATION, BEFORE_BATCH_RECEIPT, AFTER_BATCH_RECEIPT
  }

  public MemoryTickets(Clock clock, BoardSettingsDbo defaults) throws IOException {
    records = new MemoryRecords(clock);
    final MemoryGoals goals = spy(new MemoryGoals(records));
    registration = new MemoryRegistration(records, goals);
    doReturn(goals).when(store).goals();
    doReturn(defaults).when(store).ticketDefaults();
    final MemoryChildren<TicketMergeDbo> merges = new MemoryChildren<>(records);
    doReturn(merges.repository).when(store).merges();
    doAnswer(call -> {
      final TicketId id = call.getArgument(0);
      return records.write(id, () -> {
        records.require(id);
        return call.<IoSupplier<?>>getArgument(1).get();
      });
    }).when(store).readConsistently(any(), any());
    doAnswer(call -> {
      final TicketId id = call.getArgument(0);
      return records.read(id, () -> records.require(id).metadata());
    }).when(store).metadata(any());
    doAnswer(call -> {
      final TicketId id = call.getArgument(0);
      return records.read(id, () -> {
        records.require(id);
        return call.<IoSupplier<?>>getArgument(1).get();
      });
    }).when(store).readSnapshot(any(), any());
    core();
    promotions();
  }

  public void failNext(Failure point) {
    if (!registration.failure.compareAndSet(null, point)) {
      throw new IllegalStateException("A failure is already scheduled.");
    }
  }

  private void core() {
    final TicketService tickets = strict(TicketService.class);
    final TicketHistoryService history = strict(TicketHistoryService.class);
    doReturn(tickets).when(store).tickets();
    doReturn(history).when(store).history();
    doAnswer(call -> records.ids()).when(history).allIds();
    doAnswer(call -> registration.candidate()).when(tickets).newDraftId();
    doAnswer(call -> registration.register(call.getArgument(0), List.of(), "fixture",
        Optional.empty(), List.of())).when(tickets).createTicket(any());
    doAnswer(call -> {
      final TicketId id = call.getArgument(0);
      return records.read(id, () -> Optional.ofNullable(records.tickets.get(id)));
    }).when(tickets).find(any());
    doAnswer(call -> records.ids().stream().map(records::require)
        .filter(ticket -> ticket.completed().isEmpty()).map(TicketDbo::metadata).toList())
        .when(tickets).listActive();
    doAnswer(call -> records.save(call.getArgument(0))).when(tickets).saveTicket(any());
    doAnswer(call -> registration.register(call.getArgument(0), call.getArgument(2),
        call.getArgument(4), Optional.empty(), List.of())).when(store)
        .register(any(), eq(List.of()), anyList(), eq(List.of()), anyString());
    doAnswer(call -> registration.register(call.getArgument(0), call.getArgument(2),
        call.getArgument(4), call.getArgument(6), List.of())).when(store)
        .register(any(), eq(List.of()), anyList(), eq(List.of()), anyString(), eq(List.of()),
            any());
    doAnswer(call -> registration.register(call.getArgument(0), call.getArgument(2),
        call.getArgument(4), call.getArgument(6), call.getArgument(7))).when(store)
        .register(any(), eq(List.of()), anyList(), eq(List.of()), anyString(), eq(List.of()),
            any(), anyList());
  }

  private void promotions() {
    final TicketDependencies dependencies = strict(TicketDependencies.class);
    final PromotionBatches batches = strict(PromotionBatches.class);
    doReturn(records.origins.repository).when(store).origins();
    doReturn(dependencies).when(store).dependencies();
    doReturn(batches).when(store).batches();
    doAnswer(call -> {
      final TicketId id = call.getArgument(0);
      return records.read(id, () -> records.links.get(records.require(id).id()));
    }).when(dependencies).list(any());
    doAnswer(call -> records.pending(call.getArgument(0))).when(batches).pending(any());
    doAnswer(call -> records.batches.contains(call.getArgument(0))).when(batches).complete(any());
    doAnswer(call -> {
      registration.fail(Failure.BEFORE_BATCH_RECEIPT);
      records.batches.add(call.<UUID>getArgument(0));
      registration.fail(Failure.AFTER_BATCH_RECEIPT);
      return null;
    }).when(batches).publish(any());
  }
}
