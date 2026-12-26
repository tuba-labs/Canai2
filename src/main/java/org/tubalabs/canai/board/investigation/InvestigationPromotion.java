package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.annotation.JsonProperty;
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
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.PromotionAttempt.Item;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Each reviewed draft has an independent receipt, including across interrupted batch saves. */
@RequiredArgsConstructor
public final class InvestigationPromotion {
  public static final TicketPriority PRIORITY = TicketPriority.MEDIUM;

  private final InvestigationStore store;
  private final TicketGitRepoStorage tickets;

  public List<TicketId> create(Conversation chat, UUID turnId, List<? extends Review> selected,
      String user) throws IOException {
    final Turn turn = chat.suggestions(turnId);
    if (selected == null || selected.isEmpty()
        || selected.stream().anyMatch(java.util.Objects::isNull)) {
      throw new IllegalArgumentException("Select at least one valid ticket proposal.");
    }
    synchronized (tickets.dependencies()) {
      try {
        return promote(chat, turn, selected, user);
      } finally {
        store.invalidate(chat.header().id());
      }
    }
  }

  private List<TicketId> promote(Conversation chat, Turn turn, List<? extends Review> selected,
      String user) throws IOException {
    final Map<Integer, PromotionDbo> receipts = new HashMap<>();
    for (final PromotionDbo record : turn.promotions()) {
      if (receipts.put(record.number(), record) != null) {
        throw new InvestigationConflict("Resolve duplicate promotion receipts first.");
      }
    }
    final Optional<PromotionAttempt> pending = store.attempts.pending(turn.message());
    final PromotionTargets targets = new PromotionTargets(tickets, chat.header().id());
    final PromotionAttempt attempt;
    final List<Review> ordered;
    if (pending.isPresent()) {
      attempt = pending.get();
      ordered = new ArrayList<>(selected);
      ordered.sort(Comparator.comparingInt(Review::number));
      if (!ordered.equals(attempt.items().stream().map(Item::selection).toList())) {
        throw new InvestigationConflict("Resume the previously reviewed selection first.");
      }
    } else {
      final BoardSettingsDbo defaults = turn.message().defaults(tickets.ticketDefaults());
      ordered = new PromotionPlan(turn, number -> PromotionPlan.suggested(turn, number,
          defaults.markReadyByDefault(), defaults.skipDesignByDefault(),
          defaults.aiTestsByDefault(), turn.proposal(number).dependsOn())).expand(selected);
      validate(chat, ordered, receipts, targets);
      final List<Item> items = ordered.stream()
          .filter(edit -> !published(receipts.get(edit.number())))
          .map(edit -> item(turn, edit, receipts.get(edit.number()))).toList();
      attempt = new PromotionAttempt(UUID.randomUUID(), items);
      if (!items.isEmpty()) {
        PromotionDrafts.validate(turn, items, tickets, store, chat);
        store.attempts.begin(turn.message(), attempt);
      }
    }
    if (!attempt.items().isEmpty()) {
      new PromotionPublisher(store, tickets, targets).publish(chat, turn, attempt, receipts, user);
      store.attempts.finish(turn.message(), attempt.id());
    }
    return ordered.stream().map(edit -> receipts.get(edit.number()).ticketId()).toList();
  }

  private Item item(Turn turn, Review review, PromotionDbo previous) {
    final Optional<Registration> editor = review instanceof Registration form
        ? Optional.of(form) : Optional.empty();
    final PromotionDbo receipt = previous != null ? previous : new PromotionDbo(
        turn.message().id(), UUID.randomUUID(), review.number(),
        editor.map(form -> form.rewrite().candidate()).orElseGet(tickets.tickets()::newDraftId),
        false);
    return new Item(receipt, review.selection(), editor);
  }

  private static boolean published(PromotionDbo receipt) {
    return receipt != null && receipt.published();
  }

  private void validate(Conversation chat, List<Review> ordered,
      Map<Integer, PromotionDbo> receipts, PromotionTargets targets) {
    for (final Review review : ordered) {
      final Selection edit = review.selection();
      if (published(receipts.get(edit.number()))) {
        targets.resolve(receipts.get(edit.number()), Optional.empty());
        continue;
      }
      final List<TicketId> links = new ArrayList<>(edit.dependsOnTicketIds());
      for (final int number : edit.dependsOn()) {
        final PromotionDbo previous = receipts.get(number);
        if (published(previous)) {
          links.add(targets.resolve(previous, Optional.empty()).orElseThrow());
        }
      }
      if (review instanceof Registration editor) {
        if (editor.rewrite().registered().isPresent()) {
          throw new InvestigationConflict("This draft has already been registered.");
        }
        if (!editor.see().isEmpty()) {
          tickets.references().validate(editor.see());
        }
        links.addAll(editor.links());
        edit.validate(chat, editor.uploads());
      } else {
        edit.validate(chat, List.of());
      }
      if (!links.isEmpty()) {
        tickets.dependencies().validateNew(links);
      }
    }
  }

  public sealed interface Review permits Selection, Registration {
    Selection selection();

    default int number() {
      return selection().number();
    }
  }

  public record Registration(Selection selection, TicketDraft draft, List<TicketId> links,
                             List<TicketAttachmentUpload> uploads, TicketRewriteDraft rewrite,
                             List<TicketId> see) implements Review {
    public Registration(Selection selection, TicketDraft draft, List<TicketId> links,
        List<TicketAttachmentUpload> uploads, TicketRewriteDraft rewrite) {
      this(selection, draft, links, uploads, rewrite, List.of());
    }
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

  @Builder(toBuilder = true)
  public record Selection(@JsonDeserialize(using = ProposalNumber.class) int number,
                          String title, String text, List<String> goals,
                          List<String> categories, Set<UUID> attachmentIds,
                          @JsonProperty(required = true)
                          @JsonDeserialize(contentUsing = ProposalNumber.class)
                          List<Integer> dependsOn, boolean ready, boolean skipDesign,
                          boolean aiTests, TicketWork work,
                          @JsonProperty(required = true) List<TicketId> dependsOnTicketIds,
                          Map<String, String> templateValues)
      implements Review {
    public Selection(int number, String title, String text, List<String> goals,
        List<String> categories, Set<UUID> attachmentIds, List<Integer> dependsOn, boolean ready,
        boolean skipDesign, boolean aiTests, TicketWork work, List<TicketId> dependsOnTicketIds) {
      this(number, title, text, goals, categories, attachmentIds, dependsOn, ready, skipDesign,
          aiTests, work, dependsOnTicketIds, Map.of());
    }

    public Selection(int number, String title, String text, List<String> goals,
        List<String> categories, Set<UUID> attachmentIds, List<Integer> dependsOn, boolean ready,
        boolean skipDesign, boolean aiTests) {
      this(number, title, text, goals, categories, attachmentIds, dependsOn, ready, skipDesign,
          aiTests, null, List.of());
    }

    public Selection {
      templateValues = templateValues == null ? Map.of() : Map.copyOf(templateValues);
      goals = List.copyOf(goals);
      categories = List.copyOf(categories);
      attachmentIds = Set.copyOf(attachmentIds);
      dependsOn = List.copyOf(dependsOn);
      dependsOnTicketIds = List.copyOf(dependsOnTicketIds);
    }

    @Override
    public Selection selection() {
      return this;
    }

    void validate(Conversation chat, List<TicketAttachmentUpload> uploads) {
      TicketFields.title(title);
      categories.forEach(MemoryCategoryName::require);
      if (goals.stream().anyMatch(String::isBlank)) {
        throw new IllegalArgumentException("Check the testable goals.");
      }
      final Set<UUID> available = new HashSet<>(attachmentIds);
      if (uploads.stream().anyMatch(upload -> !available.add(upload.id()))
          || text.isBlank() || !available.containsAll(TicketAttachmentReferences.in(text))
          || goals.stream().anyMatch(goal ->
              !available.containsAll(TicketAttachmentReferences.in(goal)))
          || !chat.files().map(InvestigationFileDbo::id).toList().containsAll(attachmentIds)) {
        throw new IllegalArgumentException("Check the description and selected files.");
      }
    }
  }
}
