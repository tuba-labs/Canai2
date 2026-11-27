package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class GitHubApp {
  private final GitHubAppJwt jwt;
  private final RestClient api;

  @Autowired
  GitHubApp(GitHubAppJwt jwt, RestClient.Builder builder) {
    this(jwt, configure(builder).requestFactory(requestFactory()).build());
  }

  GitHubApp(GitHubAppJwt jwt, RestClient api) {
    this.jwt = jwt;
    this.api = api;
  }

  public boolean configured() {
    return jwt.configured();
  }

  public GitHubInstallationToken authorize(GitHubRepository repository) {
    final String signature = jwt.sign();
    try {
      final JsonNode installation = response(api.get()
          .uri("/repos/{owner}/{repo}/installation", repository.owner(), repository.name())
          .headers(headers -> headers.setBearerAuth(signature)).retrieve());
      final long id = installation.path("id").longValue();
      if (id <= 0) {
        throw new GitHubAppException("GitHub did not return an installation ID.");
      }
      final JsonNode access = response(api.post()
          .uri("/app/installations/{id}/access_tokens", id)
          .headers(headers -> headers.setBearerAuth(signature))
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("repositories", List.of(repository.name()),
              "permissions", Map.of("contents", "read"))).retrieve());
      final String token = access.path("token").textValue();
      if (token == null || token.isBlank()) {
        throw new GitHubAppException("GitHub did not return an installation access token.");
      }
      return new GitHubInstallationToken(id, token);
    } catch (final RestClientException e) {
      throw new GitHubAppException("Could not reach GitHub or read its response. Try again.", e);
    }
  }

  static RestClient.Builder configure(RestClient.Builder builder) {
    return builder.baseUrl("https://api.github.com")
        .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
        .defaultHeader("X-GitHub-Api-Version", "2026-03-10")
        .defaultStatusHandler(status -> !status.is2xxSuccessful(), (request, response) -> {
          throw new GitHubAppException(errorForStatus(response.getStatusCode().value()));
        });
  }

  private static String errorForStatus(int code) {
    return switch (code) {
      case 301, 302, 307, 308 -> "Use the repository's current GitHub clone URL.";
      case 401 -> "GitHub rejected the app credentials. Check the app ID and private key.";
      case 403, 404, 422 ->
          "Give the GitHub App access to this repository with Contents read permission.";
      default -> "GitHub App request failed (HTTP " + code + ").";
    };
  }

  private static JsonNode response(RestClient.ResponseSpec response) {
    final JsonNode body = response.body(JsonNode.class);
    if (body == null) {
      throw new GitHubAppException("GitHub returned an empty response.");
    }
    return body;
  }

  private static JdkClientHttpRequestFactory requestFactory() {
    final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    final JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
    factory.setReadTimeout(Duration.ofSeconds(15));
    return factory;
  }
}
