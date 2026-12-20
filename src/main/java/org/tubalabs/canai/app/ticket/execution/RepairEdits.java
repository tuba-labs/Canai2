package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Replacement;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Exact substitutions in existing tracked source only. Validate the entire plan before writing. */
final class RepairEdits {
  private static final Pattern SOURCE = Pattern.compile(
      "src/(?:[A-Za-z0-9_-]+/)*[A-Za-z0-9_-]+\\.(?:java|kt|cs|go|rs|py|js|ts|tsx|jsx|cpp|h)");
  private static final Pattern TEST = Pattern.compile("(?i)(?:/tests?/|test\\.|/test_|_test\\.)");
  private final Checkout checkout;
  private final Path directory;
  private final RepositoryFiles files;
  private final GitTicketWorkspace git;
  private final Map<String, String> originals = new LinkedHashMap<>();
  private final Map<String, String> proposed = new LinkedHashMap<>();

  RepairEdits(Checkout checkout, GitTicketWorkspace git) throws IOException {
    this.checkout = checkout;
    directory = checkout.directory();
    files = new RepositoryFiles(directory);
    this.git = git;
  }

  void apply(List<Replacement> edits) throws IOException {
    for (final Replacement edit : edits) {
      final String name = edit.path();
      if (!SOURCE.matcher(name).matches() || TEST.matcher(name).find()) {
        throw unsafe();
      }
      git.requireTicketSource(checkout, name);
      final String original = files.text(directory.resolve(name));
      originals.putIfAbsent(name, original);
      final String current = proposed.getOrDefault(name, original);
      final String before = lines(edit.before(), original);
      if (!current.contains(before) || current.indexOf(before) != current.lastIndexOf(before)) {
        throw unsafe();
      }
      proposed.put(name, current.replace(before, lines(edit.after(), original)));
    }
    if (proposed.isEmpty() || proposed.equals(originals)) {
      throw unsafe();
    }
    git.verifyEdits(directory, List.of());
    for (final String name : proposed.keySet()) {
      final Path path = directory.resolve(name);
      if (!files.text(path).equals(originals.get(name))) {
        throw unsafe();
      }
      files.writeText(path, proposed.get(name));
    }
    verify();
  }

  void verify() throws IOException {
    git.verifyEdits(directory, List.copyOf(proposed.keySet()));
    for (final String name : proposed.keySet()) {
      if (!files.text(directory.resolve(name)).equals(proposed.get(name))) {
        throw unsafe();
      }
    }
  }

  private static String lines(String snippet, String original) {
    return snippet.replace("\r\n", "\n").replace("\n", original.contains("\r\n") ? "\r\n" : "\n");
  }

  private static RepairStopped unsafe() {
    return new RepairStopped("Could not confirm a safe, exact source edit. "
        + "Review the preserved workspace and choose Rework.");
  }
}
