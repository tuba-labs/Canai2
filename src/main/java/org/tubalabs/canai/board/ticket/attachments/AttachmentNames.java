package org.tubalabs.canai.board.ticket.attachments;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.tubalabs.canai.tools.PortableFilename;

public final class AttachmentNames {
  private static final int MAX_BYTES = 180;
  private static final String METADATA = "metadata.yml";

  private AttachmentNames() {
  }

  public static String original(String supplied) {
    Objects.requireNonNull(supplied, "filename");
    final String path = supplied.replace('\\', '/');
    final String leaf = path.substring(path.lastIndexOf('/') + 1)
        .replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", "_");
    if (leaf.isBlank()) {
      return "attachment";
    }
    // Keep the extension and avoid splitting a surrogate pair in display metadata.
    return shorten(leaf, "", 512);
  }

  /**
   * Compare occupied names case-insensitively on every host.
   */
  public static String available(String original, Set<String> occupied) {
    final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    names.addAll(occupied);
    final String base = PortableFilename.sanitize(original);
    for (int index = 1; ; index++) {
      final String suffix = index == 1 ? "" : "(" + index + ")";
      final String name = shorten(base, suffix, MAX_BYTES);
      if (PortableFilename.valid(name) && !METADATA.equalsIgnoreCase(name)
          && !names.contains(name)) {
        return name;
      }
    }
  }

  static void requireStored(String name) {
    if (!PortableFilename.valid(name) || METADATA.equalsIgnoreCase(name)
        || name.getBytes(UTF_8).length > MAX_BYTES) {
      throw new IllegalArgumentException("Invalid stored attachment filename.");
    }
  }

  private static String shorten(String name, String suffix, int budget) {
    final int dot = name.lastIndexOf('.');
    final String stem = dot > 0 ? name.substring(0, dot) : name;
    if (name.getBytes(UTF_8).length + suffix.length() <= budget) {
      return stem + suffix + (dot > 0 ? name.substring(dot) : "");
    }
    final String extension = dot > 0 ? truncate(name.substring(dot), budget / 2) : "";
    return truncate(stem, budget - extension.getBytes(UTF_8).length - suffix.length())
        + suffix + extension;
  }

  private static String truncate(String value, int budget) {
    if (value.getBytes(UTF_8).length <= budget) {
      return value;
    }
    int end = 0;
    int bytes = 0;
    while (end < value.length()) {
      final int point = value.codePointAt(end);
      bytes += Character.toString(point).getBytes(UTF_8).length;
      if (bytes > budget) {
        break;
      }
      end += Character.charCount(point);
    }
    return value.substring(0, end);
  }
}
