package org.tubalabs.canai.integration.github;

public record GitHubInstallationToken(long installationId, String token) {
  @Override
  public String toString() {
    return "GitHubInstallationToken[installationId=" + installationId + "]";
  }
}
