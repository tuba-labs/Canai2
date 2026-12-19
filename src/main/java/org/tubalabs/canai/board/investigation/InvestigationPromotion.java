package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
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
import org.tubalabs.canai.board.investigation.PromotionAttempt.Item;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Origin;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;

/** Each reviewed draft has an independent receipt, including across interrupted batch saves. */
@RequiredArgsConstructor
public final class InvestigationPromotion {
  private final InvestigationStore store;
  private final TicketGitRepoStorage tickets;

  public void create(Conversation chat, UUID turnId, List<Selection> selected, String user)
      throws IOException {
    final Turn turn = chat.latest().filter(t -> t.message().id().equals(turnId))
        .orElseThrow(() -> new InvestigationConflict("Reopen the latest ticket suggestions."));
    synchronized (tickets.dependencies()) {
      promote(chat, turn, selected, user);
    }
  }

  private void promote(Conversation chat, Turn turn, List<Selection> selected, String user)
      throws IOException {
    final Map<Integer, PromotionDbo> receipts = new HashMap<>();
    for (final PromotionDbo record : turn.promotions()) {
      if (receipts.put(record.number(), record) != null) {
        throw new InvestigationConflict("Resolve duplicate promotion receipts first.");
      }
    }
    final Optional<PromotionAttempt> pending = store.attempts.pending(turn.message());
    if (selected == null || selected.stream().anyMatch(java.util.Objects::isNull)) {
      throw new IllegalArgumentException("Select valid ticket proposals.");
    }
    final List<Selection> ordered = selected.stream()
        .sorted(Comparator.comparingInt(Selection::number)).toList();
    if (pending.isPresent() && !ordered.equals(turn.pending())) {
      throw new InvestigationConflict("Resume the previously reviewed selection first.");
    }
    final UUID investigation = chat.header().id();
    final PromotionTargets targets = new PromotionTargets(tickets, investigation);
    validate(chat, turn, ordered, receipts, targets);
    final PromotionAttempt attempt;
    if (pending.isPresent()) {
      attempt = pending.get();
      if (tickets.batches().complete(attempt.id())) {
        store.attempts.finish(turn.message(), attempt.id());
        return;
      }
    } else {
      final List<Item> items = ordered.stream()
          .filter(edit -> !published(receipts.get(edit.number())))
          .map(edit -> new Item(receipts.getOrDefault(edit.number(), new PromotionDbo(
              turn.message().id(), UUID.randomUUID(), edit.number(),
              tickets.tickets().newDraftId(), false)), edit)).toList();
      if (items.isEmpty()) {
        return;
      }
      attempt = new PromotionAttempt(UUID.randomUUID(), items);
      store.attempts.begin(turn.message(), attempt);
    }
    for (final Item item : attempt.items()) {
      final PromotionDbo receipt = receipts.getOrDefault(item.selection().number(), item.receipt());
      if (!receipt.id().equals(item.receipt().id())) {
        throw new InvestigationConflict("Review changed promotion receipts.");
      }
      final List<TicketId> required = item.selection().dependsOn().stream()
          .map(number -> receipts.get(number).ticketId()).toList();
      final Optional<UUID> batch = Optional.of(attempt.id());
      final TicketId id = targets.resolve(receipt, batch).orElseGet(() ->
          publish(chat, turn, item.selection(), receipt, required, batch, user));
      final PromotionDbo saved = receipt.toBuilder().ticketId(id).published(true).build();
      store.receipts.save(turn.message(), saved);
      receipts.put(saved.number(), saved);
      if (!tickets.dependencies().list(id).equals(
          required.stream().sorted(Comparator.comparing(TicketId::value)).toList())
          || tickets.origins().find(id, receipt.id()).filter(origin ->
          origin.investigationId().equals(investigation) && origin.batch().equals(batch)).isEmpty()
          || tickets.metadata(id).ready()) {
        throw new InvestigationConflict("Review incomplete ticket " + id + " before resuming.");
      }
    }
    tickets.batches().publish(attempt.id());
    store.attempts.finish(turn.message(), attempt.id());
  }

  private static boolean published(PromotionDbo receipt) {
    return receipt != null && receipt.published();
  }

  private void validate(Conversation chat, Turn turn, List<Selection> ordered,
      Map<Integer, PromotionDbo> receipts, PromotionTargets targets) {
    if (ordered.isEmpty()) {
      throw new IllegalArgumentException("Select at least one ticket.");
    }
    final Set<Integer> seen = new HashSet<>();
    for (final Selection edit : ordered) {
      if (edit.number() < 1 || edit.number() > turn.proposals().size()
          || !seen.add(edit.number())) {
        throw new IllegalArgumentException("Check duplicate or invalid proposal numbers.");
      }
      edit.validate(chat);
      if (published(receipts.get(edit.number()))) {
        targets.resolve(receipts.get(edit.number()), Optional.empty());
      }
      final Set<Integer> unique = new HashSet<>();
      for (final int number : edit.dependsOn()) {
        if (number <= 0 || number >= edit.number() || !unique.add(number)) {
          throw new IllegalArgumentException("Choose distinct earlier prerequisites.");
        }
        if (!seen.contains(number)) {
          final PromotionDbo previous = receipts.get(number);
          if (!published(previous)) {
            throw new IllegalArgumentException("Ticket " + edit.number() + " requires ticket "
                + number + ". Include it or change Depends on.");
          }
          targets.resolve(previous, Optional.empty());
          tickets.batches().pending(previous.ticketId()).ifPresent(reason -> {
            throw new InvestigationConflict(reason);
          });
        }
      }
    }
  }

  private TicketId publish(Conversation chat, Turn turn, Selection edit, PromotionDbo receipt,
      List<TicketId> required, Optional<UUID> batch, String user) {
    final UUID id = chat.header().id();
    final Proposal proposal = turn.proposals().get(edit.number() - 1);
    final List<TicketAttachmentUpload> copies = new ArrayList<>();
    final Map<UUID, UUID> references = new HashMap<>();
    for (final UUID fileId : edit.attachmentIds()) {
      final InvestigationFileDbo file = chat.file(fileId);
      final UUID copy = UUID.randomUUID();
      references.put(fileId, copy);
      copies.add(new TicketAttachmentUpload(copy, file.name(), file.mediaType(),
          () -> store.open(id, file)));
    }
    final TicketDraft draft = new TicketDraft(edit.title(), rewrite(edit.text(), references),
        TicketPriority.MEDIUM, false, proposal.designEngine().toChoice(),
        proposal.implementationEngine().toChoice(), "", Optional.of(receipt.ticketId()));
    final List<String> goals = edit.goals().stream().map(goal -> rewrite(goal, references)).toList();
    return tickets.register(draft, edit.categories(), goals, copies, user, List.of(),
        Optional.of(new Origin(id, receipt.id(), batch)), required).id();
  }

  private static String rewrite(String text, Map<UUID, UUID> references) {
    String result = text;
    for (final Map.Entry<UUID, UUID> entry : references.entrySet()) {
      result = result.replace("${attachment:" + entry.getKey() + "}",
          "${attachment:" + entry.getValue() + "}");
    }
    return result;
  }

  public static final class ProposalNumber extends JsonDeserializer<Integer> {
    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context)
        throws IOException {
      if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
        return context.reportInputMismatch(Integer.class, "Expected a proposal number.");
      }
      return parser.getIntValue();
    }
  }

  public record Selection(@JsonDeserialize(using = ProposalNumber.class) int number,
                          String title, String text, List<String> goals,
                          List<String> categories, Set<UUID> attachmentIds,
                          @JsonDeserialize(contentUsing = ProposalNumber.class)
                          List<Integer> dependsOn) {
    public Selection {
      goals = List.copyOf(goals);
      categories = List.copyOf(categories);
      attachmentIds = Set.copyOf(attachmentIds);
      dependsOn = List.copyOf(dependsOn);
    }

    private void validate(Conversation chat) {
      TicketFields.title(title);
      categories.forEach(MemoryCategoryName::require);
      if (goals.stream().anyMatch(String::isBlank)) {
        throw new IllegalArgumentException("Check the testable goals.");
      }
      if (text.isBlank() || !attachmentIds.containsAll(TicketAttachmentReferences.in(text))
          || goals.stream().anyMatch(goal ->
              !attachmentIds.containsAll(TicketAttachmentReferences.in(goal)))
          || !chat.files().map(InvestigationFileDbo::id).toList().containsAll(attachmentIds)) {
        throw new IllegalArgumentException("Check the description and selected files.");
      }
    }
  }
}
