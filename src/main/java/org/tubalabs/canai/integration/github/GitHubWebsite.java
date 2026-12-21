package org.tubalabs.canai.integration.github;

import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.tubalabs.canai.integration.github.HomepageReview.Change;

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
          .retrieve().onStatus(code -> !code.is2xxSuccessful(), (request, error) -> {
            throw GitHubFailure.request("request a website build", error);
          }).toBodilessEntity().getStatusCode().value();
      if (status != 204) {
        throw new GitHubAppException("GitHub did not confirm the website build request.");
      }
    } catch (final RestClientException failure) {
      throw new GitHubAppException("Could not confirm the website build request.", failure);
    }
  }

  @Override
  public HomepageReview review(GitHubRepository repository, Map<String, String> sources) {
    return inspect(repository, sources, false);
  }

  private HomepageReview inspect(GitHubRepository repository, Map<String, String> sources,
      boolean creating) {
    try {
      return new HomepageInspection(app.api(), repository, app.authorize(repository))
          .read(sources, creating);
    } catch (final RestClientException failure) {
      throw new GitHubAppException("Could not read the default branch. Retry setup.", failure);
    }
  }

  @Override
  public HomepageResult install(GitHubRepository repository, Map<String, String> sources,
      Optional<HomepageReview> approved) {
    final HomepageReview current = inspect(repository, sources, approved.isEmpty());
    if (approved.isPresent() && !current.equals(approved.get())) {
      throw new GitHubAppException(GitHubFailure.STALE);
    }
    if (current.files().stream().allMatch(file -> file.change() == Change.IDENTICAL)) {
      return new HomepageResult("Already identical. No commit or build requested.",
          Optional.empty());
    }
    if (approved.isEmpty()
        && current.files().stream().anyMatch(file -> file.change() == Change.OVERWRITE)) {
      return new HomepageResult("Skipped existing setup. Choose Replace default homepage "
          + "to review changes.", Optional.empty());
    }
    try {
      return new HomepageCommit(app.api(), app.authorizeWorkflowPublication(repository))
          .push(current, sources, approved.isPresent());
    } catch (final RestClientException failure) {
      throw new GitHubAppException("Commit unconfirmed. Check GitHub history before retrying.",
          failure);
    }
  }
}
