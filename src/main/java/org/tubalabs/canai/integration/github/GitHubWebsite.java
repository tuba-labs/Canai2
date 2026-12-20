package org.tubalabs.canai.integration.github;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

@Component
@RequiredArgsConstructor
final class GitHubWebsite implements WebsiteRepository {
  private final GitHubApp app;

  @Override
  public void requestBuild(GitHubRepository repository, String revision) {
    final GitHubInstallationToken access = app.authorizePublication(repository);
    try {
      final int status = app.api().post()
          .uri("/repos/{owner}/{repo}/dispatches", repository.owner(), repository.name())
          .headers(headers -> headers.setBearerAuth(access.token()))
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("event_type", "canai-blog", "client_payload", Map.of("sha", revision)))
          .retrieve().toBodilessEntity().getStatusCode().value();
      if (status != 204) {
        throw new GitHubAppException("GitHub did not confirm the website build request.");
      }
    } catch (final RestClientException failure) {
      throw new GitHubAppException("Could not confirm the website build request.", failure);
    }
  }
}
