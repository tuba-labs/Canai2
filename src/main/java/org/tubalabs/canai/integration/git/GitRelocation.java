package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only newly introduced content can account for a disappearing prerequisite. */
record GitRelocation(Path repo, String before, String verified, String tip) {
  private static final Pattern DECLARATION = Pattern.compile(
      "(?m)^\\+\\s*(?:(?:public|private|internal|final|static|open|sealed|data|abstract)\\s+)*"
          + "(?:class|interface|record|enum|object|fun|def|function|struct)\\s+(\\w+)\\b");

  record Match(boolean exact, Set<String> destinations) {
  }

  Match find(String path) {
    final String[] renames = exact(repo, "diff", "--find-renames", "--diff-filter=R",
        "--name-status", "-z", verified, tip, "--").split("\0");
    final Set<String> destinations = new TreeSet<>();
    for (int i = 0; i + 2 < renames.length; i += 3) {
      if (renames[i + 1].equals(path)) {
        destinations.add(renames[i + 2]);
        if (renames[i].equals("R100") && sameExtension(path, renames[i + 2])) {
          return new Match(true, destinations);
        }
      }
    }
    final String original = patch(before, verified, path);
    final Matcher declaration = DECLARATION.matcher(original);
    while (declaration.find()) {
      final String name = declaration.group(1);
      final String candidates = exact(repo, "diff", "--no-ext-diff", "--no-textconv",
          "--no-renames", "-G" + name, "--name-only", "-z", verified, tip, "--");
      if (candidates.isEmpty()) {
        continue;
      }
      for (final String candidate : candidates.split("\0")) {
        if (candidate.equals(path)) {
          continue;
        }
        final String relocated = patch(verified, tip, candidate);
        if (DECLARATION.matcher(relocated).results().anyMatch(m -> name.equals(m.group(1)))) {
          destinations.add(candidate);
          if (sameExtension(path, candidate) && intact(original, relocated)) {
            return new Match(true, destinations);
          }
        }
      }
    }
    return new Match(false, destinations);
  }

  // The complete introduced file body, excluding the package header, must be
  // added together. A matching class name alone cannot establish survival.
  private static boolean intact(String original, String relocated) {
    if (!original.contains("\nnew file mode 100")) {
      return false;
    }
    final List<String> body = original.lines()
        .filter(line -> line.startsWith("+") && !line.startsWith("+++ "))
        .dropWhile(line -> line.startsWith("+package ") || line.equals("+")).toList();
    return !body.isEmpty() && ("\n" + relocated).contains("\n" + String.join("\n", body) + "\n");
  }

  private static boolean sameExtension(String source, String destination) {
    final int dot = source.lastIndexOf('.');
    return dot > source.lastIndexOf('/') ? destination.endsWith(source.substring(dot))
        : destination.lastIndexOf('.') <= destination.lastIndexOf('/');
  }

  private String patch(String from, String to, String path) {
    return exact(repo, "--literal-pathspecs", "diff", "--no-renames", "--no-ext-diff",
        "--no-textconv", "--no-color", "-U0", from, to, "--", path);
  }
}
