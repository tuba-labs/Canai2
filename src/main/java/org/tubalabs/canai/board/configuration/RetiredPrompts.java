package org.tubalabs.canai.board.configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Remove only the retired override and its review baseline. Each step is restartable. */
public final class RetiredPrompts {
  private static final String NAME = "micro-implementation.md";
  private static final Set<String> PATHS = Set.of(ConfigurationFiles.PROMPTS + NAME,
      ConfigurationFiles.BASELINES + NAME);

  private RetiredPrompts() {
  }

  public static boolean historical(String path) {
    return PATHS.contains(path);
  }

  public static void remove(Path root) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(root.getParent());
    for (final String name : PATHS) {
      final Path path = root.resolve(name);
      if (files.regular(path)) {
        Files.delete(path);
      }
    }
  }

  public static Optional<ConfigurationReceiptDbo> migrate(ConfigurationFiles files, Path source)
      throws IOException {
    final Optional<ConfigurationReceiptDbo> receipt = files.receipt();
    final Optional<ConfigurationReceiptDbo> retained = receipt.map(value -> {
      final Map<String, String> accepted = new HashMap<>(value.accepted());
      accepted.keySet().removeAll(PATHS);
      return value.toBuilder().accepted(accepted).build();
    });
    // A pending editor transaction must remain available for human recovery.
    if (Files.notExists(files.checkout().resolveSibling(".configuration-pending.json"),
        java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
      remove(source.resolve(CanaiDirectory.NAME));
      remove(files.checkout().resolve(CanaiDirectory.NAME));
      if (!retained.equals(receipt)) {
        files.remember(retained.orElseThrow());
      }
    }
    return retained;
  }
}
