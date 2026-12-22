package org.tubalabs.canai.board.knowledge.usage;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.time.Instant;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;

public record EntryVersionDbo(UUID entry, String summary, String content, Instant recorded) {
  public static EntryVersionDbo product(MemoryDbo item) {
    return new EntryVersionDbo(item.entryId(), item.memorySummary(), item.memory(), Instant.now());
  }

  public static EntryVersionDbo lesson(LessonDbo item) {
    return new EntryVersionDbo(item.entryId(), item.summary(), item.content(), Instant.now());
  }

  public UUID version() {
    final String text = summary.length() + ":" + summary + content;
    return UUID.nameUUIDFromBytes(text.getBytes(UTF_8));
  }
}
