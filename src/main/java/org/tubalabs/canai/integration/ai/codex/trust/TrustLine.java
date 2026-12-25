package org.tubalabs.canai.integration.ai.codex.trust;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Remember whether a plain project assignment must be restored or removed. */
final class TrustLine {
  private static final Pattern ASSIGNMENT = Pattern.compile(
      "([ \\t]*trust_level[ \\t]*=[ \\t]*)([\"'])(trusted|untrusted)\\2"
          + "([ \\t]*(?:#[^\\r\\n]*)?)(\\r?\\n?)");

  private TrustLine() {
  }

  static String mark(String line, String marker, String prior) throws IOException {
    final Matcher match = parse(line);
    if (!match.group(3).equals(prior) || line.contains(marker)) {
      throw new IOException("Review the existing trust decision.");
    }
    return match.group(1) + match.group(2) + "trusted" + match.group(2) + match.group(4)
        + marker + prior + match.group(5);
  }

  static String restore(String line, String marker) throws IOException {
    final Matcher match = parse(line);
    final int start = line.indexOf(marker);
    final String prior = line.substring(start + marker.length()).stripTrailing();
    final String original = line.substring(0, start) + match.group(5);
    if (match.group(3).equals("untrusted")) {
      return original;
    }
    return switch (prior) {
      case "added", "inserted" -> "";
      case "trusted" -> original;
      case "untrusted" -> original.substring(0, match.start(3)) + "untrusted"
          + original.substring(match.end(3));
      default -> throw new IOException("Review the project trust comment.");
    };
  }

  private static Matcher parse(String line) throws IOException {
    final Matcher match = ASSIGNMENT.matcher(line);
    if (!match.matches()) {
      throw new IOException("Use a separate trust_level assignment in each project table.");
    }
    return match;
  }
}
