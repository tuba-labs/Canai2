package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;

/** An approved product entry. memoryId remains a lookup alias for legacy ticket links. */
@JsonIgnoreProperties("title")
@Builder(toBuilder = true)
public record MemoryDbo(
    @NonNull String memoryId,
    boolean isFact,
    @NonNull List<String> category,
    @NonNull String memorySummary,
    @NonNull String memory,
    UUID entryId,
    boolean forceFact) {
  public static final int DEFAULT_MAX_FACT_CHARACTERS = 199;

  public MemoryDbo(String key, boolean fact, List<String> categories, String summary,
      String body) {
    this(key, fact, categories, summary, body, null, false);
  }

  public MemoryDbo {
    category = List.copyOf(category);
    entryId = entryId == null ? entryId(memoryId) : entryId;
    isFact = forceFact || isFact;
  }

  public static MemoryDbo draft(String filename, List<String> categories, String body) {
    return draft(filename, categories, "", body);
  }

  public static MemoryDbo draft(String filename, List<String> categories, String summary,
      String body) {
    return MemoryFile.prepare(new MemoryDbo(filename, false, categories, summary, body), filename);
  }

  public static MemoryDbo preview(String body) {
    return MemoryFile.preview(body);
  }

  public int characterCount() {
    return memory.codePointCount(0, memory.length());
  }

  /** Board policy can change independently of cached entries and saved review records. */
  public boolean fitsFact(int maximum) {
    return forceFact || characterCount() <= maximum;
  }

  /** Allocate legacy IDs deterministically so saved proposals and reviews keep their targets. */
  public static UUID entryId(String filename) {
    return UUID.nameUUIDFromBytes(("product:" + filename).getBytes(StandardCharsets.UTF_8));
  }

  public String revision() {
    final String text = memoryId + "\0" + String.join(", ", category) + "\n" + memory
        + (memorySummary.equals(MemoryFile.summary(memory)) ? "" : "\0summary\0" + memorySummary)
        + (forceFact ? "\0forceFact" : "");
    try {
      return HexFormat.of().formatHex(
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
