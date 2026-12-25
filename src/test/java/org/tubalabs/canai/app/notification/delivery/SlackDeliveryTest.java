package org.tubalabs.canai.app.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ResponseCreator;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.State;
import org.tubalabs.canai.app.notification.settings.BotConnections;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.HookFailed;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.slack.SlackFixture;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class SlackDeliveryTest {
  private static final TicketId TICKET = new TicketId("CA-261219-ABC234");
  private static final URI URL = URI.create("https://team.github.io/app/" + TICKET + ".html");
  private static final Subscriptions BLOG = new Subscriptions(true, true, true, true, true, false);
  private final SlackFixture slack = new SlackFixture();
  private final UUID id = UUID.randomUUID();
  private NotificationSettings settings;
  private BotConnections bots;
  private DeliveryRepository deliveries;
  private NotificationProblems problems;
  private NotificationQueue queue;
  private NotificationDelivery delivery;
  @TempDir
  Path root;

  @BeforeEach
  void configure() throws IOException {
    restart();
    settings.save("", new Destination(id, "News", "Slack", true, BLOG), Optional.empty(),
        new Access("CNEWS", SlackFixture.TOKEN), false);
  }

  private void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    settings = NotificationFixture.settings(runtime, yaml, slack.provider());
    bots = NotificationFixture.bots(runtime, yaml);
    deliveries = new DeliveryRepository(runtime, yaml);
    problems = new NotificationProblems(deliveries, settings);
    queue = new NotificationQueue(settings, deliveries, ignored -> {});
    delivery = new NotificationDelivery(settings, deliveries, (url, revision) -> true,
        new DeliveryAttempt(deliveries, mock(BoardHookSettings.class)));
  }

  @AfterEach
  void verify() throws IOException {
    slack.verify();
    try (final Stream<Path> files = Files.list(root.resolve("notifications/deliveries"))) {
      for (final Path file : files.toList()) {
        assertThat(Files.readString(file)).doesNotContain(SlackFixture.TOKEN);
      }
    }
  }

  @Test
  void preparationDeliversAutomaticAlertAndQueuedUpdatesInThreadWithoutPoll() throws Exception {
    final RestartAdmission admission = new RestartAdmission();
    admission.prepare();
    final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    try (context) {
      final DeliveryFixture fixture = new DeliveryFixture(context,
          new CanaiRuntimeDirectory("", root.toString()), mock(BoardBaseService.class),
          admission, Clock.systemUTC(), slack.provider());
      context.refresh();
      final View original = fixture.settings.list("team").getFirst();
      final Destination news = original.destination().toBuilder()
          .events(BLOG.toBuilder().hookFailure(true).build()).build();
      fixture.settings.save("team", news, Optional.of(original.revision()),
          new Access("", ""), false);
      rootPost("1.000100");
      rootPost("2.000200");
      reply("2.000200", sent("3.000300"));
      new OperationalAlerts(fixture.settings, fixture.queue, fixture.problems)
          .failed(new HookFailed("team", "Team", TICKET, TicketHook.BEGIN_DESIGN, 1));
      fixture.runJobs();
      for (final Event event : List.of(Event.PUBLICATION, Event.APPROVAL)) {
        fixture.queue.publish("team", TICKET.value(), Optional.of(TICKET),
            event == Event.PUBLICATION ? 1 : 2, List.of(new Notification(event, "Title",
                event.name(), "Overview", Optional.of(URL), Optional.empty())));
      }
      fixture.runJobs();
      assertThat(fixture.deliveries.pending()).isEmpty();
      final DeliveryHistory history = new DeliveryHistory(fixture.deliveries);
      assertThat(history.history("team", TICKET)).extracting(row -> row.message().event())
          .containsExactlyInAnyOrder(Event.HOOK_FAILURE, Event.PUBLICATION, Event.APPROVAL);
      assertThat(history.history("other", TICKET)).isEmpty();
    }
  }

  @Test
  void visualUpdateAndBodyUseOriginalThreadAndEscapePublicCopy() throws IOException {
    rootPost("1.000100");
    final String video = "https://www.youtube.com/watch?v=first_video";
    slack.post().andExpect(jsonPath("$.thread_ts").value("1.000100"))
        .andExpect(jsonPath("$.blocks[0].text.text").value("Change"))
        .andExpect(jsonPath("$.blocks[1].text.text").value("Title · Approved"))
        .andExpect(jsonPath("$.blocks[2].text.text").value("<" + video + "|Watch on YouTube>"))
        .andExpect(jsonPath("$.blocks[3].image_url")
            .value(URL.resolve(TICKET + "-1-0.png").toString()))
        .andExpect(jsonPath("$.blocks[4].image_url")
            .value(URL.resolve(TICKET + "-1-1.png").toString()))
        .andRespond(sent("2.000200"));
    slack.post().andExpect(jsonPath("$.thread_ts").value("1.000100"))
        .andExpect(jsonPath("$.blocks[0].text.text").value("One\n\nTwo &lt;!here&gt;"))
        .andExpect(jsonPath("$.blocks[1].text.text").value("<" + URL + "|Read the article>"))
        .andExpect(jsonPath("$.blocks[2]").doesNotExist()).andRespond(sent("3.000300"));
    post(1, Event.PUBLICATION);
    final BlogPost post = new BlogPost("team", "One\n\nTwo <!here>", Optional.of(URI.create(video)),
        TICKET + "-1-", 2, "digest");
    queue.publish("team", TICKET.value(), Optional.of(TICKET), 2, List.of(new Notification(
        Event.APPROVAL, "Title", "Approved", "Change", Optional.of(URL), Optional.empty(),
        Optional.of(post), false)));
    advance(1);
    restart();
    advance(2);
    assertThat(deliveries.pending()).isEmpty();
    restart();
    final DeliveryHistory history = new DeliveryHistory(deliveries);
    assertThat(history.history("team", TICKET)).hasSize(2)
        .filteredOn(row -> row.revision() == 2).singleElement().satisfies(row -> {
          assertThat(row.channel()).isEqualTo("Slack · News");
          assertThat(row.state()).isEqualTo("Delivered");
          assertThat(row.leadId()).contains("CNEWS:2.000200");
          assertThat(row.remoteId()).contains("CNEWS:3.000300");
        });
  }

  @Test
  void restartsPreserveOriginalAndReplacementRootsAcrossReplies() throws IOException {
    rootPost("1.000100");
    reply("1.000100", sent("2.000200"));
    reply("1.000100", error("thread_not_found"));
    rootPost("3.003000");
    reply("3.003000", sent("4.001000"));

    post(1, Event.PUBLICATION);
    post(2, Event.REJECTION);
    post(3, Event.RESUBMISSION);
    post(4, Event.APPROVAL);
    assertThat(deliveries.pending()).isEmpty();
  }

  @Test
  void rateLimitSurvivesRestartAndTemporaryOutageRetriesInThread() throws IOException {
    rootPost("1.000100");
    reply("1.000100", withStatus(HttpStatus.TOO_MANY_REQUESTS)
        .header(HttpHeaders.RETRY_AFTER, "1200"));
    reply("1.000100", error("service_unavailable"));
    reply("1.000100", sent("2.000200"));

    post(1, Event.PUBLICATION);
    post(2, Event.REJECTION);
    restart();
    advance(1_199_999);
    assertThat(pending().attempts()).isOne();
    advance(1_200_000);
    assertThat(pending().state()).isEqualTo(State.RETRY);
    advance(1_210_000);
    assertThat(deliveries.pending()).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({"token_revoked,Credential", "missing_scope,Permission", "channel_not_found,Channel"})
  void accessProblemsAreActionableWithoutDuplicatingMessages(String error, String reason)
      throws IOException {
    rootPost("1.000100");
    reply("1.000100", error(error));
    reply("1.000100", sent("2.000200"));

    post(1, Event.PUBLICATION);
    post(2, Event.REJECTION);
    restart();
    assertThat(problems.list("team")).singleElement().satisfies(problem ->
        assertThat(problem.name()).contains("News", reason)
            .doesNotContain("CNEWS", SlackFixture.TOKEN));
    assertThat(pending().state()).isEqualTo(State.UNAVAILABLE);
    final View saved = settings.list("").getFirst();
    settings.save("", saved.destination(), Optional.of(saved.revision()),
        new Access("", ""), false);
    advance(1);
    assertThat(problems.list("team")).isEmpty();
    assertThat(deliveries.pending()).isEmpty();
  }

  @Test
  void disabledBoardChannelTestsUseTheSharedTokenAndKeepTheirStatusAfterRestart()
      throws IOException {
    bots.save("team", Optional.empty(), Optional.empty(), "Slack", "Releases", SlackFixture.TOKEN);
    final UUID bot = bots.list("team").getFirst().id();
    final Destination saved = new Destination(UUID.randomUUID(), "Alerts", "Slack", false, BLOG);
    settings.save("team", saved, Optional.empty(), new Access("CNEWS", ""), false,
        Optional.of(bot));
    restart();
    slack.post().andExpect(jsonPath("$.channel").value("CNEWS")).andRespond(sent("1.0001"));
    queue.test("team", saved.id(), settings.target("team", saved.id()).orElseThrow().revision());
    advance(0);
    restart();
    assertThat(problems.testStatus("team", saved.id())).isEqualTo("Test delivered");
  }

  @Test
  void disabledDestinationShowsCorrectiveTestResultForSavedAccess() throws IOException {
    final View saved = settings.list("").getFirst();
    settings.save("team", saved.destination().toBuilder().enabled(false).build(),
        Optional.of(saved.revision()), new Access("", ""), false);
    final View local = settings.list("team").getFirst();
    slack.post().andExpect(jsonPath("$.channel").value("CNEWS"))
        .andRespond(error("token_revoked"));
    queue.test("team", id, local.revision());
    advance(0);
    restart();
    assertThat(problems.testStatus("team", local)).contains("Update the saved token")
        .doesNotContain("CNEWS", SlackFixture.TOKEN);
    assertThat(problems.testStatus("", saved)).isEmpty();
  }

  @Test
  void uncertainReplyDoesNotRestartTheThreadOrReplay() throws IOException {
    rootPost("1.000100");
    reply("1.000100", error("internal_error"));
    post(1, Event.PUBLICATION);
    post(2, Event.APPROVAL);
    restart();
    advance(5000);
    assertThat(pending().state()).isEqualTo(State.UNKNOWN);
    assertThat(pending().parent()).contains("CNEWS:1.000100");
    assertThat(problems.list("team").toString()).contains("uncertain")
        .doesNotContain(SlackFixture.TOKEN);
  }

  @Test
  void hookAlertsAndTestsAreStandaloneAndOnlySubscribedDestinationsReceiveAlerts()
      throws IOException {
    final UUID operations = UUID.randomUUID();
    final Subscriptions alerts = new Subscriptions(false, false, false, false, false, true);
    settings.save("team", new Destination(operations, "Operations", "Slack", true, alerts),
        Optional.empty(), new Access("GOPS", SlackFixture.TOKEN), false);
    slack.post().andExpect(jsonPath("$.channel").value("GOPS"))
        .andExpect(jsonPath("$.thread_ts").doesNotExist())
        .andExpect(jsonPath("$.text").value("Team board · " + TICKET
            + " · Stage hook failed · Begin design\nOpen Problems for details."))
        .andRespond(withSuccess("""
            {"ok":true,"channel":"GOPS","ts":"2.000"}
            """, MediaType.APPLICATION_JSON));
    slack.post().andExpect(jsonPath("$.channel").value("CNEWS"))
        .andExpect(jsonPath("$.thread_ts").doesNotExist()).andRespond(sent("3.000"));

    new OperationalAlerts(settings, queue, problems)
        .failed(new HookFailed("team", "Team board", TICKET, TicketHook.BEGIN_DESIGN, 1));
    advance(0);
    queue.test("team", id, settings.target("team", id).orElseThrow().revision());
    advance(0);
    assertThat(problems.testStatus("team", id)).isEqualTo("Test delivered");
    assertThat(deliveries.pending()).isEmpty();
  }

  private void post(int revision, Event event) throws IOException {
    restart();
    queue.publish("team", TICKET.value(), Optional.of(TICKET), revision, List.of(new Notification(
        event, "Public title", event.name(), "Excerpt", Optional.of(URL), Optional.empty())));
    advance(0);
  }

  private DeliveryDbo pending() throws IOException {
    assertThat(deliveries.pending()).hasSize(1);
    return deliveries.pending().iterator().next();
  }

  private void advance(long now) throws IOException {
    delivery.advance(pending(), now);
  }

  private void rootPost(String ts) {
    slack.post().andExpect(jsonPath("$.channel").value("CNEWS"))
        .andExpect(jsonPath("$.thread_ts").doesNotExist()).andRespond(sent(ts));
  }

  private void reply(String parent, ResponseCreator response) {
    slack.post().andExpect(jsonPath("$.channel").value("CNEWS"))
        .andExpect(jsonPath("$.thread_ts").value(parent)).andRespond(response);
  }

  private static ResponseCreator sent(String ts) {
    return withSuccess("""
        {"ok":true,"channel":"CNEWS","ts":"%s"}
        """.formatted(ts), MediaType.APPLICATION_JSON);
  }

  private static ResponseCreator error(String code) {
    return withSuccess("""
        {"ok":false,"error":"%s","detail":"%s"}
        """.formatted(code, SlackFixture.TOKEN), MediaType.APPLICATION_JSON);
  }
}
