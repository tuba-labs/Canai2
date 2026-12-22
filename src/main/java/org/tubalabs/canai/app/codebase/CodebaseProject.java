package org.tubalabs.canai.app.codebase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.UUID;

/** One stable source path and native cache per local registration, outside both checkouts. */
public record CodebaseProject(Path root, Path executable) {
  static CodebaseProject forBoard(Path source, Path executable) {
    final UUID key = UUID.nameUUIDFromBytes(source.toAbsolutePath().normalize().toString()
        .getBytes(StandardCharsets.UTF_8));
    return new CodebaseProject(Path.of(System.getProperty("user.home"), ".canai-cbm-" + key),
        executable);
  }

  void prepare() throws IOException {
    if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) {
      if (root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
        Files.createDirectory(root, PosixFilePermissions.asFileAttribute(
            PosixFilePermissions.fromString("rwx------")));
      } else {
        Files.createDirectory(root);
      }
    }
    if (!root.toRealPath().equals(root) || Files.isSymbolicLink(cache())) {
      throw new IOException("Invalid index directory.");
    }
  }

  public Path cache() {
    return root.resolve("cache");
  }

  boolean indexed() {
    return Files.isRegularFile(cache().resolve("canai.db"), LinkOption.NOFOLLOW_LINKS);
  }

  public Path snapshot() {
    return root.resolve("source");
  }

  public ProcessBuilder command(String... args) {
    final ProcessBuilder builder = new ProcessBuilder().directory(root.toFile());
    builder.command().add(executable.toString());
    builder.command().addAll(List.of(args));
    builder.environment().keySet().removeIf(key -> key.startsWith("CBM_")
        || key.startsWith("GIT_") || key.startsWith("CANAI_"));
    builder.environment().put("CBM_CACHE_DIR", cache().toString());
    return builder.redirectError(ProcessBuilder.Redirect.DISCARD);
  }
}
