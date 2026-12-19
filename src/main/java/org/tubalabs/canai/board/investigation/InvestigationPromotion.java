package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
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
  public static final TicketPriority PRIORITY = TicketPriority.MEDIUM;

  private final InvestigationStore store;
  private final TicketGitRepoStorage tickets;

  public void create(Conversation chat, UUID turnId, List<Selection> selected, String user)
      throws IOException {
    final Turn turn = chat.latest().filter(t -> t.message().id().equals(turnId))
        .orElseThrow(() -> new InvestigationConflict("Reopen the latest ticket suggestions."));
    final Map<Integer, PromotionDbo> receipts = new HashMap<>();
    turn.promotions().forEach(record -> receipts.put(record.number(), record));
    final Set<Integer> available = new HashSet<>();
    receipts.values().stream().filter(PromotionDbo::published)
        .forEach(receipt -> available.add(receipt.number()));
    if (selected.isEmpty()) {
      throw new IllegalArgumentException("Select at least one ticket.");
    }
    final List<Selection> ordered = selected.stream()
        .sorted(java.util.Comparator.comparingInt(Selection::number)).toList();
    for (final Selection edit : ordered) {
      if (edit.number() < 1 || edit.number() > turn.proposals().size()
          || !available.containsAll(turn.proposals().get(edit.number() - 1).dependsOn())) {
        throw new IllegalArgumentException("Include the required earlier tickets.");
      }
      edit.validate(chat);
      available.add(edit.number());
    }
    for (final Selection edit : ordered) {
      final PromotionDbo previous = receipts.get(edit.number());
      if (previous == null || !previous.published()) {
        final PromotionDbo pending = previous != null ? previous : new PromotionDbo(
            turnId, UUID.randomUUID(), edit.number(), tickets.tickets().newDraftId(), false);
        store.receipts.save(turn.message(), pending);
        final TicketId id = publish(chat, turn, edit, pending, receipts, user);
        final PromotionDbo saved = pending.toBuilder().ticketId(id).published(true).build();
        store.receipts.save(turn.message(), saved);
        receipts.put(edit.number(), saved);
      }
    }
  }

  private TicketId publish(Conversation chat, Turn turn, Selection edit, PromotionDbo receipt,
      Map<Integer, PromotionDbo> receipts, String user) {
    final UUID id = chat.header().id();
    if (tickets.tickets().find(receipt.ticketId()).isPresent()
        && tickets.origins().find(receipt.ticketId(), receipt.id())
            .filter(origin -> origin.investigationId().equals(id)).isPresent()) {
      return receipt.ticketId();
    }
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
    final List<String> dependencies = proposal.dependsOn().stream()
        .map(number -> receipts.get(number).ticketId().value()).toList();
    final String suffix = dependencies.isEmpty() ? ""
        : "\n\nDepends on " + String.join(", ", dependencies) + ".";
    final TicketDraft draft = TicketDraft.builder()
        .title(edit.title()).text(rewrite(edit.text(), references) + suffix)
        .priority(PRIORITY).ready(edit.ready()).skipDesign(edit.skipDesign())
        .designEngine(proposal.designEngine().toChoice())
        .implementationEngine(proposal.implementationEngine().toChoice())
        .branchSuffix("").candidateId(Optional.of(receipt.ticketId())).build();
    final List<String> goals = edit.goals().stream().map(goal -> rewrite(goal, references)).toList();
    return tickets.register(draft, edit.categories(), goals, copies, user, List.of(),
        Optional.of(new Origin(id, receipt.id()))).id();
  }

  private static String rewrite(String text, Map<UUID, UUID> references) {
    String result = text;
    for (final Map.Entry<UUID, UUID> entry : references.entrySet()) {
      result = result.replace("${attachment:" + entry.getKey() + "}",
          "${attachment:" + entry.getValue() + "}");
    }
    return result;
  }

  public record Selection(int number, String title, String text, List<String> goals,
                          List<String> categories, Set<UUID> attachmentIds,
                          boolean ready, boolean skipDesign) {
    private void validate(Conversation chat) {
      TicketFields.title(title);
      if (text.isBlank() || !attachmentIds.containsAll(TicketAttachmentReferences.in(text))
          || goals.stream().anyMatch(goal ->
              !attachmentIds.containsAll(TicketAttachmentReferences.in(goal)))
          || !chat.files().map(InvestigationFileDbo::id).toList().containsAll(attachmentIds)) {
        throw new IllegalArgumentException("Check the description and selected files.");
      }
    }
  }
}
