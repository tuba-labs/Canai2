package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.tubalabs.canai.integration.github.HomepageReview.Change;

/** GitHub checks expectedHeadOid atomically, including when a branch was rewound. */
record HomepageCommit(RestClient api, GitHubInstallationToken access) {
  private static final String MUTATION = """
      mutation Install($input: CreateCommitOnBranchInput!) {
        createCommitOnBranch(input: $input) { commit { oid } }
      }
      """;

  HomepageResult push(HomepageReview review, Map<String, String> sources, boolean replacing) {
    final List<Map<String, String>> additions = review.files().stream()
        .filter(file -> file.change() != Change.IDENTICAL)
        .map(file -> Map.of("path", file.path(), "contents", Base64.getEncoder()
            .encodeToString(sources.get(file.path()).getBytes(StandardCharsets.UTF_8))))
        .toList();
    final String verb = replacing ? "Replace" : "Add";
    final Map<String, Object> input = Map.of(
        "branch", Map.of("repositoryNameWithOwner", review.repository(), "branchName",
            review.branch()),
        "expectedHeadOid", review.revision(),
        "message", Map.of("headline", verb + " project homepage and Pages build"),
        "fileChanges", Map.of("additions", additions));
    final JsonNode response = api.post().uri("/graphql")
        .headers(headers -> headers.setBearerAuth(access.token()))
        .contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("query", MUTATION, "variables", Map.of("input", input)))
        .retrieve().onStatus(status -> !status.is2xxSuccessful(), (request, error) -> {
          throw GitHubFailure.request("commit setup files", error);
        }).body(JsonNode.class);
    if (response != null && !response.path("errors").isEmpty()) {
      throw GitHubFailure.commit(response.path("errors").path(0));
    }
    final String sha = response == null ? "" : response.path("data")
        .path("createCommitOnBranch").path("commit").path("oid").asText();
    if (!sha.matches("[0-9a-f]{40}")) {
      throw new GitHubAppException("Commit unconfirmed. Check GitHub history before retrying.");
    }
    return new HomepageResult("Setup committed to " + review.branch()
        + ". Check Project website in GitHub Actions for build and deployment status.",
        Optional.of("https://github.com/" + review.repository() + "/commit/" + sha));
  }
}
