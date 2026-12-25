package org.tubalabs.canai.app.ticket.execution;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Create;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Update;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryIds;

/** Pinned IDs precede any current spelling. Older saved prompts may only have entry evidence. */
record ReplyCategories(KnowledgeVersion previous, KnowledgeVersion current,
                       List<TicketMemoryCategoryDbo> links) {
  KnowledgeBatch apply(KnowledgeBatch batch) {
    return new KnowledgeBatch(batch.ticketId(), batch.exchange(), batch.revisions(),
        batch.products().stream().map(this::assign).toList(),
        batch.lessons().stream().map(this::assign).toList(), batch.legacy());
  }

  private KnowledgeChange assign(KnowledgeChange change) {
    return switch (change) {
      case KnowledgeChange.Remove removal -> removal;
      case Create create -> new Create(create.summary(), create.content(),
          create.categories().stream().map(this::destination).toList());
      case Update update -> update.category() == null ? update : new Update(update.entryId(),
          update.summary(), update.content(), destination(update.category()), List.of(), List.of());
    };
  }

  private String destination(String name) {
    final String key = MemoryCategoryName.key(previous.aliases().canonical(name));
    if (previous.categories().stream().map(MemoryCategoryName::key).noneMatch(key::equals)) {
      return name;
    }
    final String reference = previous.aliases().primary(name).map(Object::toString)
        .orElseGet(() -> current.aliases().original(previous.aliases().canonical(name)));
    if (current.aliases().byId().containsKey(reference)) {
      return current.aliases().canonical(reference);
    }
    if (current.categories().stream().map(MemoryCategoryName::key).anyMatch(key::equals)) {
      return name;
    }
    final String old = previous.categories().stream()
        .filter(value -> MemoryCategoryName.key(value).equals(key)).findFirst().orElseThrow();
    for (final TicketMemoryCategoryDbo link : links) {
      if (link.mergedLinks().contains(TicketMemoryIds.category(link.ticketId(), old))
          && current.categories().contains(current.aliases().canonical(link.categoryId()))) {
        return current.aliases().canonical(link.categoryId());
      }
    }
    final Stream<String> products = previous.snapshot().products().values().stream()
        .filter(item -> MemoryCategoryName.key(item.category().getFirst()).equals(key))
        .map(item -> current.snapshot().products().get(item.entryId())).filter(Objects::nonNull)
        .map(MemoryDbo::category).map(List::getFirst);
    final Stream<String> lessons = previous.snapshot().lessons().values().stream()
        .filter(item -> MemoryCategoryName.key(item.categories().getFirst()).equals(key))
        .map(item -> current.snapshot().lessons().get(item.entryId())).filter(Objects::nonNull)
        .map(LessonDbo::categories).map(List::getFirst);
    final List<String> moved = Stream.concat(products, lessons).distinct().toList();
    return moved.size() == 1 ? moved.getFirst() : name;
  }
}
