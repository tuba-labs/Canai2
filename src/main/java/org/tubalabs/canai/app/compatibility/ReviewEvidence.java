package org.tubalabs.canai.app.compatibility;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.type.LogicalType;
import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.app.compatibility.Assessment.Kind;
import org.tubalabs.canai.app.compatibility.Assessment.Section;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.DirectReply;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitDocuments.Snapshot;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;
import org.tubalabs.canai.integration.git.GitSkills.Target;

record ReviewEvidence(Assessment assessment, Snapshot source) {
  static final ObjectMapper JSON = JsonMapper.builder()
      .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
      .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
      .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
      .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
      .withCoercionConfig(LogicalType.Boolean, config -> config
          .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
          .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail))
      .build();

  static ReviewEvidence verify(String reply, GitDocuments git, Target target, Tree tree,
      Map<UUID, MemoryDbo> entries, boolean migration) throws IOException {
    final JsonNode data = JSON.readTree(reply);
    for (final JsonNode section : data.path("sections")) {
      if (section.isObject() && section.has("title") && !section.has("summary")) {
        final ObjectNode item = (ObjectNode) section;
        item.set("summary", item.remove("title"));
      }
    }
    (migration ? DirectReply.COMPATIBILITY : DirectReply.DISCOVERY).check(data.toString());
    return verify(JSON.readValue(reply, Assessment.class), git, target, tree, entries, migration);
  }

  static ReviewEvidence verify(Assessment result, GitDocuments git, Target target, Tree tree,
      Map<UUID, MemoryDbo> entries, boolean migration) {
    ReviewScope.validate(tree, result);
    final Set<String> cited = new HashSet<>();
    final Set<String> linkTargets = new HashSet<>();
    if (tree.files().containsKey("AGENTS.md")) {
      cited.add("AGENTS.md");
    }
    for (final Section part : result.sections()) {
      validate(part, result, entries, migration);
      cited.add(part.file());
      if (part.selectable()) {
        linkTargets.add(part.file());
      }
    }
    final Snapshot source = git.read(target, tree, cited, linkTargets);
    for (final Section part : result.sections()) {
      if (!source.files().get(part.file()).replace("\r\n", "\n").contains(part.excerpt())) {
        throw new IllegalArgumentException("Unverified excerpt.");
      }
    }
    if (migration) {
      DocumentChanges.validate(source.files(), result.sections());
    }
    if (source.files().getOrDefault("AGENTS.md", "").isBlank()) {
      final String prefix = "Missing or empty AGENTS.md. ";
      return new ReviewEvidence(result.toBuilder().directs(false)
          .explanation(result.explanation().startsWith(prefix) ? result.explanation()
              : prefix + result.explanation()).build(), source);
    }
    if (result.sections().stream().noneMatch(part -> part.file().equals("AGENTS.md")
        && (part.kind() == Kind.INSTRUCTION
            || !result.directs() && part.kind() == Kind.CONFLICT))) {
      throw new IllegalArgumentException("Missing authority citation.");
    }
    return new ReviewEvidence(result, source);
  }

  private static void validate(Section part, Assessment result, Map<UUID, MemoryDbo> entries,
      boolean migration) {
    final Kind kind = part.kind();
    if (!result.examined().contains(part.file()) || part.excerpt().isBlank()
        || part.reason().isBlank()) {
      throw new IllegalArgumentException("Missing document evidence.");
    }
    if (!migration && kind != Kind.INSTRUCTION && kind != Kind.CONFLICT && kind != Kind.OVERLAP) {
      throw new IllegalArgumentException("Unexpected migration findings.");
    }
    if (!part.entry().isEmpty() || kind == Kind.EQUIVALENT || kind == Kind.EXTEND
        || kind == Kind.OVERLAP) {
      final MemoryDbo match = part.existing(entries);
      if (match == null || !match.entryId().toString().equals(part.entry())) {
        throw new IllegalArgumentException("Unknown Knowledge entry.");
      }
    }
    if (kind == Kind.PRODUCT && (!part.entry().isEmpty() || part.summary().isBlank()
        || part.category().isBlank() || part.category().contains(","))) {
      throw new IllegalArgumentException("Invalid new requirement.");
    }
    if ((kind == Kind.PRODUCT || kind == Kind.EQUIVALENT || kind == Kind.EXTEND)
        && !part.selectable()) {
      throw new IllegalArgumentException("Cannot migrate this source.");
    }
  }
}
