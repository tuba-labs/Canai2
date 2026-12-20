package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Only the marked project menu is generated. Other page content belongs to the site owner. */
record ProjectNavigation(List<String> pages) {
  private static final Pattern MENU =
      Pattern.compile("(?s)<nav aria-label=\"Project\">.*?</nav>|<!-- navigation -->");
  private static final Pattern EXTRA =
      Pattern.compile("100644 blob [a-f0-9]{40}\t(?!CA-|index\\.html)[A-Za-z0-9_-]+\\.html");

  static ProjectNavigation read(Path directory, String parent) {
    final String tree = LocalGitCommand.exact(directory, "ls-tree", "-z", parent);
    return new ProjectNavigation(Arrays.stream(tree.split("\0"))
        .filter(line -> EXTRA.matcher(line).matches())
        .map(line -> line.substring(line.indexOf('\t') + 1)).sorted().toList());
  }

  void update(Path directory, String parent, ProjectIndex index) throws IOException {
    final String home = LocalGitCommand.exact(directory, "cat-file", "blob",
        parent + ":index.html");
    if (pages.isEmpty() && !home.contains("data-canai-page")) {
      return;
    }
    update(index, "index.html", home);
    for (final String name : pages) {
      final String html = LocalGitCommand.exact(directory, "cat-file", "blob", parent + ":" + name);
      update(index, name, html);
    }
  }

  private void update(ProjectIndex index, String name, String html) throws IOException {
    final String next = MENU.matcher(html).replaceFirst(menu(name, ""));
    if (!next.equals(html) && !html.contains("\ufffd")) {
      index.write(name, next);
    }
  }

  String blog(String html) {
    return html.replaceFirst("(?s)<nav>.*?</nav>", menu("devblog/", "../"));
  }

  private String menu(String current, String prefix) {
    final StringBuilder html = new StringBuilder("<nav aria-label=\"Project\">");
    html.append(link(prefix, "index.html", "Home", current));
    for (final String page : pages) {
      final String words = page.substring(0, page.length() - 5).replaceAll("[-_]+", " ");
      final String label = Character.toUpperCase(words.charAt(0)) + words.substring(1);
      html.append(link(prefix, page, label, current));
    }
    html.append(link(prefix, "devblog/", "Development log", current));
    return html.append("</nav>").toString();
  }

  private String link(String prefix, String name, String label, String current) {
    final String active = current.equals(name) ? " aria-current=\"page\"" : "";
    final String generated = pages.contains(name) ? " data-canai-page" : "";
    return "<a href=\"" + prefix + name + "\"" + generated + active + ">" + label + "</a>\n";
  }
}
