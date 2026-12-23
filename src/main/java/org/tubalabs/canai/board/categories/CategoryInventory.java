package org.tubalabs.canai.board.categories;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.categories.CategoryEvidence.Entry;
import org.tubalabs.canai.board.categories.CategoryEvidence.Usage;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.CategoryUsage;

/** Read the archive too. Private ticket titles never leave the local board. */
public final class CategoryInventory {
  private final Map<String, List<Entry>> products = new HashMap<>();
  private final Map<String, List<Entry>> lessons = new HashMap<>();
  private final Map<String, List<Usage>> usage = new HashMap<>();

  private final Map<String, CardTint> colors;
  private final boolean discussion;
  private final CategoryAliases aliases;
  private final List<CategoryInstructionsDbo> categories;

  public CategoryInventory(MemoryService catalog, List<LessonDbo> advice) {
    this(catalog, advice, true, false);
  }

  public static CategoryInventory discussion(MemoryService catalog, List<LessonDbo> advice,
      boolean knowledge) {
    return new CategoryInventory(catalog, advice, knowledge, true);
  }

  private CategoryInventory(MemoryService catalog, List<LessonDbo> advice, boolean knowledge,
      boolean discussion) {
    this.discussion = discussion;
    aliases = catalog.aliases();
    colors = catalog.categoryColors();
    categories = catalog.categoryInstructions(catalog.listCategories());
    if (!knowledge) {
      return;
    }
    for (final MemoryDbo item : catalog.getMemories()) {
      final Entry entry = new Entry(item.entryId().toString(), item.memorySummary(),
          item.memory(), item.revision());
      add(products, item.category(), entry);
    }
    for (final LessonDbo item : advice) {
      final Entry entry = new Entry(item.entryId().toString(), item.summary(), item.content(),
          item.revision().toString());
      add(lessons, item.categories(), entry);
    }
  }

  public CategoryScan scan(TicketGitRepoStorage store) {
    for (final TicketId id : store.history().allIds()) {
      store.readSnapshot(id, () -> {
        include(store.metadata(id), store.categoryLinks(id));
        return null;
      });
    }
    return result();
  }

  public CategoryScan scan(List<CategoryUsage> records) {
    records.forEach(record -> include(record.ticket(), record.links()));
    return result();
  }

  private void include(TicketMetadata ticket, List<TicketMemoryCategoryDbo> links) {
    final boolean redact = discussion && ticket.type() == TicketType.YOLO;
    final String id = redact ? "" : ticket.id().value();
    final String title = ticket.type() == TicketType.YOLO ? "Private ticket" : ticket.title();
    final Set<String> seen = new HashSet<>();
    for (final TicketMemoryCategoryDbo link : links) {
      final String key = MemoryCategoryName.key(aliases.canonical(link.categoryId()));
      if (seen.add(key)) {
        usage.computeIfAbsent(key, ignored -> new ArrayList<>()).add(
            new Usage(id, title, link.id() + "/" + link.timestamp()));
      }
    }
  }

  private CategoryScan result() {
    return new CategoryScan(categories.stream().map(this::evidence).toList());
  }

  private CategoryEvidence evidence(CategoryInstructionsDbo item) {
    final String key = MemoryCategoryName.key(item.category());
    final List<String> retired = aliases.targets().entrySet().stream()
        .filter(entry -> entry.getValue().equals(item.category()) && !entry.getKey().equals(key))
        .map(Map.Entry::getKey).sorted().toList();
    final List<Entry> entries = sorted(products, key,
        Comparator.comparing(Entry::summary, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Entry::id));
    final String color = colors.containsKey(key) ? colors.get(key).rgb() : "";
    return new CategoryEvidence(item.category(), item.markdown(), retired,
        aliases.reference(item.category()), color, entries,
        sorted(lessons, key, Comparator.comparing(Entry::id)),
        List.copyOf(usage.getOrDefault(key, List.of())));
  }

  private static List<Entry> sorted(Map<String, List<Entry>> items, String key,
      Comparator<Entry> order) {
    return items.getOrDefault(key, List.of()).stream().sorted(order).toList();
  }

  private static void add(Map<String, List<Entry>> items, List<String> categories, Entry entry) {
    categories.stream().map(MemoryCategoryName::key).distinct()
        .forEach(key -> items.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry));
  }
}
