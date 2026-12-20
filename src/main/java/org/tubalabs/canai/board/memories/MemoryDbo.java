package org.tubalabs.canai.board.memories;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;

/** An approved product entry. memoryId remains a lookup alias for legacy ticket links. */
@Builder(toBuilder = true)
public record MemoryDbo(
    @NonNull String memoryId,
    boolean isFact,
    @NonNull List<String> category,
    @NonNull String memorySummary,
    @NonNull String memory,
    UUID entryId,
    String title) {
  public static final int DEFAULT_MAX_FACT_CHARACTERS = 199;

  public MemoryDbo(String key, boolean fact, List<String> categories, String summary,
      String body) {
    this(key, fact, categories, summary, body, null, null);
  }

  public MemoryDbo {
    category = List.copyOf(category);
    entryId = entryId == null ? entryId(memoryId) : entryId;
    title = title == null ? memoryId : title;
    if (!title.equals(memoryId) && (title.isBlank() || title.lines().count() != 1)) {
      throw new IllegalArgumentException("Enter a single-line entry title.");
    }
  }

  public static MemoryDbo draft(String filename, List<String> categories, String body) {
    return MemoryFile.prepare(new MemoryDbo(filename, false, categories, "", body), filename);
  }

  public static MemoryDbo preview(String body) {
    return MemoryFile.preview(body);
  }

  public int characterCount() {
    return memory.codePointCount(0, memory.length());
  }

  /** Board policy can change independently of cached entries and saved review records. */
  public boolean fitsFact(int maximum) {
    return characterCount() <= maximum;
  }

  /** Allocate legacy IDs deterministically so saved proposals and reviews keep their targets. */
  public static UUID entryId(String filename) {
    return UUID.nameUUIDFromBytes(("product:" + filename).getBytes(StandardCharsets.UTF_8));
  }

  public String revision() {
    // Retain the original revision format, including for legacy headers awaiting repair.
    final String text = memoryId + "\0" + String.join(", ", category) + "\n" + memory
        + (title.equals(memoryId) ? "" : "\0" + title)
        + (memorySummary.equals(MemoryFile.summary(memory)) ? "" : "\0summary\0" + memorySummary);
    try {
      return HexFormat.of().formatHex(
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
