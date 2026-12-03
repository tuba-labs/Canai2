package org.tubalabs.canai.board.memories;

import java.text.Normalizer;
import java.util.Locale;
import org.tubalabs.canai.tools.MetadataText;

public final class MemoryCategoryName {
  public static final int MAX_LENGTH = 256;

  private MemoryCategoryName() {
  }

  public static String require(String name) {
    if (name == null || name.isBlank() || name.length() > MAX_LENGTH
        || !name.equals(name.strip()) || !MetadataText.singleLine(name) || name.contains(",")) {
      throw invalidName();
    }
    return name;
  }

  static String normalize(String input) {
    if (input == null || !MetadataText.singleLine(input)) {
      throw invalidName();
    }
    return require(normalizedName(input));
  }

  public static String key(String name) {
    return normalizedName(name).toUpperCase(Locale.ROOT);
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
