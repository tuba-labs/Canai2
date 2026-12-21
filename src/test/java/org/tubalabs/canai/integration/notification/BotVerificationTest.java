package org.tubalabs.canai.integration.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class BotVerificationTest {
  private final HttpClient http = mock(HttpClient.class);
  private final BotVerification verifier = new BotVerification(new ObjectMapper(), http);

  @Test
  void checksTheDiscordBotWithoutPosting() throws Exception {
    respond(200, "{\"bot\":true,\"id\":\"123\"}");
    assertThat(verifier.identity("Discord", "fixture")).isEqualTo("123");
    final HttpRequest request = request();
    assertThat(request.uri()).hasToString("https://discord.com/api/v10/users/@me");
    assertThat(request.method()).isEqualTo("GET");
    assertThat(request.headers().firstValue("Authorization")).contains("Bot fixture");
  }

  @Test
  void checksTheSlackWorkspaceAndBotWithoutPosting() throws Exception {
    respond(200, "{\"ok\":true,\"team_id\":\"T99\",\"bot_id\":\"B23\"}");
    assertThat(verifier.identity("Slack", "xoxb-fixture")).isEqualTo("T99/B23");
    final HttpRequest request = request();
    assertThat(request.uri()).hasToString("https://slack.com/api/auth.test");
    assertThat(request.method()).isEqualTo("POST");
    assertThat(request.headers().firstValue("Authorization")).contains("Bearer xoxb-fixture");
  }

  @Test
  void rejectsMismatchedAndMalformedTokensLocally() {
    rejected("Discord", "xoxb-fixture");
    rejected("Discord", "Bot fixture");
    rejected("Slack", "fixture");
    rejected("Matrix", "fixture");
    verifyNoInteractions(http);
  }

  @Test
  void suppressesProviderAndTransportDetails() throws Exception {
    respond(200, "{\"ok\":false,\"error\":\"fixture\"}");
    rejected("Slack", "xoxb-fixture");
    respond(200, "{\"bot\":false,\"id\":\"123\"}");
    rejected("Discord", "fixture");
    respond(401, "fixture");
    rejected("Discord", "fixture");
    respond(200, "fixture");
    rejected("Discord", "fixture");
    when(http.send(any(), any())).thenThrow(new IOException("fixture"));
    rejected("Slack", "xoxb-fixture");
  }

  private void rejected(String provider, String token) {
    assertThatThrownBy(() -> verifier.identity(provider, token))
        .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("fixture");
  }

  private HttpRequest request() throws Exception {
    final ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
    verify(http).send(request.capture(), any());
    return request.getValue();
  }

  @SuppressWarnings("unchecked")
  private void respond(int code, String body) throws Exception {
    final HttpResponse<String> response = mock(HttpResponse.class);
    when(response.statusCode()).thenReturn(code);
    when(response.body()).thenReturn(body);
    when(http.<String>send(any(), any())).thenReturn(response);
  }
}
