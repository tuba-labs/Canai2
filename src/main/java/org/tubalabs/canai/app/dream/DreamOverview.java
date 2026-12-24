package org.tubalabs.canai.app.dream;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.DreamFile;

/** A bounded sample across the pinned tree, independent of page boundaries. */
final class DreamOverview {
  private enum Source {
    GUIDE, DOCUMENTATION, DEFINITION, TEST, OTHER
  }

  private DreamOverview() {
  }

  static String build(DreamEvidence git, DreamScope full, Path workspace) throws IOException {
    final List<DreamFile> tree = full.files();
    final Map<Source, List<DreamFile>> groups = new EnumMap<>(Source.class);
    for (final DreamFile file : tree) {
      groups.computeIfAbsent(source(file.path()), ignored -> new ArrayList<>()).add(file);
    }
    final StringBuilder overview = new StringBuilder("Project paths (sample of ")
        .append(tree.size()).append(" files)\n");
    spread(tree, 64).forEach(file -> overview.append(shorten(file.path(), 150)).append('\n'));
    final List<DreamFile> samples = groups.values().stream()
        .flatMap(group -> spread(group, 6).stream()).toList();
    if (!samples.isEmpty()) {
      final Path temp = Files.createTempDirectory(workspace, "samples-");
      try {
        git.export(full.source(), samples, temp);
        int index = 0;
        for (final DreamFile file : samples) {
          final String excerpt = excerpt(temp.resolve(++index + ".txt"));
          if (!excerpt.isEmpty()) {
            overview.append("\n").append(shorten(file.path(), 180)).append("\n")
                .append(excerpt).append('\n');
          }
        }
      } finally {
        FileSystemUtils.deleteRecursively(temp);
      }
    }
    return overview.toString();
  }

  private static List<DreamFile> spread(List<DreamFile> files, int count) {
    if (files.size() <= count) {
      return files;
    }
    return IntStream.range(0, count)
        .mapToObj(i -> files.get(i * (files.size() - 1) / (count - 1))).toList();
  }

  private static Source source(String path) {
    final String lower = path.toLowerCase(Locale.ROOT);
    final String name = lower.substring(lower.lastIndexOf('/') + 1);
    if (name.matches("(readme|glossary|overview|architecture)(\\..*)?")) {
      return Source.GUIDE;
    }
    if (lower.matches(".*(test|spec|fixture).*")) {
      return Source.TEST;
    }
    if (lower.matches(".*\\.(md|mdx|adoc|rst|txt)")) {
      return Source.DOCUMENTATION;
    }
    if (lower.matches(".*(definition|schema|model|domain|catalog|\\.ya?ml|\\.json|\\.toml).*")) {
      return Source.DEFINITION;
    }
    return Source.OTHER;
  }

  private static String excerpt(Path path) throws IOException {
    final String text = new String(Files.readAllBytes(path), UTF_8);
    if (text.indexOf('\0') >= 0 || text.indexOf('\ufffd') >= 0) {
      return "";
    }
    return shorten(text.lines().map(String::strip).filter(line -> !line.isEmpty()
        && !line.startsWith("import ") && !line.startsWith("package "))
        .limit(16).collect(Collectors.joining("\n")), 460);
  }

  static String shorten(String text, int limit) {
    return text.length() <= limit ? text : text.substring(0, limit - 1) + "…";
  }
}
