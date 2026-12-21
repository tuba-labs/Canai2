package org.tubalabs.canai.app.compatibility;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.memories.MemoryDbo;

public record Assessment(boolean directs, String explanation, List<Section> sections) {
  private static final ObjectMapper JSON = new ObjectMapper()
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
      .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES);

  public Assessment {
    sections = List.copyOf(sections);
    if (explanation.isBlank()) {
      throw new IllegalArgumentException("Missing assessment.");
    }
  }

  public enum Kind {
    INSTRUCTION, CONFLICT, PRODUCT, EQUIVALENT, EXTEND, TECHNICAL, AMBIGUOUS
  }

  public record Section(String file, String excerpt, Kind kind, String reason, String entry,
                        String title, String category) {
    public boolean selectable() {
      return !file.equalsIgnoreCase("AGENTS.md") && !file.endsWith("/AGENTS.md")
          && (kind == Kind.PRODUCT || kind == Kind.EQUIVALENT || kind == Kind.EXTEND);
    }

    public MemoryDbo existing(Map<UUID, MemoryDbo> entries) {
      return entry.isEmpty() ? null : entries.get(UUID.fromString(entry));
    }
  }

  public boolean warning() {
    return !directs || sections.stream().anyMatch(s -> s.kind() == Kind.CONFLICT);
  }

  static Assessment parse(String reply, Map<String, String> files, Map<UUID, MemoryDbo> entries)
      throws IOException {
    final Assessment result = JSON.readValue(reply, Assessment.class);
    for (final Section part : result.sections()) {
      if (part.excerpt().isBlank() || !files.getOrDefault(part.file(), "")
          .replace("\r\n", "\n").contains(part.excerpt())
          || (!part.entry().isEmpty() || part.kind() == Kind.EQUIVALENT
              || part.kind() == Kind.EXTEND) && part.existing(entries) == null
          || part.kind() == Kind.PRODUCT && (!part.entry().isEmpty() || part.title().isBlank()
              || part.category().isBlank() || part.category().contains(","))) {
        throw new IllegalArgumentException("Unverified document or Knowledge citation.");
      }
    }
    if (files.getOrDefault("AGENTS.md", "").isBlank()) {
      return new Assessment(false, "Missing or empty AGENTS.md. " + result.explanation(),
          result.sections());
    }
    if (result.directs() && result.sections().stream().noneMatch(s ->
        s.file().equals("AGENTS.md") && s.kind() == Kind.INSTRUCTION)) {
      throw new IllegalArgumentException("Missing authority citation.");
    }
    return result;
  }
}
