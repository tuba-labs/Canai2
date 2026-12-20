package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

final class HomepagePaths {
  private HomepagePaths() {
  }

  static boolean installed(JsonNode response, Set<String> sources) {
    if (response == null || response.path("truncated").asBoolean(true)
        || !response.path("tree").isArray()) {
      throw new GitHubAppException("Could not check all existing paths. Download the setup files.");
    }
    final Set<String> files = new HashSet<>();
    boolean conflict = false;
    for (final JsonNode entry : response.path("tree")) {
      final String path = entry.path("path").asText();
      final String lower = path.toLowerCase(Locale.ROOT);
      if ("100644".equals(entry.path("mode").asText())) {
        files.add(path);
      }
      if (lower.equals("website") || lower.startsWith("website/")
          || lower.equals(".github/workflows/canai-pages.yml")
          || (lower.equals(".github") || lower.equals(".github/workflows"))
          && (!lower.equals(path) || !"tree".equals(entry.path("type").asText()))) {
        conflict = true;
      }
    }
    if (files.containsAll(sources) && files.contains("website/canai-site.txt")) {
      return true;
    }
    if (conflict) {
      throw new GitHubAppException("Existing website/ or .github/workflows/canai-pages.yml "
          + "paths conflict. Keep your files and integrate canai-blog in your own build.");
    }
    return false;
  }
}
