package org.tubalabs.canai.board.memories;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.ProductFinding;

/** One existing category. Other categories are consulted only for duplicate detection. */
public record ProductScope(String name, UUID id, List<String> aliases, List<String> alternateNames,
                           String instructions, List<String> approved, List<String> pending) {
  static ProductScope from(MemoryCache cache, String name, UUID id) {
    cache.aliases().requireCurrent(name, id);
    if (!cache.categories().contains(name)) {
      throw new MemoryReviewConflict("Category unavailable. Reopen the category editor.");
    }
    final String key = MemoryCategoryName.key(name);
    final List<String> aliases = cache.aliases().targets().entrySet().stream()
        .filter(item -> item.getValue().equals(name) && !item.getKey().equals(key))
        .map(Map.Entry::getKey).sorted().toList();
    final String instructions = cache.instructions().getOrDefault(key,
        new CategoryInstructionsDbo(name, "")).markdown();
    final List<String> approved = cache.byCategory(List.of(name)).stream()
        .map(MemoryDbo::memory).sorted().toList();
    final List<String> pending = cache.reviews().pending().stream()
        .filter(item -> !item.lesson() && item.proposal() instanceof MemoryProposal.Create create
            && cache.aliases().selection(create.categories()).contains(name))
        .map(item -> item.proposal().content()).toList();
    return new ProductScope(name, id, aliases, CategoryNames.alternate(instructions),
        instructions, approved, pending);
  }

  List<ProductFinding> additions(MemoryCache cache, List<ProductFinding> findings) {
    final ProductScope current = from(cache, name, id);
    if (!current.instructions.equals(instructions) || !current.aliases.equals(aliases)) {
      throw new MemoryReviewConflict("Category guidance changed. Reopen the category editor.");
    }
    final Set<String> known = knownContent(cache);
    return findings.stream()
        .filter(item -> item.kind() == ProductFinding.Kind.PRODUCT && name.equals(item.category()))
        .filter(item -> known.add(KnowledgeChange.contentKey(item.content()))).toList();
  }

  static Set<String> knownContent(MemoryCache cache) {
    final Set<String> known = new HashSet<>();
    cache.all().forEach(item -> known.add(KnowledgeChange.contentKey(item.memory())));
    cache.reviews().all().stream().filter(item -> !item.lesson())
        .forEach(item -> known.add(KnowledgeChange.contentKey(item.proposal().content())));
    return known;
  }
}
