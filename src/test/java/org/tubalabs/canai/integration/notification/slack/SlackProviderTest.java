package org.tubalabs.canai.integration.notification.slack;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;

class SlackProviderTest {
  private static final Access ACCESS = new Access("CNEWS", SlackFixture.TOKEN);
  private static final UUID KEY = UUID.randomUUID();
  private static final Optional<String> PARENT = Optional.of("CNEWS:1234567890.000100");
  private static final Notification ARTICLE = new Notification(Event.APPROVAL,
      "Build <@U123> & <!here>", "Approved", "*text* @channel <https://other.test|bad>",
      Optional.of(URI.create("https://team.github.io/news/1.html")),
      Optional.of(URI.create("https://team.github.io/news/1.png")));
  private final SlackFixture slack = new SlackFixture();
  private final NotificationProvider provider = slack.provider();

  @AfterEach
  void verifyCalls() {
    slack.verify();
  }

  @Test
  void postsAccessibleBlocksWithOnlyThePermanentLinkInMarkup() {
    slack.post().andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.channel").value("CNEWS"))
        .andExpect(jsonPath("$.thread_ts").value("1234567890.000100"))
        .andExpect(jsonPath("$.text").value("Build &lt;@U123&gt; &amp; &lt;!here&gt; · Approved\n"
            + "*text* @channel &lt;https://other.test|bad&gt;\nhttps://team.github.io/news/1.html"))
        .andExpect(jsonPath("$.mrkdwn").value(false))
        .andExpect(jsonPath("$.parse").value("none"))
        .andExpect(jsonPath("$.link_names").doesNotExist())
        .andExpect(jsonPath("$.unfurl_links").value(false))
        .andExpect(jsonPath("$.unfurl_media").value(false))
        .andExpect(jsonPath("$.blocks[0].text.type").value("plain_text"))
        .andExpect(jsonPath("$.blocks[1].elements[0].text").value("Approved"))
        .andExpect(jsonPath("$.blocks[2].text.type").value("plain_text"))
        .andExpect(jsonPath("$.blocks[3].text.verbatim").value(true))
        .andExpect(jsonPath("$.blocks[3].text.text")
            .value("<https://team.github.io/news/1.html|Read the article>"))
        .andExpect(jsonPath("$.blocks[4].image_url").value(ARTICLE.screenshot().get().toString()))
        .andExpect(jsonPath("$.blocks[4].alt_text").isNotEmpty())
        .andExpect(request -> assertThat(((MockClientHttpRequest) request).getBodyAsString())
            .doesNotContain(SlackFixture.TOKEN, "<!here>", "<@U123>", "<https://other.test"))
        .andRespond(withSuccess("""
            {"ok":true,"channel":"CNEWS","ts":"1234567891.000020"}
            """, MediaType.APPLICATION_JSON));
    assertThat(sendReply()).isEqualTo(Result.delivered("CNEWS:1234567891.000020"));
  }

  @Test
  void privateAlertsIgnoreParentReceiptsAndEscapeMentions() {
    final Notification alert = new Notification(Event.HOOK_FAILURE, "Stage hook failed",
        "Begin design", "<!channel> & <@U123>", Optional.empty(), Optional.empty());
    slack.post().andExpect(jsonPath("$.thread_ts").doesNotExist())
        .andExpect(jsonPath("$.blocks").doesNotExist())
        .andExpect(jsonPath("$.mrkdwn").value(false))
        .andExpect(jsonPath("$.text").value("Stage hook failed · Begin design\n"
            + "&lt;!channel&gt; &amp; &lt;@U123&gt;"))
        .andRespond(withSuccess("""
            {"ok":true,"channel":"CNEWS","ts":"1.000"}
            """, MediaType.APPLICATION_JSON));
    assertThat(provider.send(ACCESS, KEY, alert, PARENT).status()).isEqualTo(Status.DELIVERED);
  }

  @Test
  void keepsLongCanaiLinksIntactInStandaloneAlerts() {
    final String link = "https://host.example/" + "a".repeat(235) + "/r/team_one/problems";
    final Notification alert = new Notification(Event.BOARD_PROBLEM, "Team · Board history",
        "Synchronization needs attention", link, Optional.empty(), Optional.empty()).toBuilder()
        .testUrl(Optional.of(URI.create("https://test.example.org"))).build();
    slack.post().andExpect(jsonPath("$.thread_ts").doesNotExist())
        .andExpect(jsonPath("$.text").value(alert.headline() + "\n" + link
            + "\nhttps://test.example.org"))
        .andExpect(jsonPath("$.blocks[3].text.text").value("<https://test.example.org|Open test>"))
        .andExpect(jsonPath("$.blocks[2].text.verbatim").value(true))
        .andExpect(jsonPath("$.blocks[2].text.text").value("<" + link + "|Open in Canai>"))
        .andExpect(jsonPath("$.unfurl_links").value(false))
        .andRespond(withSuccess("""
            {"ok":true,"channel":"CNEWS","ts":"1.000"}
            """, MediaType.APPLICATION_JSON));
    assertThat(provider.send(ACCESS, KEY, alert, PARENT).status()).isEqualTo(Status.DELIVERED);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "xoxp-user", "https://example.test", "xoxb-test\r\nBad: header"})
  void invalidTokensNeverReachTheNetworkOrDiagnostics(String token) {
    final Access invalid = new Access("CNEWS", token);
    assertThat(provider.send(invalid, KEY, ARTICLE, PARENT))
        .isEqualTo(Result.failure(Status.UNAVAILABLE));
  }

  @Test
  void longTitlesUseASectionAndEmptyOptionalContentIsOmitted() {
    final Notification post = new Notification(Event.PUBLICATION, "&".repeat(512), "In testing",
        "", ARTICLE.article(), Optional.empty());
    slack.post().andExpect(jsonPath("$.blocks[0].type").value("section"))
        .andExpect(jsonPath("$.blocks[0].text.text").value("&amp;".repeat(512)))
        .andExpect(jsonPath("$.blocks[3]").doesNotExist())
        .andExpect(jsonPath("$.thread_ts").doesNotExist())
        .andRespond(withSuccess("""
            {"ok":true,"channel":"CNEWS","ts":"1.002"}
            """, MediaType.APPLICATION_JSON));
    assertThat(provider.send(ACCESS, KEY, post, Optional.empty()).status())
        .isEqualTo(Status.DELIVERED);
  }

  @ParameterizedTest
  @CsvSource({
      "thread_not_found,MISSING_PARENT", "message_not_found,MISSING_PARENT",
      "channel_not_found,UNAVAILABLE", "not_in_channel,UNAVAILABLE", "is_archived,UNAVAILABLE",
      "token_revoked,UNAVAILABLE", "invalid_auth,UNAVAILABLE", "missing_scope,UNAVAILABLE",
      "restricted_action_thread_locked,UNAVAILABLE", "invalid_blocks,UNAVAILABLE",
      "ratelimited,RETRY", "rate_limited,RETRY", "service_unavailable,RETRY",
      "internal_error,UNKNOWN", "fatal_error,UNKNOWN"
  })
  void classifiesApiErrorsWithoutEchoingThem(String error, Status status) {
    slack.post().andRespond(withSuccess("""
        {"ok":false,"error":"%s","detail":"%s"}
        """.formatted(error, SlackFixture.TOKEN), MediaType.APPLICATION_JSON));
    final Result result = sendReply();
    assertThat(result.status()).isEqualTo(status);
    assertThat(result.toString()).doesNotContain(SlackFixture.TOKEN);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "invalid", "{}", "{\"ok\":true}", "{\"ok\":false}",
      "{\"ok\":true,\"channel\":\"COTHER\",\"ts\":\"1.000\"}",
      "{\"ok\":true,\"channel\":\"CNEWS\",\"ts\":\"xoxb-not-a-timestamp\"}",
      "{\"ok\":true,\"channel\":\"CNEWS\",\"ts\":123.001}"})
  void missingOrUntrustworthyReceiptLeavesOutcomeUncertain(String response) {
    slack.post().andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
    assertThat(sendReply()).isEqualTo(Result.failure(Status.UNKNOWN));
  }

  @ParameterizedTest
  @CsvSource({"429,RETRY", "503,RETRY", "401,UNAVAILABLE", "403,UNAVAILABLE",
      "307,UNKNOWN", "500,UNKNOWN", "504,UNKNOWN"})
  void distinguishesOutagesFromAmbiguousHttpFailures(int code, Status expected) {
    slack.post().andRespond(withStatus(HttpStatus.valueOf(code))
        .header(HttpHeaders.RETRY_AFTER, "65"));
    final Result result = sendReply();
    assertThat(result.status()).isEqualTo(expected);
    assertThat(result.retryAfterSeconds()).isEqualTo(expected == Status.RETRY ? 65 : 0);
  }

  @Test
  void honorsRateLimitsAcrossDestinationsSharingTheBot() {
    slack.post().andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
        .header(HttpHeaders.RETRY_AFTER, "75"));
    assertThat(sendReply()).isEqualTo(Result.retryAfter(75));
    final Access other = new Access("COTHER", SlackFixture.TOKEN);
    final Result deferred = provider.send(other, KEY, ARTICLE, Optional.empty());
    assertThat(deferred.status()).isEqualTo(Status.RETRY);
    assertThat(deferred.retryAfterSeconds()).isPositive();
  }

  @Test
  void lostAcknowledgementDoesNotAllowReplay() {
    slack.post().andRespond(withException(new ConnectException(SlackFixture.TOKEN)));
    slack.post().andRespond(withException(new SocketTimeoutException(SlackFixture.TOKEN)));
    assertThat(sendReply()).isEqualTo(Result.failure(Status.RETRY));
    assertThat(sendReply()).isEqualTo(Result.failure(Status.UNKNOWN));
    assertThat(provider.idempotent()).isFalse();
    assertThat(provider.reconcile(ACCESS, KEY)).isEqualTo(Result.failure(Status.UNKNOWN));
  }

  @Test
  void neverSendsToAnUnrelatedChannelOrFallsBackForAnInvalidReceipt() {
    assertThat(provider.send(ACCESS, KEY, ARTICLE, Optional.of("COTHER:1.001")).status())
        .isEqualTo(Status.UNKNOWN);
    assertThat(provider.send(ACCESS, KEY, ARTICLE, Optional.of("bad")).status())
        .isEqualTo(Status.UNKNOWN);
  }

  private Result sendReply() {
    return provider.send(ACCESS, KEY, ARTICLE, PARENT);
  }
}
