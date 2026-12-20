package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** Read a single immutable tree. Publish all files together with a fast-forward only. */
final class HomepageCommit {
  private final RestClient api;
  private final String base;
  private final GitHubInstallationToken access;

  HomepageCommit(RestClient api, GitHubRepository repository, GitHubInstallationToken access) {
    this.api = api;
    this.base = "/repos/" + repository.owner() + "/" + repository.name();
    this.access = access;
  }

  boolean install(Map<String, String> sources) {
    final String branch = get("").path("default_branch").asText();
    if (!branch.matches("[A-Za-z0-9_][A-Za-z0-9_./-]*") || branch.contains("..")
        || branch.equalsIgnoreCase("canai-blog") || branch.equalsIgnoreCase("gh-pages")
        || branch.equalsIgnoreCase("canai-board")) {
      throw new GitHubAppException("Check the default source branch or download the setup files.");
    }
    final String parent = sha(get("/git/ref/heads/" + branch).path("object"));
    final String tree = sha(get("/git/commits/" + parent).path("tree"));
    if (HomepagePaths.installed(get("/git/trees/" + tree + "?recursive=1"), sources.keySet())) {
      return false;
    }
    final List<Map<String, String>> files = sources.entrySet().stream().map(file ->
        Map.of("path", file.getKey(), "type", "blob", "mode", "100644", "content", file.getValue()))
        .toList();
    final String next = create("trees", Map.of("base_tree", tree, "tree", files));
    final String commit = create("commits", Map.of(
        "message", "Add project homepage and Pages build", "tree", next, "parents", List.of(parent)));
    api.patch().uri(base + "/git/refs/heads/" + branch)
        .headers(headers -> headers.setBearerAuth(access.token()))
        .contentType(MediaType.APPLICATION_JSON).body(Map.of("sha", commit, "force", false))
        .retrieve().onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
          throw new GitHubAppException("Default branch update failed. Check protection rules "
              + "and recent changes. Retry or submit the downloaded files in a pull request.");
        }).toBodilessEntity();
    return true;
  }

  private JsonNode get(String path) {
    final JsonNode response = api.get().uri(base + path)
        .headers(headers -> headers.setBearerAuth(access.token())).retrieve().body(JsonNode.class);
    if (response == null) {
      throw new GitHubAppException("GitHub returned an empty response. Retry setup.");
    }
    return response;
  }

  private String create(String resource, Map<String, Object> body) {
    return sha(api.post().uri(base + "/git/" + resource)
        .headers(headers -> headers.setBearerAuth(access.token()))
        .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class));
  }

  private static String sha(JsonNode node) {
    if (node == null || !node.path("sha").asText().matches("[0-9a-f]{40}")) {
      throw new GitHubAppException("GitHub did not return the expected Git object.");
    }
    return node.path("sha").asText();
  }
}
