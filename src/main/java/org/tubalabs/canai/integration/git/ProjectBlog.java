package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Copy only the confirmed generated assets and keep old standalone article links working. */
record ProjectBlog(Path directory, String revision) {
  void stage(ProjectIndex index, boolean legacy, ProjectNavigation navigation) throws IOException {
    final Map<String, String> files = assets();
    final String home = LocalGitCommand.exact(directory, "cat-file", "blob",
        files.remove("index.html"));
    index.write("devblog/index.html", navigation.pages().isEmpty()
        ? home.replace("<nav>", "<nav><a href=\"../\">Home</a>") : navigation.blog(home));
    index.add(".nojekyll", files.remove(".nojekyll"));
    for (final Map.Entry<String, String> entry : files.entrySet()) {
      final String name = entry.getKey();
      final String blob = entry.getValue();
      if (name.endsWith(".html") && !navigation.pages().isEmpty()) {
        final String html = LocalGitCommand.exact(directory, "cat-file", "blob", blob);
        index.write("devblog/" + name, navigation.blog(html));
      } else {
        index.add("devblog/" + name, blob);
      }
      if (legacy) {
        index.add(name, blob);
      }
    }
  }

  private Map<String, String> assets() throws IOException {
    final Map<String, String> files = new HashMap<>();
    final String tree = LocalGitCommand.exact(directory, "ls-tree", "-z", revision);
    for (final String entry : tree.split("\0")) {
      final String[] parts = entry.split("\t", 2);
      if (parts.length != 2 || !parts[0].matches("100644 blob [a-f0-9]{40}")
          || !GitPagesBranch.asset(parts[1])) {
        throw new IOException("Unexpected canai-blog content.");
      }
      files.put(parts[1], parts[0].substring("100644 blob ".length()));
    }
    if (!files.keySet().containsAll(List.of("index.html", "blog.css", ".nojekyll"))) {
      throw new IOException("Incomplete development log.");
    }
    return files;
  }
}
