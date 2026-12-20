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

import java.util.Map;
import org.junit.jupiter.api.Test;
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
  private static final String SHA = "c".repeat(40);
  private static final String OBJECT = "{\"sha\":\"" + SHA + "\"}";
  private static final Map<String, String> SOURCES = Map.of("website/canai-site.txt", "version",
      "website/index.html", "Home", ".github/workflows/canai-pages.yml", "Workflow");
  private final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
  private final GitHubWebsite website = new GitHubWebsite(new GitHubApp(jwt, builder.build()));

  private void get(String path, String body) {
    server.expect(requestTo(API + path)).andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
  }

  private void authorize(boolean workflows) {
    when(jwt.sign()).thenReturn("jwt");
    get("/installation", "{\"id\":123}");
    final String permissions = workflows ? "\"contents\":\"write\",\"workflows\":\"write\""
        : "\"contents\":\"write\"";
    final String token = "{\"repositories\":[\"app\"],\"permissions\":{" + permissions + "}}";
    server.expect(requestTo(TOKEN)).andExpect(content().json(token, JsonCompareMode.STRICT))
        .andRespond(withSuccess("{\"token\":\"temporary\"}", MediaType.APPLICATION_JSON));
  }

  @Test
  void dispatchUsesContentsOnlyAndRequiresAcknowledgement() {
    authorize(false);
    server.expect(requestTo(API + "/dispatches")).andExpect(method(HttpMethod.POST))
        .andExpect(content().json("""
            {"event_type":"canai-blog","client_payload":{"sha":"revision"}}
            """, JsonCompareMode.STRICT)).andRespond(withStatus(HttpStatus.NO_CONTENT));
    authorize(false);
    server.expect(requestTo(API + "/dispatches")).andRespond(withStatus(HttpStatus.FORBIDDEN));
    website.requestBuild(REPO, "revision");
    assertThatThrownBy(() -> website.requestBuild(REPO, "revision"))
        .isInstanceOf(GitHubAppException.class);
    server.verify();
  }

  @Test
  void explainsMissingWorkflowAccess() {
    when(jwt.sign()).thenReturn("jwt");
    get("/installation", "{\"id\":123}");
    server.expect(requestTo(TOKEN)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));
    assertThatThrownBy(() -> website.install(REPO, SOURCES)).hasMessageContaining("Workflows");
    server.verify();
  }

  private void tree(String entries) {
    authorize(true);
    get("", "{\"default_branch\":\"trunk\"}");
    get("/git/ref/heads/trunk", "{\"object\":" + OBJECT + "}");
    get("/git/commits/" + SHA, "{\"tree\":" + OBJECT + "}");
    get("/git/trees/" + SHA + "?recursive=1", "{\"truncated\":false,\"tree\":[" + entries + "]}");
  }

  @Test
  void refusesConflictsAndLeavesEditedSourcesAloneOnRetry() {
    tree("{\"path\":\"website\",\"type\":\"tree\"}");
    tree("""
        {"path":"website","type":"tree"},
        {"path":"website/index.html","mode":"100644"},
        {"path":"website/canai-site.txt","mode":"100644"},
        {"path":".github/workflows/canai-pages.yml","mode":"100644"}
        """);
    assertThatThrownBy(() -> website.install(REPO, SOURCES)).hasMessageContaining("conflict");
    assertThat(website.install(REPO, SOURCES)).isFalse();
    server.verify();
  }

  private void install(HttpStatus status) {
    tree("");
    server.expect(requestTo(API + "/git/trees"))
        .andExpect(content().json("{\"base_tree\":\"" + SHA + "\"}"))
        .andRespond(withSuccess(OBJECT, MediaType.APPLICATION_JSON));
    server.expect(requestTo(API + "/git/commits"))
        .andExpect(content().json("{\"parents\":[\"" + SHA + "\"]}"))
        .andRespond(withSuccess(OBJECT, MediaType.APPLICATION_JSON));
    final String update = "{\"force\":false,\"sha\":\"" + SHA + "\"}";
    server.expect(requestTo(API + "/git/refs/heads/trunk")).andExpect(method(HttpMethod.PATCH))
        .andExpect(content().json(update, JsonCompareMode.STRICT))
        .andRespond(withStatus(status));
  }

  @Test
  void fastForwardsDefaultBranchOnlyAndSuggestsPullRequestWhenProtected() {
    install(HttpStatus.CONFLICT);
    install(HttpStatus.OK);
    assertThatThrownBy(() -> website.install(REPO, SOURCES)).hasMessageContaining("protection");
    assertThat(website.install(REPO, SOURCES)).isTrue();
    server.verify();
  }
}
