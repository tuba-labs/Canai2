package org.tubalabs.canai.app.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.BlogAnnouncements;
import org.tubalabs.canai.app.notification.NotificationEvents;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.notification.settings.BotConnections;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.report.ReportOutbox;
import org.tubalabs.canai.app.report.ReportPublished;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.HookFailed;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.discord.DiscordFixture;
import org.tubalabs.canai.integration.notification.slack.SlackFixture;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class DiscordDeliveryTest {
  private static final TicketId TICKET = new TicketId("CA-261219-ABC234");
  private static final URI URL = URI.create("https://team.github.io/blog/" + TICKET + ".html");
  private static final Access ACCESS = new Access("123456789012345678", "private-token");
  private static final Destination NEWS = new Destination(UUID.randomUUID(), "News", "Discord",
      true, new Subscriptions(true, true, true, true, true, false));
  private DiscordFixture discord;
  private final SlackFixture slack = new SlackFixture();
  private NotificationSettings settings;
  private BotConnections bots;
  private NotificationSchedule schedule;
  private NotificationProblems problems;
  private BlogAnnouncements blog;
  private NotificationQueue queue;
  @TempDir
  Path root;

  @BeforeEach
  void prepare() throws Exception {
    discord = new DiscordFixture();
    restart();
    settings.save("", NEWS, Optional.empty(), ACCESS, false);
  }

  private void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    settings = NotificationFixture.settings(runtime, yaml, discord.provider(), slack.provider());
    bots = NotificationFixture.bots(runtime, yaml);
    final DeliveryRepository deliveries = new DeliveryRepository(runtime, yaml);
    problems = new NotificationProblems(deliveries, settings);
    queue = new NotificationQueue(settings, deliveries);
    blog = new BlogAnnouncements(queue);
    final NotificationEvents events = new NotificationEvents(blog, mock(ReportOutbox.class),
        problems);
    final NotificationDelivery delivery = new NotificationDelivery(settings, deliveries,
        (url, revision) -> true, new DeliveryAttempt(deliveries));
    schedule = new NotificationSchedule(new RestartAdmission(), mock(BoardBaseService.class),
        events, deliveries, delivery, problems);
  }

  private void publish(int revision, Status before, Status after) throws IOException {
    blog.accept(new ReportPublished(before == null ? Type.PUBLISHED : Type.REPUBLISHED,
        "team", TICKET, URL, revision, 1, after, OffsetDateTime.now(), "Article title",
        "Public excerpt", Optional.empty(), Optional.ofNullable(before), 1, Optional.empty()));
  }

  @Test
  void visualAnnouncementThenOnlyTheBodyRetriesAndFurtherUpdatesKeepTheRoot() throws IOException {
    final String video = "https://www.youtube.com/watch?v=first_video";
    final BlogPost content = new BlogPost("team", "First paragraph\n\nSecond paragraph",
        Optional.of(URI.create(video)), TICKET + "-1-", 4, "digest");
    final ReportPublished post = new ReportPublished(Type.PUBLISHED, "team", TICKET, URL, 1,
        1, Status.TESTING, OffsetDateTime.now(), "Article title", "What changed",
        Optional.empty(), Optional.empty(), 0, Optional.of(content));
    blog.accept(post);
    publish(2, Status.TESTING, Status.APPROVED);
    discord.reply(200, "{\"id\":\"101\"}");
    discord.reply(503, "{}");
    discord.reply(200, "{\"id\":\"102\"}");
    discord.reply(200, "{\"id\":\"103\"}");
    schedule.dispatch(0);
    restart();
    blog.accept(post);
    schedule.dispatch(1);
    restart();
    schedule.dispatch(5001);
    restart();
    schedule.dispatch(5002);
    assertThat(discord.requests()).hasSize(4);
    final JsonNode lead = discord.body(0);
    assertThat(lead.path("content").asText()).isEqualTo("What changed");
    assertThat(lead.at("/embeds/0/title").asText()).isEqualTo("Article title");
    assertThat(lead.at("/embeds/0/url").asText()).isEqualTo(video);
    assertThat(lead.at("/embeds/3/image/url").asText())
        .isEqualTo(URL.resolve(TICKET + "-1-3.png").toString());
    assertThat(lead.toString()).doesNotContain("Second paragraph", URL.toString());
    final JsonNode reply = discord.body(1);
    assertThat(reply.at("/message_reference/message_id").asText()).isEqualTo("101");
    assertThat(reply.at("/embeds/0/description").asText()).isEqualTo(content.body());
    assertThat(reply.at("/embeds/0/url").asText()).isEqualTo(URL.toString());
    assertThat(reply.toString()).doesNotContain(video, ".png");
    assertThat(reply.path("nonce")).isNotEqualTo(lead.path("nonce"));
    assertThat(discord.body(2)).isEqualTo(reply);
    assertThat(discord.body(3).at("/message_reference/message_id").asText()).isEqualTo("101");
  }

  @Test
  void linkedBoardOverridesUseTheRotatedTokenForDisabledTestsAfterRestart() throws Exception {
    bots.save("team", Optional.empty(), Optional.empty(), "Discord", "Releases", "first-token");
    final BotConnections.View bot = bots.list("team").getFirst();
    final View inherited = settings.list("team").getFirst();
    final Destination local = NEWS.toBuilder().enabled(false).build();
    settings.save("team", local, Optional.of(inherited.revision()), new Access("", ""), false,
        Optional.of(bot.id()));
    final View override = settings.list("team").getFirst();
    queue.test("team", local.id(), override.revision());
    discord.reply(401, "{}");
    schedule.dispatch(0);
    assertThat(problems.testStatus("team", override)).contains("Replace the bot token");

    bots.save("team", Optional.of(bot.id()), Optional.of(bot.revision()), "Discord",
        bot.name(), "second-token");
    restart();
    final View updated = settings.list("team").getFirst();
    assertThat(updated.route()).isEqualTo(override.route());
    assertThat(updated.destination()).isEqualTo(local);
    assertThat(problems.testStatus("team", updated)).isEmpty();
    discord.reply(200, "{\"id\":\"104\"}");
    schedule.dispatch(1);
    assertThat(discord.requests()).hasSize(2);
    assertThat(discord.requests().getLast().headers().firstValue("Authorization"))
        .contains("Bot second-token");
    assertThat(problems.testStatus("team", updated)).isEqualTo("Test delivered");
    assertThat(settings.target("other", local.id()).orElseThrow().access()).isEqualTo(ACCESS);
    settings.remove("team", local.id(), updated.revision());
    assertThat(settings.list("team")).containsExactly(inherited);
  }

  @Test
  void repliesToOriginalUntilConfirmedMissingThenKeepsReplacementAcrossRestarts()
      throws IOException {
    discord.reply(200, "{\"id\":\"101\"}");
    discord.reply(200, "{\"id\":\"102\"}");
    discord.reply(400, """
        {"code":50035,"errors":{"message_reference":{"_errors":[
          {"code":"MESSAGE_REFERENCE_UNKNOWN_MESSAGE"}]}}}
        """);
    discord.reply(200, "{\"id\":\"103\"}");
    discord.reply(200, "{\"id\":\"104\"}");
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    restart();
    publish(2, Status.TESTING, Status.REJECTED);
    schedule.dispatch(1);
    publish(3, Status.REJECTED, Status.APPROVED);
    schedule.dispatch(2);
    restart();
    publish(4, Status.APPROVED, Status.WITHDRAWN);
    schedule.dispatch(3);

    assertThat(discord.requests()).hasSize(5).allSatisfy(request ->
        assertThat(request.method()).isEqualTo("POST"));
    assertThat(discord.body(0).has("message_reference")).isFalse();
    assertThat(discord.body(1).at("/message_reference/message_id").asText()).isEqualTo("101");
    assertThat(discord.body(2).at("/message_reference/message_id").asText()).isEqualTo("101");
    assertThat(discord.body(3).has("message_reference")).isFalse();
    assertThat(discord.body(3).get("nonce")).isNotEqualTo(discord.body(2).get("nonce"));
    assertThat(discord.body(4).at("/message_reference/message_id").asText()).isEqualTo("103");
    for (int index = 0; index < 5; index++) {
      final JsonNode embed = discord.body(index).at("/embeds/0");
      assertThat(embed.get("url").asText()).isEqualTo(URL.toString());
      assertThat(embed.get("title").asText()).isEqualTo("Article title");
      assertThat(embed.get("description").asText()).isEqualTo("Public excerpt");
    }
  }

  @Test
  void missingReplyPermissionKeepsTheOriginalAcrossRecovery() throws IOException {
    discord.reply(200, "{\"id\":\"101\"}");
    discord.reply(400, "{\"code\":160002,\"message\":\"private-token\"}");
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    publish(2, Status.TESTING, Status.REJECTED);
    schedule.dispatch(1);
    restart();
    assertThat(discord.requests()).hasSize(2);
    assertThat(problems.list("team")).singleElement().satisfies(issue ->
        assertThat(issue.name()).contains("News", "Read Message History")
            .doesNotContain(ACCESS.credential()));

    final View saved = settings.list("").getFirst();
    settings.save("", NEWS, Optional.of(saved.revision()), new Access("", ""), false);
    discord.reply(200, "{\"id\":\"102\"}");
    schedule.dispatch(2);
    assertThat(discord.requests()).hasSize(3);
    assertThat(discord.body(2)).isEqualTo(discord.body(1));
    assertThat(discord.body(2).at("/message_reference/message_id").asText()).isEqualTo("101");
    assertThat(problems.list("team")).isEmpty();
  }

  @Test
  void privateAlertOnlyReachesSubscribedChannel() throws IOException {
    final Destination ops = new Destination(UUID.randomUUID(), "Ops", "Discord", true,
        new Subscriptions(false, false, false, false, false, true));
    settings.save("team", ops, Optional.empty(), new Access("12345", "ops-token"), false);
    discord.reply(200, "{\"id\":\"101\"}");
    new OperationalAlerts(settings, queue, problems)
        .failed(new HookFailed("team", "Team board", TICKET, TicketHook.BEGIN_DESIGN, 1));
    schedule.dispatch(0);
    assertThat(discord.requests()).singleElement().satisfies(request ->
        assertThat(request.uri().getPath()).endsWith("/channels/12345/messages"));
    assertThat(discord.body(0).toString()).contains("Team board · " + TICKET,
        "Stage hook failed · Begin design", "Open Problems for details.")
        .doesNotContain("ops-token", "message_reference");
    discord.reply(200, "{\"id\":\"102\"}");
    publish(1, null, Status.TESTING);
    schedule.dispatch(1);
    assertThat(discord.requests()).hasSize(2);
    assertThat(discord.requests().getLast().uri().getPath()).contains(ACCESS.address());
  }

  @Test
  void separatesSlackAlertsFromDiscordPublicationsAcrossRestart() throws IOException {
    final Destination ops = new Destination(UUID.randomUUID(), "Ops", "Slack", true,
        Subscriptions.builder().hookFailure(true).build());
    settings.save("team", ops, Optional.empty(), new Access("GOPS", SlackFixture.TOKEN), false);
    restart();
    slack.post().andExpect(jsonPath("$.channel").value("GOPS"))
        .andExpect(jsonPath("$.thread_ts").doesNotExist())
        .andRespond(withSuccess("""
            {"ok":true,"channel":"GOPS","ts":"1.000"}
            """, MediaType.APPLICATION_JSON));
    new OperationalAlerts(settings, queue, problems)
        .failed(new HookFailed("team", "Team board", TICKET, TicketHook.BEGIN_DESIGN, 1));
    schedule.dispatch(0);
    slack.verify();
    assertThat(discord.requests()).isEmpty();

    discord.reply(200, "{\"id\":\"101\"}");
    publish(1, null, Status.TESTING);
    schedule.dispatch(1);
    slack.verify();
    assertThat(discord.requests()).hasSize(1);
    assertThat(discord.body(0).at("/embeds/0/url").asText()).isEqualTo(URL.toString());
  }

  @Test
  void rateLimitSurvivesRestartAndTemporaryFailureKeepsSharedBackoff() throws IOException {
    discord.reply(429, "{\"retry_after\":1000.25}");
    discord.reply(503, "service unavailable");
    discord.reply(200, "{\"id\":\"101\"}");
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    restart();
    schedule.dispatch(1000249);
    assertThat(discord.requests()).hasSize(1);
    schedule.dispatch(1000250);
    schedule.dispatch(1010249);
    assertThat(discord.requests()).hasSize(2);
    schedule.dispatch(1010250);
    assertThat(discord.requests()).hasSize(3);
    assertThat(discord.body(2)).isEqualTo(discord.body(0));
    assertThat(problems.list("team")).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({"401,bot token", "403,permissions", "404,channel ID"})
  void testsAndProblemsShowOnlySafeRemediesUntilSettingsCorrected(int status, String remedy)
      throws IOException {
    final View saved = settings.list("").getFirst();
    queue.test("", NEWS.id(), saved.revision());
    discord.reply(status, "{\"message\":\"leaked response private-token\"}");
    schedule.dispatch(0);
    restart();
    assertThat(problems.testStatus("", saved)).contains(remedy);
    assertThat(problems.list("team")).singleElement().satisfies(issue ->
        assertThat(issue.name()).contains("News", remedy).doesNotContain("private-token"));
    try (final Stream<Path> records = Files.list(root.resolve("notifications/deliveries"))) {
      for (final Path path : records.toList()) {
        assertThat(Files.readString(path)).doesNotContain("leaked response", ACCESS.credential(),
            ACCESS.address());
      }
    }
    settings.save("", NEWS, Optional.of(saved.revision()), new Access("", "updated-token"), false);
    final View updated = settings.list("").getFirst();
    assertThat(problems.testStatus("", updated)).isEmpty();
    discord.reply(200, "{\"id\":\"101\"}");
    schedule.dispatch(1);
    assertThat(problems.testStatus("", updated)).isEqualTo("Test delivered");
    assertThat(problems.list("team")).isEmpty();
  }

  @Test
  void ambiguousReplyBlocksOnlyThatConversationWithoutStandaloneResend() throws IOException {
    discord.reply(200, "{\"id\":\"101\"}");
    discord.reply(200, "{}");
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    publish(2, Status.TESTING, Status.REJECTED);
    schedule.dispatch(1);
    restart();
    publish(3, Status.REJECTED, Status.APPROVED);
    schedule.dispatch(6000);
    assertThat(discord.requests()).hasSize(2);
    assertThat(problems.list("team").toString()).contains("uncertain");
  }
}
