package org.tubalabs.canai.integration.notification.slack;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;
import org.tubalabs.canai.integration.notification.NotificationProvider;

public final class SlackFixture {
  public static final String TOKEN = "xoxb-workspace-fixture";
  private final RestClient.Builder client = RestClient.builder();
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();

  public NotificationProvider provider() {
    return new SlackProvider(client.build());
  }

  public ResponseActions post() {
    return server.expect(requestTo("https://slack.com/api/chat.postMessage"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN));
  }

  public void verify() {
    server.verify();
  }
}
