package org.tubalabs.canai.board.configuration;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Exact configuration paths shared by migration, the editors and the Git index. */
public record ConfigurationFiles(Path checkout) {
  public static final String SETTINGS = "board-settings.yml";
  public static final String APPEARANCE = "appearance.yml";
  public static final String PROMPTS = "prompts/";
  public static final String BASELINES = PROMPTS + ".baselines/";
  public static final String RECOVERY = "Finish or revert the interrupted configuration save. "
      + "Compare .configuration-pending.json with .configuration.json and the board files, "
      + "back up both copies and move the reviewed pending file aside.";
  public static final String REVIEW = "Configuration changed. Compare both copies in Board "
      + "settings and accept only trusted changes. To keep local values, back up the board "
      + "files and restore the accepted copy from the registration's .configuration.json.";
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> NAMES = names();

  private static Set<String> names() {
    final Set<String> names = new HashSet<>(Set.of(SETTINGS, APPEARANCE));
    for (final PromptType type : PromptType.values()) {
      if (type != PromptType.MEMORY_CHOICE) {
        names.add(PROMPTS + type.filename());
        names.add(BASELINES + type.filename());
      }
    }
    return Set.copyOf(names);
  }

  public static boolean known(String name) {
    return NAMES.contains(name);
  }

  public static void requirePairs(Set<String> names) throws IOException {
    for (final String path : names) {
      if (!known(path) || (path.startsWith(PROMPTS)
          && !names.contains(path.startsWith(BASELINES)
              ? PROMPTS + path.substring(BASELINES.length())
              : BASELINES + path.substring(PROMPTS.length())))) {
        throw new IOException("Restore matching prompt and baseline files before syncing.");
      }
    }
  }

  public Map<String, String> read(boolean legacy) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(checkout.getParent());
    final Path root = checkout.resolve(CanaiDirectory.NAME);
    final Map<String, String> contents = new HashMap<>();
    read(files, root.resolve(SETTINGS), SETTINGS, contents);
    read(files, legacy ? checkout.resolveSibling(APPEARANCE) : root.resolve(APPEARANCE),
        APPEARANCE, contents);
    for (final String directory : Set.of(PROMPTS, BASELINES)) {
      for (final Path entry : files.entries(root.resolve(directory))) {
        final String name = directory + entry.getFileName();
        if (known(name)) {
          read(files, entry, name, contents);
        }
      }
    }
    return contents;
  }

  private static void read(RepositoryFiles files, Path path, String key,
      Map<String, String> contents) throws IOException {
    if (files.regular(path)) {
      if (Files.size(path) > 1024 * 1024) {
        throw new IOException("Review oversized configuration file " + key);
      }
      contents.put(key, files.text(path));
    }
  }

  public Optional<ConfigurationReceiptDbo> receipt() throws IOException {
    final Path path = checkout.resolveSibling(".configuration.json");
    final RepositoryFiles files = new RepositoryFiles(checkout.getParent());
    return files.regular(path) ? Optional.of(JSON.readValue(files.text(path),
        ConfigurationReceiptDbo.class)) : Optional.empty();
  }

  public void remember(ConfigurationReceiptDbo saved) throws IOException {
    new RepositoryFiles(checkout.getParent()).writeText(checkout.resolveSibling(
        ".configuration.json"), JSON.writeValueAsString(saved));
  }

  private Path pending() {
    return checkout.resolveSibling(".configuration-pending.json");
  }

  public void requireFinished() throws IOException {
    if (!Files.notExists(pending(), NOFOLLOW_LINKS)) {
      throw new IOException(RECOVERY);
    }
  }

  public Map<String, String> complete() throws IOException {
    requireFinished();
    final Map<String, String> current = read(false);
    requirePairs(current.keySet());
    if (!receipt().orElseGet(ConfigurationReceiptDbo::empty).accepted().equals(current)) {
      throw new IOException(REVIEW);
    }
    return current;
  }

  /** Write intent first. A crash leaves the last accepted generation readable and Git blocked. */
  public void install(Map<String, String> previous, ConfigurationReceiptDbo next)
      throws IOException {
    requireFinished();
    final Map<String, String> proposed = next.accepted();
    requirePairs(proposed.keySet());
    final RepositoryFiles files = new RepositoryFiles(checkout);
    final Set<String> names = new HashSet<>(previous.keySet());
    names.addAll(proposed.keySet());
    Files.writeString(pending(), JSON.writeValueAsString(next),
        StandardOpenOption.CREATE_NEW);
    for (final String name : names) {
      final Path path = checkout.resolve(CanaiDirectory.NAME).resolve(name);
      final String current = files.regular(path) ? files.text(path) : null;
      if (!known(name) || !Objects.equals(current, previous.get(name))) {
        throw new IOException(RECOVERY);
      }
      if (!proposed.containsKey(name)) {
        Files.delete(path);
      } else if (!proposed.get(name).equals(current)) {
        files.writeText(path, proposed.get(name));
      }
    }
    if (!proposed.equals(read(false))) {
      throw new IOException(RECOVERY);
    }
    remember(next);
    Files.delete(pending());
  }
}
