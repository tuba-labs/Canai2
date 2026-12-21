package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** A completed plan turn pins the conversation, files and settings for all later batches. */
public final class TicketCreation {
  final InvestigationStore store;
  final InvestigationFiles files;
  final Turn turn;
  final TicketOrder order;
  final Conversation context;

  TicketCreation(InvestigationStore store, InvestigationFiles files, Conversation chat, UUID id) {
    this.store = store;
    this.files = files;
    turn = chat.turns().stream().filter(t -> t.message().id().equals(id)
        && t.message().automatic() && t.attempt().status() == ExchangeDbo.Status.COMPLETED)
        .findFirst().orElseThrow();
    order = turn.message().order().orElseThrow();
    context = new Conversation(chat.header(),
        List.copyOf(chat.turns().subList(0, chat.turns().indexOf(turn) + 1)));
  }

  public Conversation context() {
    return context;
  }

  public int maximum() {
    return turn.message().kind() == TurnDbo.Kind.SINGLE ? 1 : order.maximum();
  }

  Path directory() {
    return files.turn(turn.message());
  }

  public CreationStateDbo read() throws IOException {
    final Path file = directory().resolve("creation.yml");
    if (!files.regular(file)) {
      return CreationStateDbo.plan(turn);
    }
    final CreationStateDbo saved = files.read(file, CreationStateDbo.class);
    if (!saved.attempt().equals(turn.attempt().id())) {
      throw new IOException("Mismatched creation plan.");
    }
    return saved;
  }

  public CreationStateDbo save(CreationStateDbo state) throws IOException {
    final CreationStateDbo updated = state.toBuilder().revision(UUID.randomUUID()).build();
    files.save(directory().resolve("creation.yml"), updated);
    return updated;
  }

  public CreationLedger ledger(TicketGitRepoStorage tickets) throws IOException {
    return new CreationLedger(this, tickets, receipts());
  }

  List<PromotionDbo> receipts() throws IOException {
    return store.receipts.list(turn.message());
  }
}
