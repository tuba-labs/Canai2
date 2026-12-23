package org.tubalabs.canai.http.investigation.context;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.knowledge.KnowledgeFilter.Fields;

record ContextRow(String kind, String id, String title, List<String> body,
                  List<String> categories, List<String> keys, List<TicketId> dependencies,
                  String status, String created, Boolean archived) {
  static ContextRow ticket(TicketGitRepoStorage store, TicketId id) {
    final TicketMetadata ticket = store.metadata(id);
    final List<String> categories = store.categories().list(id).stream()
        .map(TicketMemoryCategoryDbo::categoryId).toList();
    return new ContextRow("ticket", id.value(), ticket.title(), List.of(store.description(id)),
        categories, categories.stream().map(MemoryCategoryName::key).toList(),
        store.dependencies().list(id).stream().filter(parent -> !store.isYolo(parent)).toList(),
        ticket.status().name(), date(ticket.created().toInstant()), ticket.completed().isPresent());
  }

  static ContextRow investigation(InvestigationDbo chat, List<String> messages) {
    return new ContextRow("investigation", chat.id().toString(), chat.title(), messages,
        List.of(), List.of(), List.of(), "", date(chat.created()), chat.archived());
  }

  static ContextRow knowledge(String kind, UUID id, Fields fields) {
    return new ContextRow(kind, id.toString(), fields.title(), List.of(fields.body()),
        fields.categories(), List.of(fields.categoryKey()), List.of(), "", "", null);
  }

  static ContextRow category(CategoryInstructionsDbo item) {
    return new ContextRow("category", item.category(), item.category(), List.of(item.markdown()),
        List.of(item.category()), List.of(MemoryCategoryName.key(item.category())), List.of(),
        "", "", null);
  }

  private static String date(Instant created) {
    return created.atOffset(ZoneOffset.UTC).toLocalDate().toString();
  }
}
