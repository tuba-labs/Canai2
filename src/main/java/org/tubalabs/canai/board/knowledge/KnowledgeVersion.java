package org.tubalabs.canai.board.knowledge;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** A content-addressed, immutable view containing only approved products and published Lessons. */
public record KnowledgeVersion(String revision, KnowledgeSnapshot snapshot, List<String> categories,
                               Map<UUID, KnowledgeOrigin> origins, CategoryAliases aliases) {
  private static final ObjectMapper JSON = new ObjectMapper()
      .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

  public KnowledgeVersion {
    categories = List.copyOf(categories);
    origins = Map.copyOf(origins);
  }

  public static KnowledgeVersion disabled() {
    return new KnowledgeVersion("", new KnowledgeSnapshot(Map.of(), Map.of()), List.of(),
        Map.of(), CategoryAliases.NONE);
  }

  public static KnowledgeVersion capture(Path board, KnowledgeSnapshot snapshot,
      List<String> categories, Map<UUID, KnowledgeOrigin> origins) throws IOException {
    return capture(board, snapshot, categories, origins, CategoryAliases.NONE);
  }

  public static KnowledgeVersion capture(Path board, KnowledgeSnapshot snapshot,
      List<String> categories, Map<UUID, KnowledgeOrigin> origins, CategoryAliases aliases)
      throws IOException {
    final String content = JSON.writeValueAsString(new Catalog(snapshot, categories, origins,
        aliases.equals(CategoryAliases.NONE) ? null : aliases));
    final String revision = objectId(content);
    final RepositoryFiles files = new RepositoryFiles(board);
    final Path target = path(board, revision);
    if (!files.regular(target)) {
      files.writeText(target, content);
    } else if (!files.text(target).equals(content)) {
      throw new IOException("A saved knowledge revision is inconsistent.");
    }
    return new KnowledgeVersion(revision, snapshot, categories, origins, aliases);
  }

  public static KnowledgeVersion read(Path board, String revision) throws IOException {
    if (!MergeRefs.validCommit(revision)) {
      throw new IOException("Invalid knowledge revision.");
    }
    final RepositoryFiles files = new RepositoryFiles(board);
    final String text = files.text(path(board, revision));
    if (!revision.equals(objectId(text))) {
      throw new IOException("Knowledge revision unavailable.");
    }
    final Catalog catalog = JSON.readValue(text, Catalog.class);
    return new KnowledgeVersion(revision, catalog.snapshot(), catalog.categories(),
        catalog.origins(), catalog.aliases() == null ? CategoryAliases.NONE : catalog.aliases());
  }

  private static Path path(Path board, String id) {
    return board.resolve(CanaiDirectory.NAME).resolve("knowledge/.revisions").resolve(id + ".json");
  }

  // Git blob identity allows one revision to be captured inside an existing ticket read lock.
  private static String objectId(String text) {
    final byte[] body = text.getBytes(UTF_8);
    try {
      final MessageDigest git = MessageDigest.getInstance("SHA-1");
      git.update(("blob " + body.length + "\0").getBytes(UTF_8));
      return HexFormat.of().formatHex(git.digest(body));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  private record Catalog(KnowledgeSnapshot snapshot, List<String> categories,
                         Map<UUID, KnowledgeOrigin> origins, CategoryAliases aliases) {
  }
}
