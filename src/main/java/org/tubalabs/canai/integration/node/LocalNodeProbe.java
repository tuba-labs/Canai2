package org.tubalabs.canai.integration.node;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public final class LocalNodeProbe implements NodeProbe {
  private static final boolean WINDOWS = File.separatorChar == '\\';

  private final NodeCommand command;

  public LocalNodeProbe() {
    this(new NodeCommand());
  }

  LocalNodeProbe(NodeCommand command) {
    this.command = command;
  }

  @Override
  public Optional<NodeTools> find(Path directory) throws IOException {
    final List<Path> bins = new ArrayList<>();
    for (final String entry : Objects.toString(System.getenv("PATH"), "").split(File.pathSeparator)) {
      try {
        final Path bin = Path.of(WINDOWS ? entry.replace("\"", "") : entry);
        if (bin.isAbsolute()) {
          bins.add(bin);
        }
      } catch (final InvalidPathException ignored) {
        // A malformed PATH element does not invalidate later entries.
      }
    }
    return find(bins, directory);
  }

  Optional<NodeTools> find(List<Path> bins, Path directory) throws IOException {
    final Set<Path> nodes = new LinkedHashSet<>();
    final Set<Path> clients = new LinkedHashSet<>();
    for (final Path bin : bins) {
      regular(bin.resolve(WINDOWS ? "node.exe" : "node")).ifPresent(nodes::add);
      regular(bin.resolve(WINDOWS ? "node_modules/npm/bin/npm-cli.js" : "npm"))
          .filter(path -> path.endsWith("npm/bin/npm-cli.js")).ifPresent(clients::add);
      regular(bin.resolve("../lib/node_modules/npm/bin/npm-cli.js")).ifPresent(clients::add);
    }
    for (final Path node : nodes) {
      for (final Path cli : clients) {
        final NodeTools tools = new NodeTools(node, cli);
        if (usable(tools, directory)) {
          return Optional.of(tools);
        }
      }
    }
    return Optional.empty();
  }

  private static Optional<Path> regular(Path path) {
    try {
      return Files.isRegularFile(path) ? Optional.of(path.toRealPath()) : Optional.empty();
    } catch (final IOException inaccessible) {
      return Optional.empty();
    }
  }

  @Override
  public boolean usable(NodeTools tools, Path directory) throws IOException {
    final String node = tools.executable().toString();
    return Files.isExecutable(tools.executable()) && Files.isRegularFile(tools.npmCli())
        && command.compatible(directory, 24, node, "--version")
        && command.compatible(directory, 1, node, tools.npmCli().toString(), "--version");
  }
}
