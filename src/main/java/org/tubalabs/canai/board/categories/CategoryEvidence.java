package org.tubalabs.canai.board.categories;

import java.util.List;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;

/** One side of a review. The model sees a bounded sample, approval checks all records. */
public record CategoryEvidence(String name, String instructions, List<String> aliases,
                               String categoryId, String color,
                               List<Entry> products, List<Entry> lessons, List<Usage> tickets) {
  public record Entry(String id, String summary, String content, String revision) {
    String excerpt() {
      return shorten(summary + " — " + content, 240);
    }

    List<String> material() {
      return List.of(id, summary, content);
    }
  }

  public record Usage(String id, String title, String revision) {
  }

  public CategoryInstructionsDbo document() {
    return new CategoryInstructionsDbo(name, instructions);
  }

  List<?> material() {
    return List.of(name, instructions, aliases, products.stream().map(Entry::material).toList(),
        lessons.stream().map(Entry::material).toList(), tickets.stream()
            .map(ticket -> List.of(ticket.id(), ticket.title())).distinct().toList());
  }

  Sample sample(int limit) {
    return new Sample(name, aliases, shorten(instructions, 1200), products.size(),
        products.stream().limit(limit).map(Entry::excerpt).toList(), lessons.size(),
        lessons.stream().limit(limit).map(Entry::excerpt).toList(), tickets.size(),
        tickets.stream().limit(limit).map(ticket -> shorten(ticket.title(), 120)).toList());
  }

  private static String shorten(String text, int limit) {
    return text.length() <= limit ? text : text.substring(0, limit) + "…";
  }

  record Sample(String category, List<String> aliases, String instructions, int productCount,
                List<String> products, int lessonCount, List<String> lessons, int ticketCount,
                List<String> ticketTitles) {
  }
}
