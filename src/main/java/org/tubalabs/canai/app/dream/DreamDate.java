package org.tubalabs.canai.app.dream;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.DreamFile;
import org.tubalabs.canai.tools.CanaiDirectory;

record DreamDate(String source, String board, Set<DreamFile> previous, Set<String> paths) {
  static DreamDate resolve(DreamEvidence git, Path source, Path board, String testing,
      String history, LocalDate date) {
    final Instant start = date.atStartOfDay(ZoneId.systemDefault()).toInstant();
    final String from = git.before(source, testing, start);
    final String base = git.before(board, history, start);
    return new DreamDate(from, base, from.isEmpty() ? Set.of() : Set.copyOf(git.tree(source, from)),
        base.isEmpty() ? Set.of() : git.changedPaths(board, base, history));
  }

  boolean changed(UUID id, KnowledgeVersion catalog, MemoryService products) {
    if (board.isEmpty()) {
      return true;
    }
    final MemoryDbo product = catalog.snapshot().products().get(id);
    return product == null
        ? paths.contains(CanaiDirectory.NAME + "/lessons/" + id + "/metadata.yml")
        : products.repositoryPath(product.memoryId()).filter(paths::contains).isPresent();
  }

  boolean changed(String category, KnowledgeVersion catalog) {
    final String folder = CanaiDirectory.NAME + "/memories/.categories/";
    final UUID file = UUID.nameUUIDFromBytes(MemoryCategoryName.key(category).getBytes(UTF_8));
    return board.isEmpty() || paths.contains(folder + file + ".md")
        || paths.contains(folder + catalog.aliases().reference(category) + ".category");
  }
}
