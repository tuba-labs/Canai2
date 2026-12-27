package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.tools.MetadataText;

/** A review pins each saved entry independently. Never hold the catalog lock during generation. */
public record SummaryReview(MemoryService products, LessonService lessons, int factLimit) {

  public record Entry(Kind kind, UUID id, String category, String revision, String summary) {
    static Entry product(MemoryDbo item) {
      return new Entry(Kind.PRODUCT, item.entryId(), group(item.category()),
          item.revision(), item.memorySummary());
    }

    static Entry lesson(LessonDbo item) {
      return new Entry(Kind.LESSON, item.entryId(), group(item.categories()),
          item.revision().toString(), item.summary());
    }

    private static String group(List<String> names) {
      return MemoryCategoryName.assigned(names).orElse("Uncategorized");
    }

    public int length() {
      return summary.codePointCount(0, summary.length());
    }

    public void validate(String suggestion) {
      if (suggestion == null || !MetadataText.singleLine(suggestion)
          || suggestion.codePoints().allMatch(c -> Character.isWhitespace(c)
              || Character.isSpaceChar(c))
          || suggestion.codePointCount(0, suggestion.length()) > length()) {
        throw new IllegalArgumentException("Expected a concise single-line summary.");
      }
    }
  }

  public List<Entry> entries() {
    synchronized (products) {
      return Stream.concat(products.getMemories().stream().filter(item -> !item.fitsFact(factLimit))
              .map(Entry::product), lessons.display().stream().map(Entry::lesson))
          .sorted(Comparator.comparing(Entry::category).thenComparing(Entry::summary)
              .thenComparing(Entry::id)).toList();
    }
  }

  public String text(Entry entry) throws IOException {
    synchronized (products) {
      return switch (entry.kind()) {
        case PRODUCT -> product(entry).memory();
        case LESSON -> lesson(entry).content();
      };
    }
  }

  public Entry apply(Entry entry, String suggestion) throws IOException {
    synchronized (products) {
      if (entry.kind() == Kind.PRODUCT) {
        final MemoryDbo current = product(entry);
        entry.validate(suggestion);
        if (!suggestion.equals(current.memorySummary())) {
          products.rename(current.entryId(), suggestion);
        }
        return Entry.product(products.find(current.entryId()).orElseThrow());
      }
      final LessonDbo current = lesson(entry);
      entry.validate(suggestion);
      return suggestion.equals(current.summary()) ? entry
          : Entry.lesson(lessons.rename(current, suggestion));
    }
  }

  private MemoryDbo product(Entry entry) {
    final MemoryDbo item = products.find(entry.id()).orElseThrow(SummaryReview::deleted);
    if (item.fitsFact(factLimit)) {
      throw new MemoryReviewConflict(item.forceFact()
          ? "Force fact is enabled. This entry is no longer eligible."
          : "This entry is a fact. Only reference and Lesson summaries can be edited.");
    }
    check(entry, Entry.product(item));
    return item;
  }

  private LessonDbo lesson(Entry entry) throws IOException {
    final LessonDbo item = lessons.find(entry.id()).orElseThrow(SummaryReview::deleted);
    check(entry, Entry.lesson(item));
    return item;
  }

  private static void check(Entry reviewed, Entry current) {
    if (!reviewed.equals(current)) {
      throw new MemoryReviewConflict("This entry changed. Review the current version.");
    }
  }

  private static MemoryReviewConflict deleted() {
    return new MemoryReviewConflict("This entry was deleted.");
  }
}
