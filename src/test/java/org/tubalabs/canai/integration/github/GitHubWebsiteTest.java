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
  private final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
  private final GitHubWebsite website = new GitHubWebsite(new GitHubApp(jwt, builder.build()));

  private void get(String path, String body) {
    server.expect(requestTo(API + path)).andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
  }

  private void authorize() {
    when(jwt.sign()).thenReturn("jwt");
    get("/installation", "{\"id\":123}");
    final String token = """
        {"repositories":["app"],"permissions":{"contents":"write"}}""";
    server.expect(requestTo(TOKEN)).andExpect(content().json(token, JsonCompareMode.STRICT))
        .andRespond(withSuccess("{\"token\":\"temporary\"}", MediaType.APPLICATION_JSON));
  }

  @Test
  void dispatchUsesContentsOnlyAndRequiresAcknowledgement() {
    authorize();
    server.expect(requestTo(API + "/dispatches")).andExpect(method(HttpMethod.POST))
        .andExpect(content().json("""
            {"event_type":"canai-blog","client_payload":{"sha":"revision"}}
            """, JsonCompareMode.STRICT)).andRespond(withStatus(HttpStatus.NO_CONTENT));
    authorize();
    server.expect(requestTo(API + "/dispatches")).andRespond(withStatus(HttpStatus.FORBIDDEN));
    website.requestBuild(REPO, "revision");
    assertThatThrownBy(() -> website.requestBuild(REPO, "revision"))
        .isInstanceOf(GitHubAppException.class);
    server.verify();
  }
}
