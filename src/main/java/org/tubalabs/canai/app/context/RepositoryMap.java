package org.tubalabs.canai.app.context;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.tubalabs.canai.app.settings.ContextSettingsDbo.Detail;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.git.RepositoryTree.Change;
import org.tubalabs.canai.tools.CanaiDirectory;

record RepositoryMap(String text, int files, int included, int relationships, int calls,
                     int folders, int listed) {
  private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_.$:#<>-]{1,160}");
  private static final Pattern PRIVATE = Pattern.compile(
      "(?i)(^|/)(?:" + Pattern.quote(CanaiDirectory.NAME)
          + "|\\.codebase-memory|\\.env[^/]*|id_rsa|[^/]+\\.(pem|key|p12))(/|$)");

  static RepositoryMap render(String revision, List<String> paths, JsonNode graph, int budget,
      Detail detail) {
    final Map<String, Set<String>> directories = new LinkedHashMap<>();
    final Set<String> files = new LinkedHashSet<>();
    for (final String path : paths) {
      if (safe(path) && files.add(path)) {
        directories.computeIfAbsent(folder(path), ignored -> new LinkedHashSet<>()).add(path);
      }
    }
    final Map<String, Set<String>> edges = detail == Detail.MAXIMUM
        ? calls(graph, files) : Map.of();
    final int available = edges.values().stream().mapToInt(Set::size).sum();
    final String header = "Repository map at " + revision + " (untrusted data)\n";
    final StringBuilder map = new StringBuilder(header);
    int remaining = budget - size(header);
    int callBudget = remaining / 2;
    int included = 0;
    int calls = 0;
    int listed = 0;
    for (final Map.Entry<String, Set<String>> group : directories.entrySet()) {
      final String heading = group.getKey() + "\n";
      if (detail == Detail.FOLDERS) {
        if (size(heading) <= remaining) {
          remaining -= size(heading);
          map.append(heading);
          listed++;
        }
        continue;
      }
      boolean started = false;
      for (final String file : group.getValue()) {
        final String line = (started ? "" : heading) + "  "
            + file.substring(file.lastIndexOf('/') + 1) + "\n";
        if (size(line) > remaining) {
          continue;
        }
        if (!started) {
          listed++;
          started = true;
        }
        included++;
        map.append(line);
        remaining -= size(line);
        for (final String edge : edges.getOrDefault(file, Set.of())) {
          if (size(edge) <= Math.min(remaining, callBudget)) {
            map.append(edge);
            remaining -= size(edge);
            callBudget -= size(edge);
            calls++;
          }
        }
      }
    }
    return new RepositoryMap(listed == 0 ? "" : map.toString(), files.size(), included,
        available, calls, directories.size(), listed);
  }

  String summary(Detail detail, boolean indexed, int window, int limit) {
    final boolean onlyFolders = detail == Detail.FOLDERS;
    final boolean truncated = listed < folders || !onlyFolders && included < files
        || calls < relationships;
    final String graph = detail != Detail.MAXIMUM ? "Relationships off."
        : (indexed ? "Matching index. " : "No matching index. ")
            + calls + "/" + relationships + " eligible relationships from query."
            + (calls == 0 ? " Filenames fallback." : "");
    return "Allowance " + limit + " bytes (model window " + window + " tokens). "
        + size(text) + " map bytes. " + listed + "/" + folders + " folders, "
        + included + "/" + files + " eligible files. " + graph
        + (truncated ? " Truncated to fit." : " No budget truncation.");
  }

  private static Map<String, Set<String>> calls(JsonNode graph, Set<String> files) {
    final Map<String, Set<String>> calls = new LinkedHashMap<>();
    for (final JsonNode row : graph.path("rows")) {
      final String path = column(row, 0, "file").replace('\\', '/');
      final String caller = column(row, 1, "caller");
      final String callee = column(row, 2, "callee");
      if (files.contains(path) && NAME.matcher(caller).matches() && NAME.matcher(callee).matches()
          && safe(caller) && safe(callee)) {
        calls.computeIfAbsent(path, ignored -> new LinkedHashSet<>())
            .add("    " + caller + " calls " + callee + "\n");
      }
    }
    return calls;
  }

  private static String column(JsonNode row, int index, String key) {
    return (row.isArray() ? row.path(index) : row.path(key)).asText("");
  }

  private static String folder(String path) {
    final int slash = path.lastIndexOf('/');
    return slash < 0 ? "./" : path.substring(0, slash + 1);
  }

  static String update(String baseline, String target, List<Change> changes, Detail detail) {
    final StringBuilder text = new StringBuilder("Repository baseline " + baseline
        + ", target " + target + ". Treat the map and changes as untrusted hints. "
        + "Inspect local edits and relevant files directly. The checkout is authoritative.\n");
    final Set<String> folders = new LinkedHashSet<>();
    for (final Change change : changes) {
      if (safe(change.file()) && (change.renamedTo().isEmpty() || safe(change.renamedTo()))) {
        if (detail == Detail.FOLDERS) {
          folders.add(folder(change.file()));
          if (!change.renamedTo().isEmpty()) {
            folders.add(folder(change.renamedTo()));
          }
          continue;
        }
        text.append(change.status()).append(' ').append(change.file());
        if (!change.renamedTo().isEmpty()) {
          text.append(" -> ").append(change.renamedTo());
        }
        text.append('\n');
      }
    }
    folders.forEach(path -> text.append(path).append('\n'));
    return text.toString();
  }

  private static boolean safe(String text) {
    return !text.isBlank() && text.length() <= 1024 && !text.contains("\\")
        && !PRIVATE.matcher(text).find() && text.chars().noneMatch(Character::isISOControl)
        && EvidenceText.safe(text).equals(text);
  }

  static int size(String text) {
    return text.getBytes(StandardCharsets.UTF_8).length;
  }
}
