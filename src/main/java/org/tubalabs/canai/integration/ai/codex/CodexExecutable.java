package org.tubalabs.canai.integration.ai.codex;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

final class CodexExecutable {
  private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

  private CodexExecutable() {
  }

  static Optional<Path> find(String command) {
    final Path configured;
    try {
      configured = Path.of(WINDOWS && !command.toLowerCase(Locale.ROOT).endsWith(".exe")
          ? command + ".exe" : command);
    } catch (final InvalidPathException ignored) {
      return Optional.empty();
    }
    if (configured.getRoot() != null || configured.getParent() != null) {
      return executable(configured);
    }
    final String searchPath = Objects.toString(System.getenv("PATH"), "");
    for (final String entry : searchPath.split(File.pathSeparator)) {
      if (entry.isBlank()) {
        continue;
      }
      final Path bin;
      try {
        bin = Path.of(WINDOWS ? entry.replace("\"", "") : entry);
      } catch (final InvalidPathException ignored) {
        continue;
      }
      final Optional<Path> candidate = executable(bin.resolve(configured))
          .or(() -> WINDOWS && command.equalsIgnoreCase("codex")
              ? npmExecutable(bin) : Optional.empty());
      if (candidate.isPresent()) {
        return candidate;
      }
    }
    return Optional.empty();
  }

  private static Optional<Path> npmExecutable(Path bin) {
    if (!Files.isRegularFile(bin.resolve("codex.cmd"))
        && !Files.isRegularFile(bin.resolve("codex.ps1"))) {
      return Optional.empty();
    }
    final boolean arm = List.of("aarch64", "arm64").contains(System.getProperty("os.arch"));
    final String platform = arm ? "aarch64-pc-windows-msvc" : "x86_64-pc-windows-msvc";
    final Path vendor = Path.of("@openai", arm ? "codex-win32-arm64" : "codex-win32-x64",
        "vendor", platform);
    for (final Path modules : List.of(bin.resolve(".."), bin.resolve("node_modules"),
        bin.resolve("node_modules/@openai/codex/node_modules"))) {
      final Path distribution = modules.resolve(vendor);
      final Optional<Path> binary = executable(distribution.resolve("bin/codex.exe"))
          .or(() -> executable(distribution.resolve("codex/codex.exe")));
      if (binary.isPresent()) {
        return binary;
      }
    }
    return Optional.empty();
  }

  private static Optional<Path> executable(Path path) {
    return Files.isRegularFile(path) && Files.isExecutable(path)
        ? Optional.of(path.toAbsolutePath().normalize()) : Optional.empty();
  }
}
