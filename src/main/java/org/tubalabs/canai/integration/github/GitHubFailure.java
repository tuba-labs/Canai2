package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.http.client.ClientHttpResponse;
import org.tubalabs.canai.integration.github.GitHubRepositoryAccessException.Reason;

/** Keep diagnostics actionable without echoing untrusted API bodies or authorization data. */
final class GitHubFailure {
  static final String WORKFLOWS = "request Contents and Workflows write access";
  private static final String PROTECTION = "Check branch protection and rulesets. "
      + "Submit the downloaded files in a pull request if direct pushes are blocked.";
  static final String STALE = "The default branch changed or setup files changed. "
      + "Review replacement again.";

  private GitHubFailure() {
  }

  static GitHubAppException request(String action, ClientHttpResponse response) throws IOException {
    final int code = response.getStatusCode().value();
    final String detail = new String(response.getBody().readNBytes(4096), StandardCharsets.UTF_8)
        .toLowerCase(Locale.ROOT);
    final String hint;
    if (code == 429 || detail.contains("rate limit")
        || "0".equals(response.getHeaders().getFirst("X-RateLimit-Remaining"))) {
      hint = "GitHub rate limit reached. Wait and retry.";
    } else if (detail.contains("suspended")) {
      hint = "Check whether the GitHub App installation is suspended.";
    } else if (detail.contains("ip allow list") || detail.contains("ip allowlist")) {
      hint = "Check the organization's IP allow list for the Canai server.";
    } else if (code == 401 || detail.contains("bad credentials")) {
      return new GitHubRepositoryAccessException("Check GitHub App credentials and server time.",
          Reason.AUTHENTICATION);
    } else if (code == 404) {
      hint = "Check the clone URL, default branch and GitHub App installation.";
    } else if (action.equals(WORKFLOWS) && (code == 403 || code == 422)) {
      return new GitHubRepositoryAccessException("Could not " + action + " (GitHub HTTP "
          + code + "). Grant and approve Contents and Workflows write permissions on the "
          + "GitHub App installation, then retry.", Reason.WORKFLOWS);
    } else if (detail.contains("permissions requested are not granted")
        || detail.contains("permissions requested are not allowed")) {
      hint = "Approve the requested permissions on the GitHub App installation.";
    } else if (code == 403 || code == 422 || code == 409) {
      hint = action.equals("commit setup files") ? PROTECTION
          : "Check repository access and requested GitHub App permissions.";
    } else {
      hint = "Check GitHub status and repository history before retrying.";
    }
    final String message = "Could not " + action + " (GitHub HTTP " + code + "). " + hint;
    return code == 403 || code == 404 || code == 422
        ? new GitHubRepositoryAccessException(message) : new GitHubAppException(message);
  }

  static GitHubAppException commit(JsonNode error) {
    final String detail = error.path("message").asText().toLowerCase(Locale.ROOT);
    if (detail.contains("expectedheadoid") || detail.contains("expected head")
        || detail.contains("expected branch") || detail.contains("head oid")
        || detail.contains("expected the branch") || detail.contains("does not match")) {
      return new GitHubAppException(STALE);
    }
    if (detail.contains("rate limit")) {
      return new GitHubAppException("GitHub rate limit reached. Wait and review again.");
    }
    if (detail.contains("workflow") || detail.contains("accessible by integration")) {
      return new GitHubAppException("GitHub denied the update. Check repository access "
          + "and approval for Contents and Workflows write permissions.");
    }
    if (detail.contains("protected") || detail.contains("rule") || detail.contains("pull request")
        || detail.contains("required status")) {
      return new GitHubAppException("GitHub rejected the commit. " + PROTECTION);
    }
    return new GitHubAppException("GitHub rejected the commit. Review the latest branch, "
        + "repository access and branch protection or submit the download in a pull request.");
  }
}
