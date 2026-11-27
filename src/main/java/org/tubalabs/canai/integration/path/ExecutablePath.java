package org.tubalabs.canai.integration.path;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
final class ExecutablePath {
  private final List<Path> directories;
  private final List<String> suffixes;
  private final boolean windows;

  ExecutablePath() {
    this(System.getenv("PATH"), System.getenv("PATHEXT"),
        System.getProperty("os.name").startsWith("Windows"));
  }

  ExecutablePath(String searchPath, String pathExt, boolean windows) {
    this.windows = windows;
    directories = directories(searchPath, windows);
    suffixes = windows ? windowsSuffixes(pathExt) : List.of("");
  }

  boolean contains(String command) {
    return directories.stream().anyMatch(directory -> suffixes.stream()
        .map(suffix -> directory.resolve(command + suffix))
        .anyMatch(path -> Files.isRegularFile(path) && (windows || Files.isExecutable(path))));
  }

  private static List<Path> directories(String searchPath, boolean windows) {
    final List<Path> paths = new ArrayList<>();
    for (final String entry : Objects.toString(searchPath, "").split(File.pathSeparator)) {
      final String directory = windows ? entry.replace("\"", "") : entry;
      if (directory.isBlank()) {
        continue;
      }
      try {
        paths.add(Path.of(directory));
      } catch (final InvalidPathException ignored) {
        // Other PATH entries can still contain the command.
      }
    }
    return List.copyOf(paths);
  }

  private static List<String> windowsSuffixes(String pathExt) {
    final List<String> suffixes = new ArrayList<>(List.of(".exe", ".com", ".bat", ".cmd", ".ps1"));
    for (final String entry : Objects.toString(pathExt, "").split(";")) {
      final String suffix = entry.strip().toLowerCase(Locale.ROOT);
      if (suffix.matches("\\.[a-z0-9]+") && !suffixes.contains(suffix)) {
        suffixes.add(suffix);
      }
    }
    return List.copyOf(suffixes);
  }
}
