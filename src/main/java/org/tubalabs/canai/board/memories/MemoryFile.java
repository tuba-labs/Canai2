package org.tubalabs.canai.board.memories;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** The text format and derived fields of a saved memory. */
final class MemoryFile {
  private static final Pattern CATEGORY_SEPARATORS = Pattern.compile("[,\r\n]");

  private MemoryFile() {
  }

  static MemoryDbo preview(String body) {
    final String text = normalizeLineEndings(body);
    return new MemoryDbo("preview", isFact(text), List.of(), summary(text), text);
  }

  static MemoryDbo read(String filename, String text) {
    final String normalized = normalizeLineEndings(text);
    final int endOfHeader = normalized.indexOf('\n');
    final String header = endOfHeader < 0 ? normalized : normalized.substring(0, endOfHeader);
    final String content = endOfHeader < 0 ? "" : normalized.substring(endOfHeader + 1);
    // Keep legacy headers readable so an operator can reassign the entry.
    final List<String> categories = header.isBlank() ? List.of()
        : Arrays.stream(header.split(",", -1)).map(MemoryFile::category).distinct().toList();
    return new MemoryDbo(filename, isFact(content), categories, summary(content), content);
  }

  static MemoryDbo prepare(MemoryDbo memory, String filename) {
    MemoryCategoryName.single(memory.category());
    final String content = normalizeLineEndings(memory.memory());
    return memory.toBuilder()
        .memoryId(filename)
        .isFact(isFact(content))
        .memorySummary(memory.memorySummary().isBlank()
            ? summary(content) : memory.memorySummary())
        .memory(content)
        .build();
  }

  static String write(MemoryDbo memory) {
    return MemoryCategoryName.single(memory.category()) + "\n" + memory.memory();
  }

  private static String category(String category) {
    final String name = category.strip();
    if (name.isEmpty() || CATEGORY_SEPARATORS.matcher(category).find()) {
      throw new IllegalArgumentException("Categories must be nonempty single-line names "
          + "without commas.");
    }
    return name;
  }

  private static boolean isFact(String content) {
    return content.codePointCount(0, content.length()) <= MemoryDbo.DEFAULT_MAX_FACT_CHARACTERS;
  }

  static String summary(String content) {
    final String first = content.lines().filter(line -> !line.isBlank()).findFirst().orElse("");
    return first.codePointCount(0, first.length()) < 200 ? first
        : first.substring(0, first.offsetByCodePoints(0, 160)) + "…";
  }

  private static String normalizeLineEndings(String text) {
    return text.replace("\r\n", "\n").replace('\r', '\n');
  }
}
