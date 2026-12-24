package org.tubalabs.canai.app.compatibility;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.app.compatibility.InstructionReview.Inputs;
import org.tubalabs.canai.integration.git.GitDocuments.Blob;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;

final class ReviewScope {
  // Bump for changes in assessment semantics outside the discovery prompt.
  private static final int CRITERIA_VERSION = 1;

  private ReviewScope() {
  }

  static String criteria() throws IOException {
    return digest(List.of(CRITERIA_VERSION, DiscoveryPrompt.render("", "", false)));
  }

  static String identity(Inputs inputs) throws IOException {
    return digest(List.of(inputs.board().id(), inputs.board().gitPath(), inputs.branch(),
        inputs.engine(), inputs.entries()));
  }

  static String fingerprint(Inputs inputs, Assessment assessment, Map<String, Blob> watched)
      throws IOException {
    // Bind the exact findings to the monitored paths, modes and objects, independent of HEAD.
    return digest(List.of(identity(inputs), assessment, watched));
  }

  private static String digest(Object value) throws IOException {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(ReviewEvidence.JSON.writeValueAsBytes(value)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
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
