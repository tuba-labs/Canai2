package org.tubalabs.canai.integration.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GitHubWebsiteTest {
  private static final GitHubRepository REPO = new GitHubRepository("team", "app");
  private static final String API = "https://api.github.com/repos/team/app";
  private static final String TOKEN = "https://api.github.com/app/installations/123/access_tokens";
  private static final String HEAD = "a".repeat(40);
  private static final String NEXT = "b".repeat(40);
  private static final String EMPTY = "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391";
  private static final Map<String, String> FILES = Map.of("website/index.html", "",
      "website/style.css", "", "website/build.mjs", "", "website/canai-site.txt", "",
      ".github/workflows/canai-pages.yml", "");
  private final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
  private final GitHubWebsite website = new GitHubWebsite(new GitHubApp(jwt, builder.build()));

  private void get(String path, String body) {
    server.expect(requestTo(API + path)).andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
  }

  private void authorize(String contents, boolean workflow) {
    when(jwt.sign()).thenReturn("jwt");
    get("/installation", "{\"id\":123}");
    final String token = """
        {"repositories":["app"],"permissions":{"contents":"%s"%s}}""".formatted(contents,
        workflow ? ",\"workflows\":\"write\"" : "");
    server.expect(requestTo(TOKEN)).andExpect(content().json(token, JsonCompareMode.STRICT))
        .andRespond(withSuccess("{\"token\":\"temporary\"}", MediaType.APPLICATION_JSON));
  }

  @Test
  void dispatchUsesContentsOnlyAndRequiresAcknowledgement() {
    authorize("write", false);
    server.expect(requestTo(API + "/dispatches")).andExpect(method(HttpMethod.POST))
        .andExpect(content().json("""
            {"event_type":"canai-blog","client_payload":{"sha":"revision"}}
            """, JsonCompareMode.STRICT)).andRespond(withStatus(HttpStatus.NO_CONTENT));
    authorize("write", false);
    server.expect(requestTo(API + "/dispatches")).andRespond(withStatus(HttpStatus.FORBIDDEN));
    website.requestBuild(REPO, "revision");
    assertThatThrownBy(() -> website.requestBuild(REPO, "revision"))
        .isInstanceOf(GitHubAppException.class);
    server.verify();
  }

  private void inspect(String head, String entries) {
    authorize("read", false);
    get("", "{\"default_branch\":\"trunk\"}");
    get("/git/ref/heads/trunk", "{\"object\":{\"sha\":\"" + head + "\"}}");
    get("/git/commits/" + head, "{\"tree\":{\"sha\":\"" + HEAD + "\"}}");
    get("/git/trees/" + HEAD + "?recursive=1", "{\"truncated\":false,\"tree\":[" + entries + "]}");
  }

  private static String blob(String path, String hash) {
    return """
        {"path":"%s","type":"blob","mode":"100644","sha":"%s"}""".formatted(path, hash);
  }

  private static String complete(String hash) {
    return FILES.keySet().stream().map(path -> blob(path, hash)).collect(Collectors.joining(","));
  }

  private void commit(String response) {
    authorize("write", true);
    final String additions = FILES.keySet().stream()
        .map(path -> "{\"path\":\"" + path + "\",\"contents\":\"\"}")
        .collect(Collectors.joining(","));
    server.expect(requestTo("https://api.github.com/graphql")).andExpect(method(HttpMethod.POST))
        .andExpect(content().json("""
            {"variables":{"input":{"branch":{"repositoryNameWithOwner":"team/app",
            "branchName":"trunk"},"expectedHeadOid":"%s","fileChanges":{"additions":[%s]}}}}
            """.formatted(HEAD, additions)))
        .andExpect(content().string(org.hamcrest.Matchers.not(
            org.hamcrest.Matchers.containsString("deletions"))))
        .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
  }

  private static String success() {
    return "{\"data\":{\"createCommitOnBranch\":{\"commit\":{\"oid\":\"" + NEXT + "\"}}}}";
  }

  @Test
  void createsOnceAndSkipsExistingFilesWithoutRequestingWriteAccess() {
    inspect(HEAD, "");
    commit(success());
    inspect(NEXT, complete(EMPTY));
    inspect(NEXT, complete(HEAD));
    inspect(NEXT, blob("website/index.html", HEAD));
    assertThat(website.install(REPO, FILES, Optional.empty()).commitUrl())
        .contains("https://github.com/team/app/commit/" + NEXT);
    assertThat(website.install(REPO, FILES, Optional.empty()).message()).contains("identical");
    assertThat(website.install(REPO, FILES, Optional.empty()).message()).contains("Skipped");
    assertThatThrownBy(() -> website.install(REPO, FILES, Optional.empty()))
        .hasMessageContaining("conflicts");
    server.verify();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void replacesPartialOrCompleteSetupInOneConditionalCommit(boolean complete) {
    final String files = (complete ? complete(NEXT) : blob("website/index.html", NEXT))
        + "," + blob("website/about.html", HEAD);
    inspect(HEAD, files);
    inspect(HEAD, files);
    commit(success());
    final HomepageReview review = website.review(REPO, FILES);
    assertThat(review.branch()).isEqualTo("trunk");
    assertThat(review.repository()).isEqualTo("team/app");
    assertThat(review.files()).hasSize(5).filteredOn(file ->
        file.change() == HomepageReview.Change.CREATE).hasSize(complete ? 0 : 4);
    assertThat(website.install(REPO, FILES, Optional.of(review)).message()).contains("committed");
    server.verify();
  }

  @Test
  void handlesHeadMovementDuringCommitAndSendsOnlyChangedBytes() {
    final Map<String, String> sources = new LinkedHashMap<>(FILES);
    sources.put("website/index.html", "Test");
    inspect(HEAD, complete(EMPTY));
    inspect(HEAD, complete(EMPTY));
    authorize("write", true);
    server.expect(requestTo("https://api.github.com/graphql"))
        .andExpect(content().json("""
            {"variables":{"input":{"expectedHeadOid":"%s","fileChanges":{"additions":[
              {"path":"website/index.html","contents":"VGVzdA=="}]}}}}
            """.formatted(HEAD)))
        .andRespond(withSuccess("""
            {"errors":[{"message":"Expected branch to point to private-value"}]}
            """, MediaType.APPLICATION_JSON));
    final HomepageReview review = website.review(REPO, sources);
    assertThatThrownBy(() -> website.install(REPO, sources, Optional.of(review)))
        .hasMessageContaining("branch changed").hasMessageNotContaining("private-value");
    server.verify();
  }

  @Test
  void rejectsChangedHomepageLinksEvenWhenTheBranchAndOverwriteListMatch() {
    inspect(HEAD, complete(NEXT));
    inspect(HEAD, complete(NEXT));
    final HomepageReview review = website.review(REPO, FILES);
    final Map<String, String> changed = new LinkedHashMap<>(FILES);
    changed.put("website/index.html", "Different links");
    assertThatThrownBy(() -> website.install(REPO, changed, Optional.of(review)))
        .hasMessageContaining("Review");
    server.verify();
  }

  @Test
  void rejectsStaleReviewAndUnsafePathsWithoutWriting() {
    inspect(HEAD, "");
    inspect(NEXT, "");
    inspect(HEAD, "{\"path\":\"website\",\"type\":\"blob\",\"mode\":\"120000\"}");
    inspect(HEAD, blob("website/Index.html", HEAD));
    inspect(HEAD, blob("website/index.html", HEAD).replace("100644", "120000"));
    final HomepageReview review = website.review(REPO, FILES);
    assertThatThrownBy(() -> website.install(REPO, FILES, Optional.of(review)))
        .hasMessageContaining("changed");
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> website.review(REPO, FILES)).hasMessageContaining("Unsafe");
    }
    server.verify();
  }

  @Test
  void separatesProtectedBranchesFromTokenAndRateLimitFailures() {
    inspect(HEAD, "");
    commit("{\"errors\":[{\"message\":\"protected branch private-value\"}]}");
    inspect(HEAD, "");
    get("/installation", "{\"id\":123}");
    server.expect(requestTo(TOKEN)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
        .body("private-value"));
    server.expect(requestTo(API + "/installation")).andRespond(withStatus(HttpStatus.FORBIDDEN)
        .body("rate limit exceeded private-value"));
    assertThatThrownBy(() -> website.install(REPO, FILES, Optional.empty()))
        .hasMessageContaining("branch protection").hasMessageNotContaining("private-value");
    assertThatThrownBy(() -> website.install(REPO, FILES, Optional.empty()))
        .hasMessageContaining("Workflows").hasMessageContaining("422")
        .hasMessageNotContaining("private-value");
    assertThatThrownBy(() -> website.review(REPO, FILES)).hasMessageContaining("rate limit")
        .hasMessageNotContaining("private-value").hasMessageNotContaining("Workflows");
    server.verify();
  }
}
