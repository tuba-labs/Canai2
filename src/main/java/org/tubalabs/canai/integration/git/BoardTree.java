package org.tubalabs.canai.integration.git;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.tubalabs.canai.board.configuration.ConfigurationFiles;
import org.tubalabs.canai.board.configuration.RetiredPrompts;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Only durable records and exact configuration paths may enter board history. */
record BoardTree(Path checkout, Set<String> folders) {
  private static final Set<String> DURABLE = Set.of("tickets", "tickets_done",
      "promotion-batches", "active-release.yml", "memories", "memory-suggestions",
      "lessons", "knowledge");

  BoardTree(Path checkout) {
    this(checkout, DURABLE);
  }

  void check(boolean updating) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(checkout);
    final Path root = checkout.resolve(CanaiDirectory.NAME);
    for (final String name : List.of(".ticket-work", ".ticket-leases")) {
      if ((updating || name.equals(".ticket-work")) && files.entries(root.resolve(name)).stream()
          .anyMatch(path -> !path.getFileName().toString().startsWith("."))) {
        throw new IOException("Waiting for ticket work to finish before board synchronization.");
      }
    }
    for (final Path path : files.entries(root)) {
      if (folders.contains(path.getFileName().toString())) {
        checkFiles(path);
      }
    }
  }

  private void checkFiles(Path root) throws IOException {
    try (final Stream<Path> paths = Files.walk(root)) {
      for (final Path path : paths.toList()) {
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)
            && (!Files.isRegularFile(path, NOFOLLOW_LINKS)
                || oversized(checkout.relativize(path).toString().replace('\\', '/'), Files.size(path)))) {
          throw new IOException("Check linked, special or oversized board file " + path);
        }
      }
    }
  }

  private static boolean oversized(String path, long size) {
    return size > BoardFileSize.MAX_BYTES && !path.matches(
        "[.]canai/(tickets|tickets_done/[0-9]{4}-(0[1-9]|1[0-2])|yolo_done)/"
            + "CA-[0-9]{6}-[A-HJ-NP-Z2-9]{6}/ticket[.]jsonl");
  }

  Map<String, String> validate(String tree) {
    final Map<String, String> configuration = new HashMap<>();
    final String items = run(checkout, "ls-tree", "-rlz", tree).require("Inspect board snapshot");
    for (final String entry : items.split("\0")) {
      if (entry.isEmpty()) {
        continue;
      }
      final String[] fields = entry.split("\t", 2);
      final String[] parts = fields[0].split(" +");
      final String[] path = fields.length == 2 ? fields[1].split("/") : new String[0];
      final String relative = path.length < 2 ? "" : fields[1].substring(path[0].length() + 1);
      final boolean config = folders.equals(DURABLE) && (ConfigurationFiles.known(relative)
          || RetiredPrompts.historical(relative));
      if (path.length < 2 || !CanaiDirectory.NAME.equals(path[0])
          || (!folders.contains(path[1]) && !config)
          || (config && Long.parseLong(parts[3]) > 1024 * 1024)
          || List.of(path).contains(".tmp") || !parts[0].equals("100644")
          || !parts[1].equals("blob") || oversized(fields[1], Long.parseLong(parts[3]))) {
        throw new GitCheckoutException("Review unexpected or oversized ticket or board content.");
      }
      if (config && !RetiredPrompts.historical(relative)) {
        configuration.put(relative, parts[2]);
      }
    }
    try {
      ConfigurationFiles.requirePairs(configuration.keySet());
    } catch (final IOException e) {
      throw new GitCheckoutException(e.getMessage(), e);
    }
    return configuration;
  }

  void commit(String message) throws IOException {
    final Map<String, String> expected = folders.equals(DURABLE)
        ? new ConfigurationFiles(checkout).complete() : Map.of();
    stage();
    if (folders.equals(DURABLE)) {
      RetiredPrompts.remove(checkout.resolve(CanaiDirectory.NAME));
      stageConfiguration(expected);
    }
    final Map<String, String> staged = validate(run(checkout, "write-tree")
        .require("Check staged data"));
    if (!expected.keySet().equals(staged.keySet())) {
      throw new IOException(ConfigurationFiles.REVIEW);
    }
    for (final Map.Entry<String, String> entry : staged.entrySet()) {
      if (!LocalGitCommand.exact(checkout, "cat-file", "blob", entry.getValue())
          .equals(expected.get(entry.getKey()))) {
        throw new IOException(ConfigurationFiles.REVIEW);
      }
    }
    final LocalGitCommand.Result diff = run(checkout, "diff", "--cached", "--quiet");
    if (diff.exit() == 1) {
      run(checkout, "-c", "user.name=Canai", "-c", "user.email=canai@localhost", "commit",
          "--no-gpg-sign", "-m", message).require("Checkpoint board history");
    } else {
      diff.require("Compare board changes");
    }
  }

  private void stageConfiguration(Map<String, String> expected) {
    final String root = CanaiDirectory.NAME + "/";
    final List<String> paths = new ArrayList<>();
    for (final String name : expected.keySet()) {
      paths.add(root + name);
    }
    for (final String path : run(checkout, "ls-files", "-z", "--", root + "prompts",
        root + ConfigurationFiles.APPEARANCE, root + ConfigurationFiles.SETTINGS)
        .require("Inspect tracked configuration").split("\0")) {
      if (path.startsWith(root) && (ConfigurationFiles.known(path.substring(root.length()))
          || RetiredPrompts.historical(path.substring(root.length())))
          && !paths.contains(path)) {
        paths.add(path);
      }
    }
    if (!paths.isEmpty()) {
      final ProcessBuilder command = LocalGitCommand.git("-c", "core.autocrlf=false",
          "add", "-f", "-A", "--");
      command.command().addAll(paths);
      run(checkout, command).require("Stage board configuration");
    }
  }

  private void stage() throws IOException {
    final String root = CanaiDirectory.NAME;
    final RepositoryFiles files = new RepositoryFiles(checkout);
    final List<String> paths = new ArrayList<>();
    final List<String> missing = new ArrayList<>();
    for (final String name : folders) {
      final String path = root + "/" + name;
      if (files.occupied(checkout.resolve(path))) {
        paths.add(path);
      } else {
        missing.add(path);
      }
    }
    // A deleted folder must still be staged. Ask Git about all absent paths in one call.
    if (!missing.isEmpty()) {
      final ProcessBuilder tracked = LocalGitCommand.git("ls-files", "-z", "--");
      tracked.command().addAll(missing);
      final String index = run(checkout, tracked).require("Inspect tracked data");
      for (final String file : index.split("\0")) {
        final int slash = file.indexOf('/', root.length() + 1);
        final String path = slash < 0 ? file : file.substring(0, slash);
        if (missing.remove(path)) {
          paths.add(path);
        }
      }
    }
    if (!paths.isEmpty()) {
      final ProcessBuilder add = LocalGitCommand.git("add", "-A", "--");
      add.command().addAll(paths);
      add.command().add(":(exclude,glob)**/.tmp/**");
      run(checkout, add).require("Stage completed board records");
    }
  }
}
