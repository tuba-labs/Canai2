package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.RepositoryFiles;

/** One immutable receipt per public finding or automatic decision. */
public final class DreamLog {
  private final RepositoryFiles files;
  private final Path original;
  private final Path directory;
  private final boolean publish;

  public DreamLog(Path root) throws IOException {
    this(root, true);
  }

  public DreamLog(Path root, boolean publish) throws IOException {
    this(root, publish, Optional.empty());
  }

  public DreamLog(Path root, boolean publish, Optional<String> separate) throws IOException {
    this.publish = publish;
    files = new RepositoryFiles(root.getParent());
    original = root.resolve("dream-posts");
    directory = separate.isEmpty() ? original : original.resolve("sites")
        .resolve(BlogLocation.destination(root, separate).getFileName());
  }

  public boolean enabled() {
    return publish;
  }

  public void append(DreamPostDbo post) throws IOException {
    final String name = post.id() + ".yml";
    final Path local = original.resolve("private").resolve(name);
    // A replay must keep the original disclosure decision and publishing repository.
    final Path path = existing(name).orElseGet(() ->
        publish || post.publicSummary().isPresent() ? directory.resolve(name) : local);
    if (!files.regular(path)) {
      files.writeText(path, new String(TicketYaml.bytes(post), StandardCharsets.UTF_8));
    } else if (!post.equals(TicketYaml.read(files, path, DreamPostDbo.class))) {
      throw new IOException("Conflicting dream log receipt.");
    }
  }

  private Optional<Path> existing(String name) throws IOException {
    final List<Path> folders = new ArrayList<>(List.of(original, original.resolve("private")));
    folders.addAll(files.entries(original.resolve("sites")));
    for (final Path folder : folders) {
      if (files.regular(folder.resolve(name))) {
        return Optional.of(folder.resolve(name));
      }
    }
    return Optional.empty();
  }

  List<Path> entries() throws IOException {
    return files.entries(directory).stream()
        .filter(path -> path.getFileName().toString().endsWith(".yml")).toList();
  }

  Optional<UUID> receipt(String name) throws IOException {
    final Path file = directory.resolve(name);
    return files.regular(file) ? Optional.of(UUID.fromString(files.text(file))) : Optional.empty();
  }

  void record(String name, UUID revision) throws IOException {
    files.writeText(directory.resolve(name), revision.toString());
  }

  List<DreamPostDbo> posts() throws IOException {
    final List<DreamPostDbo> posts = new ArrayList<>();
    for (final Path path : entries()) {
      posts.add(TicketYaml.read(files, path, DreamPostDbo.class));
    }
    posts.sort(Comparator.comparing(DreamPostDbo::at).reversed().thenComparing(DreamPostDbo::id));
    return List.copyOf(posts);
  }
}
