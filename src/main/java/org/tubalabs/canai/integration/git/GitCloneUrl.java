package org.tubalabs.canai.integration.git;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GitCloneUrl {
  public static final int MAX_LENGTH = 2048;
  private static final String USER = "[A-Za-z0-9_][A-Za-z0-9._\\-]*@";
  private static final String HOST =
      "(?:[A-Za-z0-9_][A-Za-z0-9._\\-]*|\\[[0-9A-Fa-f:.]+\\])";
  private static final String PATH_CHARS = "\\p{L}\\p{M}\\p{N}._~+%\\-";
  public static final String PATTERN = " *(?:(?:https://|ssh://(?:" + USER + ")?)" + HOST
      + "(?::[0-9]{1,5})?/|" + USER + "(?<sshHost>" + HOST + "):/?)"
      + "[" + PATH_CHARS + "][" + PATH_CHARS + "\\/]* *";
  private static final Pattern FORMAT = Pattern.compile(PATTERN);

  private GitCloneUrl() {
  }

  public static boolean isValid(String url) {
    if (url.length() > MAX_LENGTH) {
      return false;
    }
    final Matcher match = FORMAT.matcher(url);
    if (!match.matches()) {
      return false;
    }
    final String sshHost = match.group("sshHost");
    try {
      if (sshHost != null) {
        return !sshHost.startsWith("[") || URI.create("ssh://" + sshHost).getHost() != null;
      }
      final URI uri = URI.create(url.strip());
      return uri.getHost() != null && uri.getPort() != 0 && uri.getPort() <= 65535
          && uri.getPath().codePoints().noneMatch(Character::isISOControl);
    } catch (final IllegalArgumentException e) {
      return false;
    }
  }
}
