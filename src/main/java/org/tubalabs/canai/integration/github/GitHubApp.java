package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class GitHubApp {
  private static final Pattern APP_SLUG = Pattern.compile("[a-z0-9][a-z0-9-]*");
  private static final Pattern INSTALLATION_PAGE = Pattern.compile(
      "https://github\\.com/(?:organizations/[A-Za-z0-9_-]+/)?settings/installations/[0-9]+");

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
    return authorize(repository, Map.of("contents", "read"));
  }

  public GitHubInstallationToken authorizePublication(GitHubRepository repository) {
    return authorize(repository, Map.of("contents", "write"));
  }

  public GitHubInstallationToken authorizeWorkflowPublication(GitHubRepository repository) {
    return authorize(repository, Map.of("contents", "write", "workflows", "write"));
  }

  RestClient api() {
    return api;
  }

  private GitHubInstallationToken authorize(GitHubRepository repository,
      Map<String, String> permissions) {
    final String signature = jwt.sign();
    try {
      final JsonNode installation = repositoryResponse(api.get()
          .uri("/repos/{owner}/{repo}/installation", repository.owner(), repository.name())
          .headers(headers -> headers.setBearerAuth(signature)).retrieve(),
          "find the GitHub App installation");
      final long id = installation.path("id").longValue();
      if (id <= 0) {
        throw new GitHubAppException("GitHub did not return an installation ID.");
      }
      final JsonNode access = repositoryResponse(api.post()
          .uri("/app/installations/{id}/access_tokens", id)
          .headers(headers -> headers.setBearerAuth(signature))
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("repositories", List.of(repository.name()),
              "permissions", permissions)).retrieve(),
          permissions.containsKey("workflows")
              ? GitHubFailure.WORKFLOWS
              : "request Contents " + permissions.get("contents") + " access");
      final String token = access.path("token").textValue();
      if ("write".equals(permissions.get("contents")) && access.has("permissions")
          && !"write".equals(access.path("permissions").path("contents").asText())) {
        throw new GitHubAppException("Grant the GitHub App Contents write access and retry.");
      }
      if (permissions.containsKey("workflows") && access.has("permissions")
          && !"write".equals(access.path("permissions").path("workflows").asText())) {
        throw new GitHubRepositoryAccessException(
            "Approve Workflows write permission on the GitHub App installation, then retry.",
            GitHubRepositoryAccessException.Reason.WORKFLOWS);
      }
      if (token == null || token.isBlank()) {
        throw new GitHubAppException("GitHub did not return an installation access token.");
      }
      return new GitHubInstallationToken(id, token);
    } catch (final RestClientException e) {
      throw new GitHubAppException("Could not reach GitHub or read its response. Try again.", e);
    }
  }

  public URI accessPage(Optional<GitHubRepository> repository) {
    final String signature = jwt.sign();
    try {
      return repository.flatMap(repo -> settingsPage("/orgs/{owner}/installation",
              repo.owner(), signature).or(() -> settingsPage("/users/{owner}/installation",
              repo.owner(), signature)))
          .orElseGet(() -> installPage(signature));
    } catch (final RestClientException e) {
      throw new GitHubAppException("Could not reach GitHub or read its response. Try again.", e);
    }
  }

  private Optional<URI> settingsPage(String endpoint, String owner, String signature) {
    return api.get().uri(endpoint, owner).headers(headers -> headers.setBearerAuth(signature))
        .exchange((request, response) -> {
          final HttpStatusCode status = response.getStatusCode();
          if (status.value() == 404) {
            return Optional.empty();
          }
          if (!status.is2xxSuccessful()) {
            throw new GitHubAppException(errorForStatus(status.value()));
          }
          final String url = requireBody(response.bodyTo(JsonNode.class)).path("html_url").asText();
          if (!INSTALLATION_PAGE.matcher(url).matches()) {
            throw new GitHubAppException("GitHub did not return an installation settings URL.");
          }
          return Optional.of(URI.create(url));
        });
  }

  private URI installPage(String signature) {
    final JsonNode app = requireBody(api.get().uri("/app")
        .headers(headers -> headers.setBearerAuth(signature)).retrieve().body(JsonNode.class));
    final String slug = app.path("slug").asText();
    if (!APP_SLUG.matcher(slug).matches()) {
      throw new GitHubAppException("GitHub did not return the app name for installation.");
    }
    return URI.create("https://github.com/apps/" + slug + "/installations/new");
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
      default -> "GitHub App request failed (HTTP " + code + ").";
    };
  }

  private static JsonNode repositoryResponse(RestClient.ResponseSpec response, String message) {
    return requireBody(response.onStatus(
        status -> status.value() == 401 || status.value() == 403 || status.value() == 404
            || status.value() == 422
            || status.value() == 429,
        (request, error) -> {
          throw GitHubFailure.request(message, error);
        }).body(JsonNode.class));
  }

  private static JsonNode requireBody(JsonNode body) {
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
