package org.tubalabs.canai.integration.git;

/** Validates short names that will be used under refs/heads or refs/tags. */
public final class GitRefNames {
  public static final String BOARD = "canai-board";
  static final String TICKET_BASES = "refs/canai/bases/";

  private GitRefNames() {
  }

  public static boolean validBranch(String name) {
    return !name.equals("HEAD") && !BOARD.equalsIgnoreCase(name) && validTag(name);
  }

  public static boolean validTag(String name) {
    if (name.startsWith("-") || name.endsWith(".") || name.equals("@")
        || name.contains("..") || name.contains("@{")
        || name.chars().anyMatch(ch -> ch <= ' ' || ch == 127 || "~^:?*[\\".indexOf(ch) >= 0)) {
      return false;
    }
    for (final String component : name.split("/", -1)) {
      if (component.isEmpty() || component.startsWith(".") || component.endsWith(".lock")) {
        return false;
      }
    }
    return true;
  }
}
