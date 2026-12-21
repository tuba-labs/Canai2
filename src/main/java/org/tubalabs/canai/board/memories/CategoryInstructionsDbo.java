package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.UUID;
import lombok.NonNull;

/** One optional Markdown document per board category. */
public record CategoryInstructionsDbo(@NonNull String category, @NonNull String markdown) {
  public String revision() {
    return markdown.isEmpty() ? "" : UUID.nameUUIDFromBytes(markdown.getBytes(UTF_8)).toString();
  }
}
