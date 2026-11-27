package org.tubalabs.canai.app;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Pattern;

final class BoardConnectionInput {
  private static final Pattern SSH_REMOTE =
      Pattern.compile("[A-Za-z0-9_][A-Za-z0-9._-]*@"
          + "(?:[A-Za-z0-9_][A-Za-z0-9._-]*|\\[[0-9A-Fa-f:]+\\]):\\S+");

  private BoardConnectionInput() {
  }

  static BoardBaseDbo validate(BoardBaseDbo input) {
    final String boardName = Objects.toString(input.name(), "").strip();
    if (boardName.isBlank() || boardName.length() > 100) {
      throw new IllegalArgumentException("Enter a board name of up to 100 characters.");
    }
    final String id = input.id() == null ? BoardFolders.idFromName(boardName) : input.id().strip();
    if (!BoardFolders.validName(id)) {
      throw new IllegalArgumentException(
          "Enter a folder name of up to 64 letters, numbers, hyphens, or underscores.");
    }
    final String checkout = input.localFolder() == null
        ? BoardFolders.defaultCheckoutPath(id) : input.localFolder();
    if (!BoardFolders.validCheckoutPath(id, checkout)) {
      throw new IllegalArgumentException("The checkout must be a subfolder of boards/" + id + ".");
    }
    final String url = Objects.toString(input.gitPath(), "").strip();
    if (!validGitUrl(url)) {
      throw new IllegalArgumentException("Enter an SSH or HTTPS repository clone URL.");
    }
    final String sshKey = Objects.toString(input.sshKey(), "").strip();
    final String key = sshKey.isEmpty() ? null : keyPath(sshKey, url).toString();
    return input.toBuilder().id(id).name(boardName).gitPath(url).sshKey(key)
        .localFolder(checkout).githubInstallationId(null).build();
  }

  private static boolean validGitUrl(String url) {
    if (url.length() > 2048 || url.chars().anyMatch(Character::isISOControl)) {
      return false;
    }
    if (SSH_REMOTE.matcher(url).matches()) {
      return true;
    }
    try {
      final URI uri = URI.create(url);
      final boolean ssh = "ssh".equals(uri.getScheme());
      final String user = uri.getRawUserInfo();
      return (ssh || "https".equals(uri.getScheme()))
          && uri.getHost() != null && !uri.getHost().startsWith("-")
          && uri.getRawPath() != null && uri.getRawPath().length() > 1
          && uri.getRawQuery() == null && uri.getRawFragment() == null
          && (user == null || ssh && user.matches("[A-Za-z0-9_][A-Za-z0-9._-]*"));
    } catch (final IllegalArgumentException e) {
      return false;
    }
  }

  private static Path keyPath(String input, String url) {
    if (url.startsWith("https://")) {
      throw new IllegalArgumentException("An SSH key path requires an SSH clone URL.");
    }
    try {
      final Path key = Path.of(input);
      if (key.isAbsolute() && Files.isRegularFile(key) && Files.isReadable(key)) {
        return key;
      }
    } catch (final InvalidPathException ignored) {
      // All unreadable key paths get the same form message.
    }
    throw new IllegalArgumentException("Enter the full path to a readable SSH key on this server.");
  }
}
