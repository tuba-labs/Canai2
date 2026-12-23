package org.tubalabs.canai.app.compatibility;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.memories.MemoryDbo;

@Builder(toBuilder = true)
public record Assessment(boolean complete, boolean directs, String explanation,
                         List<String> examined, List<String> locations, List<Section> sections) {
  public Assessment {
    examined = List.copyOf(examined);
    locations = List.copyOf(locations);
    sections = List.copyOf(sections);
    if (!complete || explanation.isBlank()) {
      throw new IllegalArgumentException("Incomplete assessment.");
    }
  }

  public enum Kind {
    INSTRUCTION, CONFLICT, OVERLAP, PRODUCT, EQUIVALENT, EXTEND, TECHNICAL, AMBIGUOUS
  }

  public record Section(String file, String excerpt, Kind kind, String reason, String entry,
                        @JsonAlias("title") String summary, String category) {
    public boolean selectable() {
      return file.matches("(?is).*\\.(md|markdown|mdx)")
          && !ReviewScope.instruction(file) && !file.startsWith(".agents/skills/")
          && !file.startsWith(".codex/skills/")
          && (kind == Kind.PRODUCT || kind == Kind.EQUIVALENT || kind == Kind.EXTEND);
    }

    public MemoryDbo existing(Map<UUID, MemoryDbo> entries) {
      return entry.isEmpty() ? null : entries.get(UUID.fromString(entry));
    }
  }

  public boolean warning() {
    return !directs || sections.stream().anyMatch(s -> s.kind() == Kind.CONFLICT);
  }
}
