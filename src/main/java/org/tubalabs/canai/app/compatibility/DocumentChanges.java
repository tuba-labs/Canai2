package org.tubalabs.canai.app.compatibility;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.tubalabs.canai.app.compatibility.Assessment.Section;

final class DocumentChanges {
  private static final Pattern LINK = Pattern.compile(
      "(\\]\\(|^\\[[^\\]]+]:[ \\t]*)([^)#\\s]+)(?:#[^ )\\n]*)?(?=\\)|\\s|$)", Pattern.MULTILINE);

  private DocumentChanges() {
  }

  static void validate(Map<String, String> files, List<Section> sections) {
    for (final Section selected : sections) {
      if (!selected.selectable()) {
        continue;
      }
      final String text = files.get(selected.file()).replace("\r\n", "\n");
      final int start = text.indexOf(selected.excerpt());
      final int end = start + selected.excerpt().length();
      if (start != text.lastIndexOf(selected.excerpt())) {
        throw new IllegalArgumentException("Ambiguous migration excerpt.");
      }
      for (final Section other : sections) {
        if (other != selected && other.file().equals(selected.file())) {
          final int offset = text.indexOf(other.excerpt(),
              Math.max(0, start - other.excerpt().length() + 1));
          if (offset >= 0 && offset < end) {
            throw new IllegalArgumentException("Overlapping migration excerpts.");
          }
        }
      }
    }
  }

  static void move(Map<String, String> files, Map<String, String> edits, Section section, UUID id) {
    final String path = section.file();
    final String original = files.get(path);
    final String text = edits.getOrDefault(path, original);
    final String excerpt = original.contains("\r\n")
        ? section.excerpt().replace("\n", "\r\n") : section.excerpt();
    final int offset = text.indexOf(excerpt);
    if (offset < 0 || original.indexOf(excerpt) != original.lastIndexOf(excerpt)) {
      throw new IllegalArgumentException("Overlapping or ambiguous excerpt in " + path);
    }
    final String pointer = "See CanAI Knowledge (" + id + ").";
    final String remaining = text.substring(0, offset) + text.substring(offset + excerpt.length());
    if (remaining.isBlank()) {
      edits.put(path, "");
      return;
    }
    // Keep Markdown anchors for incoming links to sections of mixed documents.
    final String headings = excerpt.lines().filter(line -> line.matches("^#{1,6} .*"))
        .map(line -> line + "\n").reduce("", String::concat);
    edits.put(path, text.replace(excerpt, headings + pointer));
  }

  static void repair(Map<String, String> files, Map<String, String> edits) {
    if (!edits.containsValue("")) {
      return;
    }
    files.forEach((file, before) -> {
      final String text = edits.getOrDefault(file, before);
      final String updated = LINK.matcher(text).replaceAll(match -> {
        final String target = match.group(2);
        if (target.contains(":") || target.startsWith("//")) {
          return Matcher.quoteReplacement(match.group());
        }
        final Path path = target.startsWith("/") ? Path.of(target.substring(1))
            : Path.of(file).resolveSibling(target);
        final String key = path.normalize().toString().replace('\\', '/').replace("%20", " ");
        if (!"".equals(edits.get(key))) {
          return Matcher.quoteReplacement(match.group());
        }
        final Path parent = Path.of(file).getParent();
        final String prefix = parent == null ? "" : "../".repeat(parent.getNameCount());
        return Matcher.quoteReplacement(match.group(1) + prefix + "AGENTS.md#product-requirements");
      });
      if (!updated.equals(text)) {
        edits.put(file, updated);
      }
    });
  }
}
