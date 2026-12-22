package org.tubalabs.canai.app.codebase;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

/** One stable source path and native cache per local registration, outside both checkouts. */
public record CodebaseProject(Path root, Path executable) {
  static CodebaseProject forBoard(Path source, Path executable) {
    final UUID key = UUID.nameUUIDFromBytes(source.toAbsolutePath().normalize().toString()
        .getBytes(StandardCharsets.UTF_8));
    return new CodebaseProject(Path.of(System.getProperty("user.home"), ".canai-cbm-" + key),
        executable);
  }

  public Path cache() {
    return root.resolve("cache");
  }

  boolean indexed() {
    return java.nio.file.Files.isRegularFile(cache().resolve("canai.db"));
  }

  public Path snapshot() {
    return root.resolve("source");
  }

  public ProcessBuilder command(String... args) {
    final ProcessBuilder builder = new ProcessBuilder().directory(root.toFile());
    builder.command().add(executable.toString());
    builder.command().addAll(java.util.List.of(args));
    builder.environment().keySet().removeIf(key -> key.startsWith("CBM_")
        || key.startsWith("GIT_") || key.startsWith("CANAI_"));
    builder.environment().put("CBM_CACHE_DIR", cache().toString());
    return builder.redirectError(ProcessBuilder.Redirect.DISCARD);
  }
}
