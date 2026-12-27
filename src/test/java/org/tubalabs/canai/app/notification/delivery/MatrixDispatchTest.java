package org.tubalabs.canai.app.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.MatrixFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionInput;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.trixnity.RoomServer;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
@EnabledOnOs({OS.WINDOWS, OS.LINUX})
@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64|x64|x86-64")
class MatrixDispatchTest {
  private static final String ROOM = "!news:test";
  private static final String SERVER = "https://chat.test/proxy/chat";
  private static final String LINK = "https://canai.example/team/private_ticket";
  private static final TicketId TICKET = new TicketId("CA-261220-ABC234");
  private static final BlogPost POST = new BlogPost("team", "First paragraph\n\nSecond paragraph",
      Optional.empty(), TICKET + "-1-", 0, "digest");
  private final Destination news = new Destination(UUID.randomUUID(), "News", "Matrix", true,
      Destination.Subscriptions.builder().publication(true).approval(true).needsInput(true).build());
  private final RoomServer server = new RoomServer();
  private final JsonMapper json = JsonMapper.builder().build();
  @TempDir
  Path root;
  private NotificationSettings settings;
  private DeliveryRepository deliveries;
  private NotificationDelivery delivery;
  private NotificationQueue queue;

  private void inherit(boolean encrypted, boolean trustAllDevices) throws IOException {
    if (!encrypted) {
      server.setEncryption("");
    }
    final String trust = trustAllDevices ? "" : "@reader:test PHONE "
        + server.getPhone().getFingerprint();
    MatrixSessionFixture.manual(runtime(), new MatrixSessionInput("Sender", SERVER, "@bot:test",
        "BOT", "fixture-token", trust, false, ROOM, false));
    restart();
    settings.save("", news, Optional.empty(),
        MatrixAddress.input(SERVER, "@bot:test", "BOT", ROOM).toBuilder()
            .trustAllDevices(trustAllDevices).build(), false);
  }

  private CanaiRuntimeDirectory runtime() {
    return new CanaiRuntimeDirectory("", root.toString());
  }

  private void restart() {
    final CanaiRuntimeDirectory runtime = runtime();
    final MatrixSessions sessions = MatrixSessionFixture.sessions(runtime);
    final NotificationProvider provider =
        new MatrixFixture().provider(runtime, sessions, server.rooms());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    settings = NotificationFixture.settings(runtime, yaml, provider, sessions);
    deliveries = new DeliveryRepository(runtime, yaml);
    delivery = new NotificationDelivery(settings, deliveries, (url, revision) -> true,
        new DeliveryAttempt(deliveries, mock(BoardHookSettings.class)));
    queue = new NotificationQueue(settings, deliveries, ignored -> {});
  }

  @AfterEach
  void close() {
    server.close();
  }

  private DeliveryDbo publication(int revision) throws IOException {
    return publication(revision, Optional.empty());
  }

  private DeliveryDbo publication(int revision, Optional<BlogPost> report) throws IOException {
    final Notification post = new Notification(revision == 1 ? Event.PUBLICATION : Event.APPROVAL,
        "Public article", revision == 1 ? "Published" : "Approved",
        report.isPresent() ? "First paragraph" : "Excerpt",
        Optional.of(URI.create("https://example.org/post")), Optional.empty(), report, false);
    queue.publish("team", "article", Optional.of(TICKET), revision, List.of(post));
    return pending();
  }

  private DeliveryDbo pending() throws IOException {
    final List<DeliveryDbo> rows = List.copyOf(deliveries.pending());
    assertThat(rows).hasSize(1);
    return rows.getFirst();
  }

  @Test
  void fullAnnouncementSurvivesLostReceiptAndBecomesTheUpdateParent() throws IOException {
    inherit(false, false);
    final DeliveryDbo first = publication(1, Optional.of(POST));
    server.setLoseReply(true);
    delivery.advance(first, 0);
    restart();
    delivery.advance(pending(), 6000);
    restart();
    queue.publish("team", "article", Optional.of(TICKET), 1, List.of(first.message()));
    assertThat(deliveries.pending()).isEmpty();
    assertThat(deliveries.read(first.id()).remoteId()).contains("$event1");
    assertThat(server.getPosts()).hasSize(1);
    final JsonNode event = json.readTree(server.getPosts().getFirst());
    assertThat(event.has("m.relates_to")).isFalse();
    assertThat(event.path("body").asText()).contains("Public article · Published", POST.body(),
        "https://example.org/post").containsOnlyOnce("First paragraph");

    delivery.advance(publication(2, Optional.of(POST)), 6001);
    assertThat(server.getPosts()).hasSize(2);
    assertThat(server.getPosts().getLast()).contains("Approved", "m.in_reply_to", "$event1")
        .doesNotContain("Second paragraph");
    restart();
    delivery.advance(pending(), 6002);
    assertThat(deliveries.pending()).isEmpty();
    assertThat(server.getPosts().getLast())
        .contains("Second paragraph", "https://example.org/post", "m.in_reply_to", "$event2")
        .doesNotContain("Approved");
    assertThat(deliveries.parent(first.conversation())).contains("$event1");
  }

  @Test
  void interruptedLegacyAnnouncementStillGetsItsReportAfterUpgrade() throws IOException {
    inherit(false, false);
    final DeliveryDbo first = publication(1, Optional.of(POST));
    deliveries.save(first.toBuilder().state(DeliveryDbo.State.SENDING).build());
    restart();
    delivery.advance(pending(), 0);
    assertThat(server.getPosts().getFirst()).contains("First paragraph")
        .doesNotContain("Second paragraph");
    restart();
    delivery.advance(pending(), 1);
    assertThat(deliveries.pending()).isEmpty();
    assertThat(server.getPosts()).hasSize(2);
    assertThat(server.getPosts().getLast())
        .contains("Second paragraph", "m.in_reply_to", "$event1");
  }

  @Test
  void disabledDestinationCanTestEncryptedRoomWhileWorkerDelaysRestart() throws Exception {
    inherit(true, false);
    final RestartAdmission admission = new RestartAdmission();
    final FutureTask<Void> preparing = new FutureTask<>(() -> {
      admission.prepare();
      return null;
    });
    final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    try (context; final Permit worker = admission.worker().orElseThrow()) {
      final NotificationProvider provider = new MatrixFixture().provider(runtime(),
          MatrixSessionFixture.sessions(runtime()), server.rooms());
      final DeliveryFixture fixture = new DeliveryFixture(context, runtime(),
          mock(BoardBaseService.class), admission, Clock.systemUTC(), provider);
      context.refresh();
      final UUID revision = settings.list("").getFirst().revision();
      settings.save("", news.toBuilder().enabled(false)
          .events(Destination.Subscriptions.builder().build()).build(), Optional.of(revision),
          new NotificationProvider.Access("", ""), false);
      final NotificationSettings.View view = fixture.settings.list("team").getFirst();
      Thread.startVirtualThread(preparing);
      await().until(() -> admission.status().phase() == Phase.TICKETS);
      fixture.queue.test("team", news.id(), view.revision());
      assertThat(fixture.problems.testStatus("team", view)).isEqualTo("Test queued");
      fixture.runJobs();
      assertThat(fixture.problems.testStatus("team", view))
          .isEqualTo(DeliveryFeedback.ENCRYPTED.getMessage());
      assertThat(server.getAccepted()).hasSize(1);
      assertThat(server.getAccepted().keySet().iterator().next())
          .startsWith("rooms/" + ROOM + "/send/m.room.encrypted/");
      final String wire = server.getPosts().getFirst();
      assertThat(wire).doesNotContain("Canai test notification");
      assertThat(server.getPhone().decrypt(server.getShares().getFirst(), wire))
          .contains("Canai test notification");
      assertThat(preparing.isDone()).isFalse();
    }
    preparing.get(2, TimeUnit.SECONDS);
  }

  @ParameterizedTest
  @CsvSource({"true, false", "true, true", "false, false"})
  void inheritedManualRouteUsesOneQueueAndRecoversLostReply(boolean encrypted,
      boolean trustAllDevices) throws IOException {
    inherit(encrypted, trustAllDevices);
    final NotificationSettings.View view = settings.list("team").getFirst();
    queue.test("team", news.id(), view.revision());
    delivery.advance(pending(), 0);
    assertThat(deliveries.test("team", news.id()).orElseThrow().feedback())
        .contains(encrypted ? DeliveryFeedback.ENCRYPTED : DeliveryFeedback.PLAIN);
    queue.standalone("team", view, "alert", new Notification(Event.NEEDS_INPUT, "Private alert",
        "Needs input", LINK, Optional.empty(), Optional.empty()));
    delivery.advance(pending(), 0);
    delivery.advance(publication(1), 0);
    final DeliveryDbo update = publication(2);
    server.setLoseReply(true);
    delivery.advance(update, 0);
    assertThat(pending().feedback()).contains(DeliveryFeedback.NETWORK);
    assertThat(pending().parent()).contains("$event3");
    server.intercept("/event/", 404, "{\"errcode\":\"M_NOT_FOUND\"}");
    restart();
    delivery.advance(pending(), 6000);
    assertThat(deliveries.pending()).isEmpty();
    final String type = encrypted ? "m.room.encrypted" : "m.room.message";
    final String endpoint = "rooms/" + ROOM + "/send/" + type + "/" + update.id();
    assertThat(server.getCalls()).filteredOn(call -> call.endsWith(endpoint)).hasSize(2);
    assertThat(server.getCalls()).filteredOn(call -> call.contains("/event/")).hasSize(1);
    assertThat(server.getAccepted()).hasSize(4).containsEntry(endpoint, "$event4");
    assertThat(server.getAccepted().keySet()).allMatch(key -> key.startsWith("rooms/" + ROOM + "/"));
    verifyContent(encrypted);
  }

  private void verifyContent(boolean encrypted) throws IOException {
    final List<String> expected = List.of("Canai test notification", LINK, "Published", "Approved");
    for (int i = 0; i < expected.size(); i++) {
      final String wire = server.getPosts().get(i);
      final JsonNode payload = json.readTree(wire);
      final JsonNode content;
      if (encrypted) {
        assertThat(wire).doesNotContain(expected.get(i), "Excerpt", "example.org", "\"body\"");
        final String plain = server.getPhone().decrypt(server.getShares().get(i), wire);
        assertThat(json.readTree(plain).path("room_id").asText()).isEqualTo(ROOM);
        content = json.readTree(plain).path("content");
      } else {
        content = payload;
      }
      assertThat(content.path("body").asText()).contains(expected.get(i));
      assertThat(content.path("msgtype").asText()).isEqualTo("m.text");
      if (i == 3) {
        assertThat(payload.at("/m.relates_to/m.in_reply_to/event_id").asText()).isEqualTo("$event3");
      } else {
        assertThat(payload.has("m.relates_to") || content.has("m.relates_to")).isFalse();
      }
    }
  }

  @Test
  void refusedParentStaysPendingUntilConfirmedLossAndReplacementSurvivesRestart() throws IOException {
    inherit(false, false);
    delivery.advance(publication(1), 0);
    server.intercept("/event/", 403, "{\"errcode\":\"M_FORBIDDEN\"}");
    delivery.advance(publication(2, Optional.of(POST)), 0);
    assertThat(pending().feedback()).contains(DeliveryFeedback.PARENT);
    assertThat(server.getPosts()).hasSize(1);
    server.intercept("/event/", 404, "{\"errcode\":\"M_NOT_FOUND\"}");
    server.setLoseReply(true);
    delivery.advance(pending(), 900_000);
    final DeliveryDbo replacement = pending();
    assertThat(replacement.replacement()).isTrue();
    assertThat(replacement.submissionKey()).isNotEqualTo(replacement.id());
    restart();
    delivery.advance(pending(), replacement.due());
    server.intercept("", 0, "");
    delivery.advance(publication(3), 0);
    assertThat(deliveries.pending()).isEmpty();
    assertThat(server.getPosts()).hasSize(3);
    assertThat(server.getPosts().get(1)).contains("Second paragraph", "https://example.org/post")
        .doesNotContain("m.relates_to");
    assertThat(server.getPosts().getLast()).contains("m.in_reply_to", "$event2");
  }
}
