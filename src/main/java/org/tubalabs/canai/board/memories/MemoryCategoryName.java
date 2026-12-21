package org.tubalabs.canai.board.memories;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.tools.MetadataText;

public final class MemoryCategoryName {
  public static final int MAX_LENGTH = 256;

  private MemoryCategoryName() {
  }

  /** Older revisions and review history can still contain category lists. */
  public static String single(List<String> names) {
    return assigned(names).orElseThrow(() -> new KnowledgeConflict("Choose exactly one category."));
  }

  /** Old entries remain editable, but an ambiguous assignment cannot match a ticket. */
  public static Optional<String> assigned(List<String> names) {
    if (names.size() != 1) {
      return Optional.empty();
    }
    final String name = names.getFirst();
    return valid(name) ? Optional.of(name) : Optional.empty();
  }

  public static String require(String name) {
    if (!valid(name)) {
      throw invalidName();
    }
    return name;
  }

  private static boolean valid(String name) {
    if (name == null || name.isBlank() || name.length() > MAX_LENGTH
        || !name.equals(name.strip()) || !MetadataText.singleLine(name)) {
      return false;
    }
    final String normalized = normalizedName(name);
    return !normalized.isEmpty() && !normalized.contains(",");
  }

  public static String normalize(String input) {
    if (input == null || !MetadataText.singleLine(input)) {
      throw invalidName();
    }
    return require(normalizedName(input));
  }

  public static String key(String name) {
    return normalizedName(name).toUpperCase(Locale.ROOT);
  }

  public static Set<String> keys(List<String> names) {
    final Set<String> keys = names.stream().map(MemoryCategoryName::require)
        .map(MemoryCategoryName::key).collect(Collectors.toUnmodifiableSet());
    if (keys.size() != names.size()) {
      throw new IllegalArgumentException("Duplicate category names.");
    }
    return keys;
  }

  public static void validateChanges(List<String> add, List<String> remove) {
    final Set<String> added = keys(add);
    final Set<String> removed = keys(remove);
    if (added.stream().anyMatch(removed::contains)) {
      throw new IllegalArgumentException("A category cannot be both added and removed.");
    }
  }

  public static List<String> apply(List<String> current, List<String> add, List<String> remove) {
    final Set<String> removed = keys(remove);
    final Set<String> existing = current.stream().map(MemoryCategoryName::key)
        .collect(Collectors.toSet());
    final Stream<String> retained = current.stream().filter(name -> !removed.contains(key(name)));
    final Stream<String> added = add.stream().filter(name -> !existing.contains(key(name)));
    return Stream.concat(retained, added).toList();
  }

  private static String normalizedName(String name) {
    return Normalizer.normalize(name, Normalizer.Form.NFKC)
        .replaceAll("\\p{Zs}+", " ").strip();
  }

  private static IllegalArgumentException invalidName() {
    return new IllegalArgumentException(
        "Enter a single-line category name of up to " + MAX_LENGTH + " characters without commas.");
  }
}
