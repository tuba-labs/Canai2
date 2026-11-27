package org.tubalabs.canai.integration.github;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record GitHubRepository(String owner, String name) {
  private static final Pattern PREFIX = Pattern.compile(
      "(?i:https://github\\.com(?::443)?/|ssh://git@github\\.com(?::22)?/|git@github\\.com:)");
  private static final Pattern PATH = Pattern.compile("([^/]+)/([^/]+)/?");
  private static final Pattern OWNER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]*");
  private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

  public GitHubRepository {
    if (!OWNER.matcher(owner).matches() || !NAME.matcher(name).matches()
        || name.equals(".") || name.equals("..")) {
      throw new IllegalArgumentException("Enter a GitHub repository URL with an owner and name.");
    }
  }

  public static Optional<GitHubRepository> fromCloneUrl(String url) {
    final Matcher prefix = PREFIX.matcher(url);
    if (!prefix.lookingAt()) {
      return Optional.empty();
    }
    final Matcher path = PATH.matcher(url.substring(prefix.end()));
    if (!path.matches()) {
      throw new IllegalArgumentException("Enter a GitHub repository URL with an owner and name.");
    }
    final String name = path.group(2).replaceFirst("\\.git$", "");
    return Optional.of(new GitHubRepository(path.group(1), name));
  }

  public String cloneUrl() {
    return "https://github.com/" + owner + "/" + name + ".git";
  }
}
