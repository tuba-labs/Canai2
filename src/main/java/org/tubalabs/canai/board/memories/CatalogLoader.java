package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Publication;

/** Assemble the complete replacement before publishing any recovered exchanges. */
record CatalogLoader(MemoryFiles products, MemorySuggestionFiles suggestions) {
  MemoryCache load(List<KnowledgePublicationDbo> recovered) throws IOException {
    final KnowledgeFiles knowledge = suggestions.knowledge();
    final List<KnowledgePublicationDbo> publications = Stream.concat(
        knowledge.publications(true).stream(), recovered.stream())
        .sorted(Comparator.comparingLong(KnowledgePublicationDbo::order)
            .thenComparing(item -> item.origin().exchange().toString())).toList();
    final ReviewCache reviews = suggestions.load(publications);
    MemoryCache replacement = read(knowledge, publications, reviews);
    if (products.removals().recover(replacement)) {
      replacement = read(knowledge, publications, reviews);
    }
    for (final KnowledgePublicationDbo publication : recovered) {
      knowledge.publish(publication);
    }
    return replacement;
  }

  private MemoryCache read(KnowledgeFiles knowledge, List<KnowledgePublicationDbo> publications,
      ReviewCache reviews) throws IOException {
    final Map<Path, MemoryDbo> entries = products.load();
    // An interrupted acceptance may have written its product before the decision receipt.
    reviews.pending().stream().flatMap(item -> item.publication().stream())
        .filter(item -> !item.revision().equals(item.result().revision()))
        .map(Publication::result)
        .forEach(item -> entries.remove(products.path(item.memoryId()), item));
    final CategoryAliases aliases = products.instructions().merges().load();
    return new MemoryCache(entries, products.loadCategories(),
        products.instructions().load(), products.colors().load(), knowledge.lessons(publications),
        reviews, publications, aliases);
  }
}
