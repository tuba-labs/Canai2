package org.tubalabs.canai.board.knowledge.usage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.usage.ObservationDbo.Result;

record UsageReport(Set<UUID> supplied, Optional<Set<UUID>> used) {
  private static final JsonMapper JSON = JsonMapper.builder()
      .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

  static Optional<Set<UUID>> parse(String message, KnowledgeSnapshot snapshot) {
    try {
      final JsonNode entries = JSON.readTree(message).path("usedKnowledge");
      if (!entries.isArray()) {
        return Optional.empty();
      }
      final Set<UUID> ids = new HashSet<>();
      for (final JsonNode entry : entries) {
        final UUID id = UUID.fromString(entry.asText());
        if (!id.toString().equals(entry.asText()) || !ids.add(id)
            || !snapshot.products().containsKey(id) && !snapshot.lessons().containsKey(id)) {
          return Optional.empty();
        }
      }
      return Optional.of(Set.copyOf(ids));
    } catch (final JsonProcessingException | IllegalArgumentException invalid) {
      return Optional.empty();
    }
  }

  Set<UUID> entries() {
    final Set<UUID> ids = new HashSet<>(supplied);
    used.ifPresent(ids::addAll);
    return ids;
  }

  Result result(UUID entry) {
    if (!supplied.contains(entry)) {
      return Result.DISCOVERED;
    }
    return used.map(ids -> ids.contains(entry) ? Result.USED : Result.OMITTED)
        .orElse(Result.UNKNOWN);
  }
}
