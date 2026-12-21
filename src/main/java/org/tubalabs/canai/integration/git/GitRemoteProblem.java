package org.tubalabs.canai.integration.git;

import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** Only fixed labels cross the boundary from untrusted remote output. */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum GitRemoteProblem {
  WORKFLOWS("GitHub denied access for workflow changes.",
      "Grant the GitHub App Contents and Workflows write permissions and approve them on the "
          + "repository installation."),
  PROTECTION("Branch protection or a repository rule blocked the update.",
      "Check branch rules and required checks for the publishing identity."),
  AUTHENTICATION("The remote rejected authentication.",
      "Check the GitHub App credentials or SSH key used by this board."),
  ACCESS("The remote denied repository access.",
      "Check repository access and Contents write permission for publication."),
  COMPETING_UPDATE("Git reported a conflicting branch update.",
      "Check the latest remote branch before retrying."),
  TRANSPORT("The connection to the remote failed.",
      "Check network access and remote availability.");

  private final String problem;
  private final String advice;

  static Optional<GitRemoteProblem> recognize(String output) {
    final String text = output.toLowerCase(Locale.ROOT);
    if (contains(text, "without `workflows` permission", "without `workflow` scope",
        "without workflows permission")
        || text.contains("refusing to allow") && text.contains("workflow")) {
      return Optional.of(WORKFLOWS);
    }
    if (contains(text, "gh006", "gh013", "protected branch", "branch protection",
        "repository rule violations", "required status check", "through a pull request")) {
      return Optional.of(PROTECTION);
    }
    if (contains(text, "authentication failed", "permission denied (publickey",
        "invalid username or token", "could not read username", "error: 401", "bad credentials")) {
      return Optional.of(AUTHENTICATION);
    }
    if (contains(text, "non-fast-forward", "stale info")
        || text.contains("[rejected]") && text.contains("fetch first")
        || text.contains("cannot lock ref") && text.contains("but expected")) {
      return Optional.of(COMPETING_UPDATE);
    }
    if (contains(text, "write access to repository not granted", "error: 403",
        "permission denied", "not accessible by integration")
        || text.contains("permission to ") && text.contains(" denied to ")) {
      return Optional.of(ACCESS);
    }
    if (contains(text, "could not resolve", "failed to connect", "connection refused",
        "connection reset", "timed out", "unexpected disconnect", "remote end hung up",
        "ssl certificate problem", "network is unreachable", "broken pipe")) {
      return Optional.of(TRANSPORT);
    }
    return Optional.empty();
  }

  private static boolean contains(String text, String... patterns) {
    return Stream.of(patterns).anyMatch(text::contains);
  }
}
