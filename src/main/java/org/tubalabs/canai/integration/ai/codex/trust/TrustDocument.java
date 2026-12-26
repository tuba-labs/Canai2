package org.tubalabs.canai.integration.ai.codex.trust;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;
import org.tubalabs.canai.integration.ai.codex.trust.CodexTrust.State;

/** Locate actual project assignments with TOML positions, preserving other text verbatim. */
final class TrustDocument {
  private final List<String> lines;
  private final String newline;
  private final Path source;
  private final String marker;
  private final Map<Path, Integer> headers = new HashMap<>();
  private final Map<Path, TomlTable> projects = new HashMap<>();

  TrustDocument(String text, Path source) throws IOException {
    this.source = source;
    marker = marker(source);
    newline = text.contains("\r\n") ? "\r\n" : "\n";
    lines = new ArrayList<>(Arrays.asList(text.split("(?<=\n)")));
    final TomlParseResult root = Toml.parse(text);
    if (root.hasErrors() || root.contains("projects") && !root.isTable("projects")) {
      throw new IOException("Invalid Codex project settings.");
    }
    if (root.isTable("projects")) {
      for (final Map.Entry<String, Object> entry : root.getTable("projects").entrySet()) {
        try {
          final Path path = Path.of(entry.getKey()).normalize();
          headers.put(path, root.getTable("projects")
              .inputPositionOf(List.of(entry.getKey())).line() - 1);
          if (!(entry.getValue() instanceof TomlTable table) || projects.put(path, table) != null) {
            throw new IOException("Ambiguous project table.");
          }
        } catch (final InvalidPathException ignored) {
          // A configuration may contain paths for a different operating system.
        }
      }
    }
  }

  static String marker(Path source) {
    return " # canai-trust " + UUID.nameUUIDFromBytes(source.toString().getBytes(UTF_8)) + " ";
  }

  State state() {
    final TomlTable project = projects.get(source);
    if (project != null && "trusted".equals(project.get("trust_level"))) {
      if (lines.get(index(project)).contains(marker)) {
        return State.ENABLED;
      }
      return managed() ? State.INCOMPLETE : State.INDEPENDENT;
    }
    return managed() ? State.INCOMPLETE : State.DISABLED;
  }

  private boolean managed() {
    return managed(path -> true);
  }

  private boolean managed(Predicate<Path> selected) {
    return projects.keySet().stream().filter(selected).map(projects::get)
        .filter(table -> table.contains("trust_level"))
        .anyMatch(table -> lines.get(index(table)).contains(marker));
  }

  String grant(Set<Path> workspaces, Set<Path> idle) throws IOException {
    final Set<Path> paths = new LinkedHashSet<>(workspaces);
    // Idle checkouts inherit only where the user has made no project decision.
    for (final Path path : idle) {
      if (!projects.containsKey(path) || !projects.get(path).contains("trust_level")) {
        paths.add(path);
      }
    }
    for (final Path path : paths) {
      final TomlTable table = projects.get(path);
      if (table == null) {
        final String last = lines.getLast();
        final String separator = last.isEmpty() || last.endsWith("\n") ? "" : newline;
        lines.add(separator + header(path) + newline + "trust_level = \"trusted\""
            + marker + "added" + newline);
      } else if (!table.contains("trust_level")) {
        final int start = headers.get(path);
        lines.set(start, lines.get(start).stripTrailing() + newline
            + "trust_level = \"trusted\"" + marker + "inserted" + newline);
      } else {
        final int index = index(table);
        final String line = lines.get(index);
        if ("trusted".equals(table.get("trust_level"))) {
          if (source.equals(path) && !line.contains(marker)) {
            lines.set(index, TrustLine.mark(line, marker, "trusted"));
          }
        } else {
          lines.set(index, TrustLine.mark(line, marker, "untrusted"));
        }
      }
    }
    final String result = String.join("", lines);
    final TrustDocument check = new TrustDocument(result, source);
    if (check.state() != State.ENABLED || !paths.stream().allMatch(check::trusted)) {
      throw new IOException("Check project trust entries.");
    }
    return result;
  }

  private boolean trusted(Path path) {
    return projects.containsKey(path) && "trusted".equals(projects.get(path).get("trust_level"));
  }

  String revoke(Predicate<Path> selected) throws IOException {
    for (final Map.Entry<Path, TomlTable> entry : projects.entrySet()) {
      final TomlTable table = entry.getValue();
      if (!selected.test(entry.getKey()) || !table.contains("trust_level")) {
        continue;
      }
      final int index = index(table);
      final String line = lines.get(index);
      if (line.contains(marker)) {
        lines.set(index, TrustLine.restore(line, marker));
        if (lines.get(index).isEmpty() && line.stripTrailing().endsWith(marker + "added")
            && table.size() == 1 && index > 0
            && lines.get(index - 1).stripTrailing().equals(header(entry.getKey()))) {
          lines.set(index - 1, "");
        }
      }
    }
    final String result = String.join("", lines);
    if (new TrustDocument(result, source).managed(selected)) {
      throw new IOException("Review remaining project trust entries.");
    }
    return result;
  }

  private static int index(TomlTable table) {
    return table.inputPositionOf("trust_level").line() - 1;
  }

  private static String header(Path path) {
    return "[projects.\"" + path.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"]";
  }
}
