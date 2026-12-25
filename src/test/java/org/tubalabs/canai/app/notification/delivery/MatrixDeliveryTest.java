package org.tubalabs.canai.app.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.NotificationEvents;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.MatrixFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionInput;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class MatrixDeliveryTest {
  private static final String ROOM = "!news:private";
  private static final Destination NEWS = new Destination(UUID.randomUUID(), "News", "Matrix",
      true, Destination.Subscriptions.builder().publication(true).approval(true).build());
  private final MatrixFixture fixture = new MatrixFixture();
  @TempDir
  Path root;
  private MatrixSessions sessions;
  private NotificationSettings settings;
  private DeliveryRepository deliveries;
  private NotificationDelivery delivery;

  @BeforeEach
  void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    sessions = MatrixSessionFixture.sessions(runtime);
    settings = NotificationFixture.settings(runtime, yaml, fixture.provider(sessions), sessions);
    deliveries = new DeliveryRepository(runtime, yaml);
    delivery = new NotificationDelivery(settings, deliveries, (url, revision) -> true,
        new DeliveryAttempt(deliveries, mock(BoardHookSettings.class)));
  }

  private UUID create(String device) throws IOException {
    return sessions.create("team", new MatrixSessionInput(device, "https://private",
        "@bot:private", device, "sensitive-token", "", false, "", false));
  }

  private void bind(UUID session, String room) throws IOException {
    settings.save("team", NEWS, settings.target("team", NEWS.id())
        .map(NotificationSettings.Target::revision), new MatrixRoute("team", session, room).access(),
        false);
  }

  private DeliveryDbo queue(int revision) throws IOException {
    enqueue(revision);
    return deliveries.pending().iterator().next();
  }

  private void enqueue(int revision) throws IOException {
    final Notification message = new Notification(revision == 1 ? Event.PUBLICATION : Event.APPROVAL,
        "Story", "Published", "Public", Optional.of(URI.create("https://example.org")),
        Optional.empty());
    new NotificationQueue(settings, deliveries, ignored -> {}).publish("team", "story",
        Optional.of(new TicketId("CA-261220-ABC234")), revision, List.of(message));
  }

  @Test
  void sendsDuringPreparationAndWaitsForMatrixTestReceiptBeforeHandover()
      throws Exception {
    bind(create("BOT"), ROOM);
    final RestartAdmission admission = new RestartAdmission();
    admission.beginPreparation();
    final CountDownLatch release = new CountDownLatch(1);
    final CompletableFuture<DeliveryDbo> publication = new CompletableFuture<>();
    final CompletableFuture<UUID> test = new CompletableFuture<>();
    final NotificationDelivery held = spy(delivery);
    doAnswer(call -> {
      final DeliveryDbo row = call.getArgument(0);
      if (row.message().event() == Event.TEST) {
        test.complete(row.id());
        assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
        return call.callRealMethod();
      }
      call.callRealMethod();
      publication.complete(deliveries.read(row.id()));
      return null;
    }).when(held).advance(any(), anyLong());
    final NotificationSchedule scheduler = new NotificationSchedule(admission,
        mock(BoardBaseService.class), mock(NotificationEvents.class), deliveries, held,
        new NotificationProblems(deliveries, settings));
    enqueue(1);
    new NotificationQueue(settings, deliveries, event -> scheduler.ready()).test("team", NEWS.id(),
        settings.list("team").getFirst().revision());
    final CountDownLatch sealing = new CountDownLatch(1);
    final FutureTask<DeliveryDbo> seal = new FutureTask<>(() -> {
      admission.seal();
      return deliveries.read(test.join());
    });
    try {
      final UUID pending = test.get(5, TimeUnit.SECONDS);
      assertThat(publication.get(5, TimeUnit.SECONDS).remoteId()).contains("$event1");
      assertThat(deliveries.read(pending).remoteId()).isEmpty();
      assertThat(fixture.calls).hasSize(1);
      admission.awaitPrepared();
      admission.request();
      Thread.startVirtualThread(() -> {
        synchronized (admission) {
          sealing.countDown();
          seal.run();
        }
      });
      assertThat(sealing.await(5, TimeUnit.SECONDS)).isTrue();
      // The worker releases this monitor only when waiting for the receipt or after sealing.
      final CompletableFuture<Boolean> sealed = CompletableFuture.supplyAsync(() -> {
        synchronized (admission) {
          return seal.isDone();
        }
      }, Thread::startVirtualThread);
      assertThat(sealed.get(10, TimeUnit.SECONDS)).isFalse();
    } finally {
      release.countDown();
    }
    assertThat(seal.get(5, TimeUnit.SECONDS).remoteId()).contains("$event2");
    restart();
    assertThat(deliveries.pending()).isEmpty();
    assertThat(deliveries.test("team", NEWS.id()).orElseThrow().remoteId()).contains("$event2");
    assertThat(fixture.calls.getLast().body()).contains("Canai test notification");
    enqueue(1);
    assertThat(deliveries.pending()).isEmpty();
    assertThat(fixture.calls).hasSize(2);
  }

  @Test
  void lendsOnlyOneRoomUsingTheOwnersDeviceAndCancelsOldDeliveries() throws IOException {
    final UUID session = sessions.create("owner", new MatrixSessionInput("Sender",
        "https://private", "@bot:private", "DEVICE", "sensitive-token", "", false, "", false));
    final Destination disabled = NEWS.toBuilder().enabled(false).build();
    final Access empty = new Access("", "");
    settings.save("team", disabled, Optional.empty(), empty, true);
    final NotificationSettings.View before = settings.list("team").getFirst();
    final UUID route = before.route();
    final Path grant = NotificationFixture.share(root, "team", NEWS.id(), route, session, ROOM);
    final NotificationSettings.View shared = settings.list("team").getFirst();
    assertThat(shared.sharedMatrixBoard()).contains("owner");
    assertThat(shared.matrixSession()).isEmpty();
    assertThat(shared.hasAccess()).isTrue();
    assertThat(shared.destination().enabled()).isFalse();
    assertThat(shared.revision()).isNotEqualTo(before.revision());
    assertThat(shared.route()).isNotEqualTo(route);
    assertThatIllegalArgumentException().isThrownBy(() ->
        settings.matrixRoute("team", NEWS.id(), shared.revision()));
    assertThatIllegalArgumentException().isThrownBy(() ->
        settings.save("team", NEWS, Optional.of(before.revision()), empty, false));
    final Access otherRoom = new MatrixRoute("owner", session, "!other").access();
    assertThatIllegalArgumentException().isThrownBy(() ->
        settings.save("team", NEWS, Optional.of(shared.revision()), otherRoom, false));
    settings.save("team", NEWS, Optional.of(shared.revision()), new Access("", "", true), false);
    restart();
    final NotificationSettings.Target target = settings.target("team", NEWS.id()).orElseThrow();
    final MatrixRoute expected = new MatrixRoute("owner", session, ROOM);
    assertThat(MatrixRoute.parse(target.access())).contains(expected);
    assertThat(target.route()).isEqualTo(shared.route());
    assertThat(sessions.list("team")).isEmpty();
    delivery.advance(queue(1), 0);
    assertThat(fixture.calls).singleElement().satisfies(call -> {
      assertThat(call.directory()).contains(root.resolve("notifications/matrix/managed/board-owner")
          .resolve(session.toString()));
      assertThat(call.trustAllDevices()).isTrue();
    });
    final DeliveryDbo pending = queue(2);
    NotificationFixture.share(root, "team", NEWS.id(), route, session, "!another:private");
    delivery.advance(pending, 0);
    assertThat(deliveries.pending()).isEmpty();
    final DeliveryDbo revoked = queue(3);
    Files.delete(grant);
    delivery.advance(revoked, 0);
    assertThat(deliveries.pending()).isEmpty();
    assertThat(fixture.calls).hasSize(1);
    assertThat(settings.list("team").getFirst().hasAccess()).isFalse();
  }

  @Test
  void aShareCannotFollowACopiedOrRecreatedDestination() throws IOException {
    final Destination disabled = NEWS.toBuilder().enabled(false).build();
    final Access empty = new Access("", "");
    settings.save("team", disabled, Optional.empty(), empty, true);
    final NotificationSettings.View before = settings.list("team").getFirst();
    final Path file = NotificationFixture.share(root, "team", NEWS.id(), before.route(),
        UUID.randomUUID(), ROOM);
    final String original = Files.readString(file);
    for (final String wrong : List.of(original.replace("team", "elsewhere"),
        original.replace(NEWS.id().toString(), UUID.randomUUID().toString()))) {
      Files.writeString(file, wrong);
      assertThat(settings.list("team").getFirst()).isEqualTo(before);
    }
    settings.remove("team", NEWS.id(), before.revision());
    Files.writeString(file, original);
    settings.save("team", disabled, Optional.empty(), empty, true);
    assertThat(settings.list("team").getFirst().sharedMatrixBoard()).isEmpty();
  }

  @Test
  void policyFollowsDestinationAcrossRestartWithoutChangingRouteOrSession() throws IOException {
    final UUID id = create("BOT");
    final MatrixSessions.View original = sessions.list("team").getFirst();
    bind(id, ROOM);
    final NotificationSettings.View strict = settings.list("team").getFirst();
    final Path config = root.resolve("notifications/destinations/boards/team/")
        .resolve(NEWS.id() + ".yml");
    assertThat(Files.readString(config)).doesNotContain("trustAllDevices");
    assertThat(strict.trustAllDevices()).isFalse();
    delivery.advance(queue(1), 0);
    final DeliveryDbo reply = queue(2);
    settings.save("team", NEWS, Optional.of(strict.revision()), new Access("", "", true), false);
    final Destination other = NEWS.toBuilder().id(UUID.randomUUID()).name("Strict").build();
    settings.save("team", other, Optional.empty(), new MatrixRoute("team", id, ROOM).access(),
        false);
    restart();
    final NotificationSettings.View enabled = settings.list("team").getFirst();
    assertThat(enabled.trustAllDevices()).isTrue();
    assertThat(enabled.route()).isEqualTo(strict.route());
    assertThat(settings.list("team").getLast().trustAllDevices()).isFalse();
    delivery.advance(reply, 0);
    assertThat(fixture.calls).extracting(MatrixFixture.Call::trustAllDevices)
        .containsExactly(false, true);
    assertThat(fixture.calls.getLast().parent()).contains("$event1");
    settings.save("team", NEWS, Optional.of(enabled.revision()), new Access("", ""), false);
    restart();
    assertThat(settings.list("team")).noneMatch(NotificationSettings.View::trustAllDevices);
    assertThat(sessions.list("team")).containsExactly(original);
  }

  @Test
  void rotationKeepsHistoryAndQueuedTransactionButNewRoomsAndDevicesCancel() throws IOException {
    final UUID id = create("BOT");
    bind(id, ROOM);
    delivery.advance(queue(1), 0);
    final DeliveryDbo update = queue(2);
    final UUID revision = sessions.list("team").getFirst().revision();
    assertThatIllegalArgumentException().isThrownBy(() ->
        settings.removeMatrixSession("team", id, revision));
    sessions.update("team", id, revision, new MatrixSessionInput("Renamed", "", "", "",
        "new-token", "", false, "", false));
    restart();
    delivery.advance(deliveries.pending().iterator().next(), 0);
    assertThat(fixture.calls).hasSize(2);
    assertThat(fixture.calls.getLast().transaction()).isEqualTo(update.id());
    assertThat(fixture.calls.getLast().parent()).contains("$event1");
    assertThat(fixture.calls.getLast().directory()).isPresent()
        .isEqualTo(fixture.calls.getFirst().directory());
    assertThat(fixture.calls.getLast().body()).contains("Story", "Public", "https://example.org")
        .doesNotContain("token", "passphrase", "@bot", "https://private", root.toString());
    final DeliveryDbo oldRoom = queue(3);
    bind(id, "!other:private");
    delivery.advance(oldRoom, 0);
    final DeliveryDbo oldDevice = queue(4);
    bind(create("SECOND"), "!other:private");
    delivery.advance(oldDevice, 0);
    assertThat(deliveries.pending()).isEmpty();
    assertThat(fixture.calls).hasSize(2);
    delivery.advance(queue(5), 0);
    assertThat(fixture.calls.getLast().parent()).isEmpty();
    for (final String location : List.of("deliveries", "destinations")) {
      try (final Stream<Path> files = Files.walk(root.resolve("notifications/" + location))) {
        for (final Path file : files.filter(Files::isRegularFile).toList()) {
          assertThat(Files.readString(file)).doesNotContain("sensitive-token", "new-token",
              "passphrase", "@bot", "https://private");
        }
      }
    }
  }

  @Test
  void keepsInheritedManualAccessAndRejectsForeignSessions() throws IOException {
    final Access manual = MatrixAddress.input("https://private", "@bot:private", "MANUAL", ROOM);
    settings.save("", NEWS, Optional.empty(), manual, false);
    delivery.advance(queue(1), 0);
    assertThat(fixture.calls.getFirst().directory()).isEmpty();
    final UUID id = create("BOT");
    final Optional<UUID> revision = Optional.of(settings.list("").getFirst().revision());
    final Access managed = new MatrixRoute("team", id, ROOM).access();
    assertThatIllegalArgumentException().isThrownBy(() ->
        settings.save("", NEWS, revision, managed, false));
    assertThatIllegalArgumentException().isThrownBy(() ->
        settings.save("other", NEWS, revision, managed, false));
    assertThatIllegalArgumentException().isThrownBy(() ->
        settings.save("other", NEWS, revision, new MatrixRoute("other", id, ROOM).access(), false));
    bind(id, ROOM);
    assertThat(settings.target("", NEWS.id()).orElseThrow().access()).isEqualTo(manual);
    assertThat(settings.target("other", NEWS.id()).orElseThrow().access()).isEqualTo(manual);
    assertThat(settings.target("team", NEWS.id()).orElseThrow().access()).isEqualTo(managed);
  }
}
