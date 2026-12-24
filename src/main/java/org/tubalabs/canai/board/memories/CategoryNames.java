package org.tubalabs.canai.board.memories;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Explicit matching hints only. These never confer category identity or rename a link. */
public final class CategoryNames {
  private static final Pattern LABEL = Pattern.compile(
      "(?i)^(?:[-*+]\\h+)?(?:\\*\\*)?(?:also known as\\b|aka\\b|alias(?:es)?:)"
          + "(?:\\*\\*)?\\h*:?\\h*(?:\\*\\*)?(.+)$");
  private static final String WORD = "[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}'’+_#-]*";
  private static final Pattern NAME = Pattern.compile(WORD + "(?: " + WORD + "){0,4}");

  private CategoryNames() {
  }

  public static Map<String, List<String>> alternate(List<CategoryInstructionsDbo> instructions) {
    final Map<String, List<String>> result = new TreeMap<>();
    for (final CategoryInstructionsDbo item : instructions) {
      final List<String> names = alternate(item.markdown());
      if (!names.isEmpty()) {
        result.put(item.category(), names);
      }
    }
    return result;
  }

  public static List<String> alternate(String markdown) {
    final Map<String, String> names = new LinkedHashMap<>();
    for (final String line : markdown.lines().map(String::strip).toList()) {
      final Matcher label = LABEL.matcher(line);
      if (line.length() > 512 || !label.matches()) {
        continue;
      }
      final String value = label.group(1).split("[.!?;]", 2)[0];
      for (final String part : value.split(",")) {
        final String name = part.strip().replaceAll("^[`\"*]+|[`\"*]+$", "");
        if (name.length() <= 64 && NAME.matcher(name).matches()) {
          names.putIfAbsent(MemoryCategoryName.key(name), name);
          if (names.size() == 5) {
            return List.copyOf(names.values());
          }
        }
      }
    }
    return List.copyOf(names.values());
  }
}
