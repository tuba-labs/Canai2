package org.tubalabs.canai.app.codebase;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

@Component
public class CodebaseExecutable {
  public static final String VERSION = "0.13.0";
  public static final String NAME =
      "codebase-memory-mcp" + (File.separatorChar == '/' ? "" : ".exe");

  CodebaseProject project(Path source) {
    return CodebaseProject.forBoard(source, find().orElseThrow());
  }

  public Path destination() {
    return Path.of(System.getProperty("user.home"), "canai-cbm-" + VERSION, NAME);
  }

  public Optional<Path> find() {
    final Path home = Path.of(System.getProperty("user.home"));
    final Stream<Path> path = Arrays.stream(System.getenv().getOrDefault("PATH", "")
        .split(Pattern.quote(File.pathSeparator))).filter(value -> !value.isBlank())
        .map(Path::of).filter(Path::isAbsolute).map(folder -> folder.resolve(NAME));
    return Stream.concat(Stream.of(destination(), home.resolve(".local/bin").resolve(NAME)), path)
        .filter(file -> Files.isRegularFile(file) && Files.isExecutable(file)).findFirst();
  }
}
