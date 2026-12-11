package org.tubalabs.canai.app.board.registration;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Pattern;
import org.tubalabs.canai.app.board.registration.BoardConnectionFieldException.Field;
import org.tubalabs.canai.integration.git.GitCloneUrl;

public final class BoardConnectionInput {
  public static final int MAX_NAME_LENGTH = 100;
  public static final String NAME_PATTERN = "(?=.*[\\p{L}\\p{N}])[\\p{L}\\p{M}\\p{N} _\\-]+";
  private static final Pattern NAME = Pattern.compile(NAME_PATTERN);

  private BoardConnectionInput() {
  }

  static BoardBaseDbo validate(BoardBaseDbo input) {
    final String name = Objects.toString(input.name(), "");
    if (name.length() > MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
      throw new BoardConnectionFieldException(Field.NAME,
          "Enter up to " + MAX_NAME_LENGTH + " letters, numbers, spaces, hyphens, or underscores. "
              + "Include at least one letter or number.");
    }
    final String boardName = name.strip();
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
    final String gitPath = Objects.toString(input.gitPath(), "");
    if (!GitCloneUrl.isValid(gitPath)) {
      throw new BoardConnectionFieldException(Field.GIT_URL,
          "Enter a valid SSH or HTTPS repository clone URL.");
    }
    final String url = gitPath.strip();
    final String sshKey = Objects.toString(input.sshKey(), "").strip();
    final String key = sshKey.isEmpty() ? null : keyPath(sshKey, url).toString();
    return input.toBuilder().id(id).name(boardName).gitPath(url).sshKey(key)
        .localFolder(checkout).githubInstallationId(null).build();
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
