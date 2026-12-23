package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Registration;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionAttempt.Item;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.tools.BoardFileSize;

/** The full editor owns its submitted fields. Quick registration uses the pinned proposal. */
final class PromotionDrafts {
  private PromotionDrafts() {
  }

  static void validate(Turn turn, List<Item> items, TicketGitRepoStorage tickets,
      InvestigationStore store, Conversation chat) throws IOException {
    for (final Item item : items) {
      if (draft(turn, item).type() == TicketType.YOLO) {
        if (!tickets.yoloEnabled()) {
          throw new IllegalArgumentException("YOLO tickets are disabled for this board.");
        }
        continue;
      }
      // Reject the entire selection before a pending batch would lock the chat.
      for (final UUID id : item.selection().attachmentIds()) {
        store.requireTicketFile(chat.header().id(), chat.file(id));
      }
      item.editor().ifPresent(form -> form.uploads().forEach(upload ->
          upload.size().ifPresent(BoardFileSize::requireFits)));
    }
  }

  static TicketDraft draft(Turn turn, Item item) {
    return item.editor().map(Registration::draft).orElseGet(() -> from(turn, item.selection()));
  }

  private static TicketDraft from(Turn turn, Selection edit) {
    final Optional<TicketOrder> order = turn.message().order();
    final Optional<TicketTemplateDbo> fields = order.map(TicketOrder::template)
        .map(TicketTemplate::fields);
    final TicketWork work = turn.message().automatic()
        ? Optional.ofNullable(edit.work()).orElse(TicketWork.IMPLEMENTATION)
        : turn.proposal(edit.number()).work();
    final TicketType type = work.type();
    final EngineChoice implementation = order.map(TicketOrder::implementation).orElseGet(() ->
        turn.proposal(edit.number()).implementationEngine().toChoice());
    final EngineChoice design = type == TicketType.MICRO_IMPLEMENTATION ? implementation
        : order.map(TicketOrder::design).orElseGet(() ->
            turn.proposal(edit.number()).designEngine().toChoice());
    return TicketDraft.builder().title(edit.title()).text(edit.text()).type(type)
        .maintenance(work.maintenance()).designEngine(design).implementationEngine(implementation)
        .priority(fields.map(TicketTemplateDbo::priority).orElse(InvestigationPromotion.PRIORITY))
        .color(fields.map(TicketTemplateDbo::color).filter(value -> !value.isEmpty())
            .map(CardColor::valueOf))
        .branchSuffix(type.implementation() ? fields.map(TicketTemplateDbo::branchSuffix)
            .orElse("") : "")
        .skipDesign((type.implementation() || type == TicketType.TEST_FEATURE) && edit.skipDesign())
        .aiTests(edit.aiTests()).build();
  }
}
