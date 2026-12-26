package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.Builder;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** An omitted selection keeps the previous choice. An explicit empty selection clears it. */
@Builder(toBuilder = true)
public record InvestigationMessage(Kind kind, String text, List<TicketAttachmentUpload> uploads,
                                   Optional<EngineChoice> initialEngine,
                                   Optional<List<String>> categories,
                                   Optional<InterviewStep> interview,
                                   Optional<TicketOrder> order,
                                   Optional<InvestigationTicket> ticket,
                                   Optional<DreamSnapshot> dream,
                                   Optional<CategoryDraft> sourceCategory,
                                   Optional<InterviewResults> results,
                                   Optional<FirstContext> context) {
  public InvestigationMessage(Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine, Optional<List<String>> categories,
      Optional<InterviewStep> interview, Optional<TicketOrder> order,
      Optional<InvestigationTicket> ticket, Optional<DreamSnapshot> dream,
      Optional<CategoryDraft> sourceCategory, Optional<InterviewResults> results) {
    this(kind, text, uploads, initialEngine, categories, interview, order, ticket, dream,
        sourceCategory, results, Optional.empty());
  }

  public InvestigationMessage(Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine, Optional<List<String>> categories,
      Optional<InterviewStep> interview, Optional<TicketOrder> order,
      Optional<InvestigationTicket> ticket, Optional<DreamSnapshot> dream,
      Optional<CategoryDraft> sourceCategory) {
    this(kind, text, uploads, initialEngine, categories, interview, order, ticket, dream,
        sourceCategory, Optional.empty());
  }

  public InvestigationMessage(Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine, Optional<List<String>> categories,
      Optional<InterviewStep> interview, Optional<TicketOrder> order) {
    this(kind, text, uploads, initialEngine, categories, interview, order, Optional.empty(),
        Optional.empty(), Optional.empty());
  }

  public InvestigationMessage(Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine, Optional<List<String>> categories,
      Optional<InterviewStep> interview) {
    this(kind, text, uploads, initialEngine, categories, interview, Optional.empty());
  }

  public InvestigationMessage(Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine, Optional<List<String>> categories) {
    this(kind, text, uploads, initialEngine, categories, Optional.empty());
  }

  public InvestigationMessage {
    if (interview.isPresent() && kind != Kind.CHAT) {
      throw new IllegalArgumentException("Interviews belong to the investigation chat.");
    }
    uploads = List.copyOf(uploads);
    categories = categories.map(List::copyOf);
  }

  public static List<String> existingCategories(MemoryService catalog, List<String> requested) {
    requested.forEach(MemoryCategoryName::require);
    final Set<String> keys = catalog.aliases().selection(requested).stream()
        .map(MemoryCategoryName::key).collect(Collectors.toSet());
    final List<String> names = catalog.listCategories().stream()
        .filter(name -> keys.contains(MemoryCategoryName.key(name))).toList();
    if (names.size() != keys.size()) {
      throw new IllegalArgumentException("Choose existing categories. Reload to update the list.");
    }
    return names;
  }

  List<String> selection(Conversation chat) {
    return kind == Kind.CHAT ? categories.orElseGet(chat::categories) : List.of();
  }
}
