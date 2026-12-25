package org.tubalabs.canai.integration.notification.discord;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;

class DiscordProviderTest {
  private static final Access ACCESS = new Access("123456789012345678", "private-bot-token");
  private static final Access OTHER = new Access("987654321012345678", ACCESS.credential());
  private static final UUID KEY = UUID.randomUUID();
  private static final Notification POST = new Notification(Event.PUBLICATION, "New feature",
      "In testing", "A public excerpt.", Optional.of(URI.create("https://example.org/news")),
      Optional.of(URI.create("https://example.org/screen.png")));
  private DiscordFixture discord;
  private NotificationProvider provider;

  @BeforeEach
  void setUp() throws Exception {
    discord = new DiscordFixture();
    provider = discord.provider();
  }

  private Result send(Access access) {
    return provider.send(access, KEY, POST, Optional.empty());
  }

  @Test
  void sendsEmbedWithBoundedTimeoutAndBotAuthorizationOnlyInHeader() throws IOException {
    discord.reply(200, "{\"id\":\"12345678901234567890\"}");
    assertThat(send(ACCESS)).isEqualTo(Result.delivered("12345678901234567890"));
    final HttpRequest request = discord.requests().getFirst();
    assertThat(request.method()).isEqualTo("POST");
    assertThat(request.uri().toString()).isEqualTo(
        "https://discord.com/api/v10/channels/" + ACCESS.address() + "/messages");
    assertThat(request.timeout()).isPresent();
    assertThat(request.headers().firstValue("Authorization"))
        .contains("Bot " + ACCESS.credential());
    final JsonNode body = discord.body(0);
    assertThat(body.toString()).doesNotContain(ACCESS.credential(), ACCESS.address());
    assertThat(body.has("message_reference")).isFalse();
    assertThat(body.path("nonce").asText()).hasSize(22);
    assertThat(body.path("enforce_nonce").asBoolean()).isTrue();
    final JsonNode embed = body.at("/embeds/0");
    assertThat(embed.path("title").asText()).isEqualTo(POST.title());
    assertThat(embed.path("description").asText()).isEqualTo(POST.excerpt());
    assertThat(embed.at("/footer/text").asText()).isEqualTo(POST.status());
    assertThat(embed.path("url").asText()).isEqualTo(POST.article().orElseThrow().toString());
    assertThat(embed.at("/image/url").asText())
        .isEqualTo(POST.screenshot().orElseThrow().toString());
  }

  @ParameterizedTest
  @CsvSource({"NEEDS_INPUT,Needs human input,Needs human input",
      "MANUAL_TEST,Ready for RC,Ready for RC · iteration 2",
      "EXECUTION_FAILURE,Execution failure,Invalid AI reply",
      "TICKET_CLOSED,Ticket closed,Ticket cancelled",
      "INVESTIGATION_ANSWER,Investigation answer available,Answer available · turn 3",
      "BOARD_PROBLEM,New board problem,Synchronization needs attention"})
  void rendersStandaloneAlertsWithTheirSpecificOutcomeAndIntactLink(Event event, String label,
      String status) throws IOException {
    final String link = "https://host.example/canai_app/r/team_one/problems";
    final Notification alert = new Notification(event, "Team board · Reference", status, link,
        Optional.empty(), Optional.empty()).toBuilder()
        .testUrl(Optional.of(URI.create("https://test.example.org"))).build();
    discord.reply(200, "{\"id\":\"1\"}");
    assertThat(provider.send(ACCESS, KEY, alert, Optional.empty()))
        .isEqualTo(Result.delivered("1"));
    final JsonNode body = discord.body(0);
    assertThat(body.has("message_reference")).isFalse();
    final JsonNode embed = body.at("/embeds/0");
    assertThat(embed.at("/author/name").asText()).isEqualTo("Canai · " + label);
    assertThat(embed.path("title").asText()).isEqualTo(alert.title());
    assertThat(embed.at("/footer/text").asText()).isEqualTo(status);
    assertThat(embed.at("/fields/0/value").asText())
        .isEqualTo("[Open test](https://test.example.org)");
    assertThat(embed.path("description").asText()).isEqualTo("[Open in Canai](" + link + ")");
  }

  @Test
  void truncatesWithoutSplittingUnicodeOrAllowingMentions() throws IOException {
    final String mentions = "@everyone @here <@123> <@!123> <@&456> [link](https://bad.test)";
    final Notification update = new Notification(Event.APPROVAL, "t".repeat(254) + "🚀🚀",
        "Approved", mentions + "🌍".repeat(3000), POST.article(), Optional.empty());
    discord.reply(200, "{\"id\":\"2\"}");
    provider.send(ACCESS, KEY, update, Optional.of("1"));
    final JsonNode body = discord.body(0);
    assertThat(body.at("/allowed_mentions/parse").isArray()).isTrue();
    assertThat(body.at("/allowed_mentions/parse").size()).isZero();
    assertThat(body.at("/allowed_mentions/replied_user").asBoolean(true)).isFalse();
    assertThat(body.toString()).doesNotContain("@everyone", "@here", "<@", "[link](", "�");
    final JsonNode embed = body.at("/embeds/0");
    assertThat(embed.path("title").asText()).isEqualTo("t".repeat(254) + "…");
    assertThat(embed.path("description").asText()).hasSizeLessThanOrEqualTo(1024).endsWith("…");
    assertThat(embed.has("image")).isFalse();
    assertThat(body.at("/message_reference/message_id").asText()).isEqualTo("1");
    assertThat(body.at("/message_reference/fail_if_not_exists").asBoolean()).isTrue();
  }

  @Test
  void rejectsInvalidAccessWithoutContactingDiscord() {
    for (final Access access : List.of(new Access("https://bad.test", ACCESS.credential()),
        new Access("18446744073709551616", "secret"), new Access("0", "secret"),
        new Access(ACCESS.address(), ""), new Access(ACCESS.address(), "Bot secret"),
        new Access(ACCESS.address(), "secret\r\nHeader"))) {
      assertThat(provider.validationError(access)).isPresent();
      final Result denied = send(access);
      assertThat(denied.status()).isEqualTo(Status.UNAVAILABLE);
      assertThat(denied.toString()).doesNotContain("secret", ACCESS.credential(), "bad.test");
    }
    assertThat(discord.requests()).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({"401,0,bot token", "403,50013,permissions", "403,50001,permissions",
      "400,160002,Read Message History", "400,160009,Read Message History",
      "404,10003,channel ID", "404,0,channel ID", "400,50035,rejected"})
  void onlyExplicitMissingMessageAllowsFallback(int status, int code, String advice) {
    discord.reply(status, "{\"message\":\"private-bot-token\",\"code\":" + code + "}");
    final Result result = provider.send(ACCESS, KEY, POST, Optional.of("1"));
    assertThat(result.status()).isEqualTo(Status.UNAVAILABLE);
    assertThat(result.advice().orElseThrow()).contains(advice).doesNotContain(ACCESS.credential());
  }

  @Test
  void rejectedCredentialStopsOtherDestinationsUsingThatTokenUntilReplaced() {
    discord.reply(401, "{\"code\":50014}");
    discord.reply(200, "{\"id\":\"1\"}");
    final Result rejected = send(ACCESS);
    assertThat(rejected.status()).isEqualTo(Status.UNAVAILABLE);
    assertThat(send(OTHER)).isEqualTo(rejected);
    assertThat(send(new Access(OTHER.address(), "replacement"))).isEqualTo(Result.delivered("1"));
    assertThat(discord.requests()).hasSize(2);
  }

  @Test
  void sharesResourceLimitAcrossBotsOnlyForAffectedChannel() {
    final Access second = new Access(ACCESS.address(), "another-token");
    discord.reply(429, "{\"retry_after\":12.5}", Map.of("X-RateLimit-Scope", List.of("shared")));
    discord.reply(200, "{\"id\":\"1\"}");
    discord.reply(200, "{\"id\":\"2\"}");
    assertThat(send(ACCESS)).isEqualTo(Result.rateLimitedUntil(12500));
    assertThat(send(second)).isEqualTo(Result.rateLimitedUntil(12500));
    assertThat(send(OTHER)).isEqualTo(Result.delivered("1"));
    discord.now(12500);
    assertThat(send(second)).isEqualTo(Result.delivered("2"));
    assertThat(discord.requests()).hasSize(3);
  }

  @Test
  void retriesWriteLimitsAndOverloadWithoutReplacingTheParent() {
    discord.reply(400, "{\"code\":20028,\"retry_after\":7}");
    discord.reply(400, "{\"code\":130000}");
    assertThat(provider.send(ACCESS, KEY, POST, Optional.of("1")))
        .isEqualTo(Result.rateLimitedUntil(7000));
    discord.now(7000);
    assertThat(provider.send(ACCESS, KEY, POST, Optional.of("1")).status()).isEqualTo(Status.RETRY);
  }

  @Test
  void missingMessageRequiresAReplyAndAnExplicitError() {
    discord.reply(404, "{\"code\":10008}");
    discord.reply(404, "{\"code\":10008}");
    assertThat(send(ACCESS).status()).isEqualTo(Status.UNAVAILABLE);
    assertThat(provider.send(ACCESS, KEY, POST, Optional.of("1")).status())
        .isEqualTo(Status.MISSING_PARENT);
  }

  @Test
  void honorsChannelAndBotLimitsAcrossConversations() {
    discord.now(1000);
    discord.reply(429, "{\"retry_after\":12.3456}", Map.of("Retry-After", List.of("12")));
    discord.reply(429, "{\"global\":true}", Map.of("Retry-After", List.of("30")));
    discord.reply(200, "{\"id\":\"1\"}");
    assertThat(send(ACCESS)).isEqualTo(Result.rateLimitedUntil(13346));
    assertThat(send(ACCESS)).isEqualTo(Result.rateLimitedUntil(13346));
    assertThat(send(OTHER)).isEqualTo(Result.rateLimitedUntil(31000));
    assertThat(send(ACCESS)).isEqualTo(Result.rateLimitedUntil(31000));
    assertThat(send(new Access(ACCESS.address(), "another-token")))
        .isEqualTo(Result.delivered("1"));
    assertThat(discord.requests()).hasSize(3);
  }

  @Test
  void usesAbsoluteResetIfRelativeDelayMissing() {
    discord.now(3000);
    discord.reply(429, "malformed", Map.of("X-RateLimit-Reset", List.of("10.5")));
    assertThat(send(ACCESS)).isEqualTo(Result.rateLimitedUntil(10500));
  }

  @Test
  void exhaustedSuccessDefersNextPostUntilReset() {
    discord.reply(200, "{\"id\":\"1\"}", Map.of("X-RateLimit-Remaining", List.of("0"),
        "X-RateLimit-Reset-After", List.of("4.5")));
    discord.reply(200, "{\"id\":\"2\"}");
    assertThat(send(ACCESS)).isEqualTo(Result.delivered("1"));
    discord.now(4499);
    assertThat(send(ACCESS)).isEqualTo(Result.rateLimitedUntil(4500));
    discord.now(4500);
    assertThat(send(ACCESS)).isEqualTo(Result.delivered("2"));
  }

  @Test
  void neverReliesOnShortNonceWindowForAmbiguousOutcomes() throws Exception {
    discord.reply(503, "not JSON");
    discord.reply(200, "{\"id\":\"private-bot-token\"}");
    discord.reply(200, "{\"id\":\"1\",\"channel_id\":\"2\"}");
    discord.reply(200, "{\"id\":\"1\",\"channel_id\":null}");
    discord.reply(200, "not JSON");
    assertThat(send(ACCESS).status()).isEqualTo(Status.RETRY);
    assertThat(send(ACCESS).status()).isEqualTo(Status.UNKNOWN);
    assertThat(send(ACCESS).status()).isEqualTo(Status.UNKNOWN);
    assertThat(send(ACCESS).status()).isEqualTo(Status.UNKNOWN);
    assertThat(send(ACCESS).status()).isEqualTo(Status.UNKNOWN);
    discord.fail(new ConnectException("private-bot-token"));
    assertThat(send(ACCESS).status()).isEqualTo(Status.RETRY);
    discord.fail(new HttpTimeoutException("private-bot-token"));
    assertThat(send(ACCESS)).isEqualTo(Result.failure(Status.UNKNOWN));
    assertThat(provider.idempotent()).isFalse();
    assertThat(provider.reconcile(ACCESS, KEY).status()).isEqualTo(Status.UNKNOWN);
  }
}
