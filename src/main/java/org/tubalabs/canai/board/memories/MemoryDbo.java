package org.tubalabs.canai.board.memories;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;

/** A memory identified by its filename in the source checkout. */
@Builder(toBuilder = true)
public record MemoryDbo(
    @NonNull String memoryId,
    boolean isFact,
    @NonNull List<String> category,
    @NonNull String memorySummary,
    @NonNull String memory) {
  public static final int FACT_CHARACTER_LIMIT = 200;

  public MemoryDbo {
    category = List.copyOf(category);
  }

  public static MemoryDbo draft(String filename, List<String> categories, String body) {
    return MemoryFile.prepare(new MemoryDbo(filename, false, categories, "", body), filename);
  }

  public int characterCount() {
    return memory.codePointCount(0, memory.length());
  }

  /** Stable lookup for the existing catalog, whose storage keys are immutable. */
  public UUID entryId() {
    return entryId(memoryId);
  }

  public static UUID entryId(String filename) {
    return UUID.nameUUIDFromBytes(("product:" + filename).getBytes(StandardCharsets.UTF_8));
  }

  public String revision() {
    final String text = memoryId + "\0" + MemoryFile.write(this);
    try {
      return HexFormat.of().formatHex(
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
