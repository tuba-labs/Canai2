package org.tubalabs.canai.app.compatibility;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.integration.git.GitDocuments.Blob;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;

final class ReviewScope {
  private ReviewScope() {
  }

  static boolean instruction(String path) {
    final String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    return switch (name) {
      case "agents.md", "agents.override.md", "claude.md", "gemini.md", "copilot-instructions.md",
          "skill.md", ".cursorrules", ".windsurfrules" -> true;
      default -> name.endsWith(".instructions.md") || path.startsWith(".cursor/rules/");
    };
  }

  static Map<String, Blob> watched(Tree tree, Assessment review) {
    final Set<String> examined = new HashSet<>(review.examined());
    final Map<String, Blob> watched = new HashMap<>();
    tree.files().forEach((path, blob) -> {
      if (examined.contains(path) || instruction(path) || review.locations().stream()
          .anyMatch(dir -> dir.equals(".") ? !path.contains("/") : path.startsWith(dir + "/"))) {
        watched.put(path, blob);
      }
    });
    return Map.copyOf(watched);
  }

  static void validate(Tree tree, Assessment review) {
    for (final String path : review.examined()) {
      final Blob blob = tree.files().get(path);
      if (blob == null || !blob.regular() || path.matches("(?s).*[\\p{Cntrl}\\\\].*")) {
        throw new IllegalArgumentException("Invalid examined path.");
      }
    }
    for (final String dir : review.locations()) {
      if (!dir.equals(".") && (dir.isBlank() || dir.matches("(?s).*[\\p{Cntrl}\\\\].*")
          || tree.files().keySet().stream().noneMatch(path -> path.startsWith(dir + "/")))) {
        throw new IllegalArgumentException("Unknown documentation location.");
      }
    }
    if (tree.files().containsKey("AGENTS.md") && !review.examined().contains("AGENTS.md")) {
      throw new IllegalArgumentException("Missing root review.");
    }
  }
}
