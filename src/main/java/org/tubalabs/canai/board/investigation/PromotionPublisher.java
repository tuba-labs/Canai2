package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Registration;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionAttempt.Item;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Origin;

/** Publish in proposal order under the board dependency lock. */
@RequiredArgsConstructor
final class PromotionPublisher {
  private final InvestigationStore store;
  private final TicketGitRepoStorage tickets;
  private final PromotionTargets targets;

  void publish(Conversation chat, Turn turn, PromotionAttempt attempt,
      Map<Integer, PromotionDbo> receipts, String user) throws IOException {
    if (!tickets.batches().complete(attempt.id())) {
      final Set<Integer> verified = new HashSet<>();
      for (final Item item : attempt.items()) {
        final int number = item.selection().number();
        final PromotionDbo receipt = receipts.getOrDefault(number, item.receipt());
        if (!receipt.id().equals(item.receipt().id()) || verified.contains(number)) {
          throw new InvestigationConflict("Review changed promotion receipts.");
        }
        final List<TicketId> required = prerequisites(item, receipts, verified);
        final Optional<UUID> batch = Optional.of(attempt.id());
        final Origin origin = new Origin(chat.header().id(), receipt.id(), batch,
            turn.message().automatic() ? Optional.of(turn.message().id()) : Optional.empty());
        final TicketId id = targets.resolve(receipt, batch).orElseGet(() ->
            register(chat, turn, item, origin, required, user));
        verify(id, origin, required);
        final PromotionDbo saved = receipt.toBuilder().ticketId(id).published(true)
            .publishedAt(Optional.of(Instant.now())).build();
        store.receipts.save(turn.message(), saved);
        receipts.put(number, saved);
        verified.add(number);
      }
      tickets.batches().publish(attempt.id());
    }
    // A retry after publication must never overwrite subsequent user or workflow edits.
    for (final Item item : attempt.items()) {
      if (item.selection().ready()) {
        final PromotionDbo receipt = receipts.get(item.selection().number());
        if (receipt == null || !receipt.id().equals(item.receipt().id()) || !receipt.published()) {
          throw new InvestigationConflict("Restore the published ticket receipt before resuming.");
        }
        tickets.tickets().find(receipt.ticketId())
            .filter(ticket -> ticket.version() == 1 && !ticket.ready())
            .ifPresent(ticket -> tickets.tickets().saveTicket(
                ticket.toBuilder().ready(true).build()));
      }
    }
  }

  private List<TicketId> prerequisites(Item item, Map<Integer, PromotionDbo> receipts,
      Set<Integer> verified) {
    final List<TicketId> required = new ArrayList<>();
    for (final int number : item.selection().dependsOn()) {
      final PromotionDbo previous = receipts.get(number);
      if (previous == null || !previous.published()) {
        throw new InvestigationConflict("Restore the receipt for proposal " + number + ".");
      }
      if (!verified.contains(number)) {
        targets.resolve(previous, Optional.empty());
      }
      required.add(previous.ticketId());
    }
    item.editor().ifPresent(form -> required.addAll(form.links()));
    return required;
  }

  private void verify(TicketId id, Origin origin, List<TicketId> required) {
    final List<TicketId> sorted = required.stream()
        .sorted(Comparator.comparing(TicketId::value)).toList();
    if (!tickets.dependencies().list(id).equals(sorted) || tickets.metadata(id).ready()
        || tickets.origins().find(id, origin.proposal())
            .filter(saved -> saved.investigationId().equals(origin.investigation())
                && saved.batch().equals(origin.batch())
                && saved.creation().equals(origin.creation())).isEmpty()) {
      throw new InvestigationConflict("Review incomplete ticket " + id + " before resuming.");
    }
  }

  private TicketId register(Conversation chat, Turn turn, Item item, Origin origin,
      List<TicketId> required, String user) {
    final Selection edit = item.selection();
    final UUID id = chat.header().id();
    final List<TicketAttachmentUpload> copies = new ArrayList<>();
    item.editor().ifPresent(form -> copies.addAll(form.uploads()));
    final Map<UUID, UUID> references = new HashMap<>();
    for (final UUID fileId : edit.attachmentIds()) {
      final InvestigationFileDbo file = chat.file(fileId);
      final UUID copy = UUID.randomUUID();
      references.put(fileId, copy);
      copies.add(new TicketAttachmentUpload(copy, file.name(), file.mediaType(),
          () -> store.open(id, file)));
    }
    final Optional<TicketOrder> order = turn.message().order();
    final TicketDraft draft = item.editor().map(Registration::draft).orElseGet(() ->
        TicketDraft.builder().title(edit.title()).text(edit.text())
            .priority(InvestigationPromotion.PRIORITY).branchSuffix("")
            .skipDesign(edit.skipDesign()).aiTests(edit.aiTests())
            .designEngine(order.map(TicketOrder::design).orElseGet(() ->
                turn.proposal(edit.number()).designEngine().toChoice()))
            .implementationEngine(order.map(TicketOrder::implementation).orElseGet(() ->
                turn.proposal(edit.number()).implementationEngine().toChoice())).build());
    final TicketDraft fields = draft.toBuilder().ready(false)
        .text(rewrite(edit.text(), references))
        .candidateId(Optional.of(item.receipt().ticketId())).build();
    final List<String> goals = edit.goals().stream()
        .map(goal -> rewrite(goal, references)).toList();
    final TicketRewriteDraft pending = item.editor().map(Registration::rewrite)
        .orElseGet(() -> new TicketRewriteDraft(item.receipt().ticketId()));
    return pending.register(attempts -> tickets.register(fields, edit.categories(), goals, copies,
        user, attempts, Optional.of(origin), required).id());
  }

  private static String rewrite(String text, Map<UUID, UUID> references) {
    String result = text;
    for (final Map.Entry<UUID, UUID> entry : references.entrySet()) {
      result = result.replace("${attachment:" + entry.getKey() + "}",
          "${attachment:" + entry.getValue() + "}");
    }
    return result;
  }
}
