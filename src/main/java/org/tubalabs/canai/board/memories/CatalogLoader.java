package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Publication;

/** Assemble the complete replacement before publishing any recovered exchanges. */
@Slf4j
record CatalogLoader(MemoryFiles products, MemorySuggestionFiles suggestions) {
  MemoryCache load(List<KnowledgePublicationDbo> recovered) throws IOException {
    final KnowledgeFiles knowledge = suggestions.knowledge();
    final List<KnowledgePublicationDbo> publications = Stream.concat(
        knowledge.publications(true).stream(), recovered.stream())
        .sorted(Comparator.comparingLong(KnowledgePublicationDbo::order)
            .thenComparing(item -> item.origin().exchange().toString())).toList();
    final ReviewCache reviews = suggestions.load(publications);
    MemoryCache replacement = read(knowledge.lessons(publications), publications, reviews);
    if (suggestions.recoverDeletion(replacement)) {
      return load(recovered);
    }
    if (products.removals().recover(replacement)) {
      replacement = read(knowledge.lessons(publications), publications, reviews);
    }
    if (!recovered.isEmpty()) {
      final Set<UUID> blocked = RecoveryConflicts.check(replacement, recovered);
      if (!blocked.isEmpty()) {
        log.warn("Deferred knowledge publications with conflicting removals: {}", blocked);
        return load(recovered.stream()
            .filter(item -> !blocked.contains(item.origin().exchange())).toList());
      }
    }
    for (final KnowledgePublicationDbo publication : recovered) {
      knowledge.publish(publication);
    }
    return replacement;
  }

  MemoryCache read(LessonCache lessons, List<KnowledgePublicationDbo> publications,
      ReviewCache reviews) throws IOException {
    final Map<Path, MemoryDbo> entries = products.load();
    final MemoryCache loaded = new CategoryMigration(products, products.registry())
        .load(entries, lessons, reviews, publications);
    // The decision receipt can lag behind the product write. Compare resolved categories.
    final Map<Path, MemoryDbo> visible = new HashMap<>(loaded.memories());
    reviews.pending().stream().flatMap(item -> item.publication().stream())
        .filter(item -> !item.asLesson() && !item.revision().equals(item.result().revision()))
        .map(Publication::result)
        .forEach(item -> visible.remove(products.path(item.memoryId()), item));
    return visible.size() == entries.size() ? loaded
        : loaded.toBuilder().memories(visible).build();
  }
}
