package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.client.RestClient;

record HomepageInspection(RestClient api, GitHubRepository repository,
                          GitHubInstallationToken access) {
  HomepageReview read(Map<String, String> sources, boolean creating) {
    final String branch = get("").path("default_branch").asText();
    if (!branch.matches("[A-Za-z0-9_][A-Za-z0-9_./-]*") || branch.contains("..")
        || branch.contains("//") || branch.contains("/.") || branch.endsWith("/")
        || branch.equalsIgnoreCase("canai-blog") || branch.equalsIgnoreCase("gh-pages")
        || branch.equalsIgnoreCase("canai-board")) {
      throw new GitHubAppException("Check the default source branch or download the setup files.");
    }
    final String parent = sha(get("/git/ref/heads/" + branch).path("object"));
    final String tree = sha(get("/git/commits/" + parent).path("tree"));
    return new HomepageReview(name(), branch, parent,
        HomepagePaths.inspect(get("/git/trees/" + tree + "?recursive=1"), sources, creating));
  }

  private String name() {
    return repository.owner() + "/" + repository.name();
  }

  private JsonNode get(String path) {
    final JsonNode response = api.get().uri("/repos/" + name() + path)
        .headers(headers -> headers.setBearerAuth(access.token())).retrieve()
        .onStatus(status -> !status.is2xxSuccessful(), (request, error) -> {
          throw GitHubFailure.request("read the default branch", error);
        }).body(JsonNode.class);
    if (response == null) {
      throw new GitHubAppException("GitHub returned an empty response. Retry setup.");
    }
    return response;
  }

  private static String sha(JsonNode node) {
    if (!node.path("sha").asText().matches("[0-9a-f]{40}")) {
      throw new GitHubAppException("GitHub did not return the expected Git object.");
    }
    return node.path("sha").asText();
  }
}
