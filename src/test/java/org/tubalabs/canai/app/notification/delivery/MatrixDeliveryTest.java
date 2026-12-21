package org.tubalabs.canai.app.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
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
        new DeliveryAttempt(deliveries));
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
    final Notification message = new Notification(revision == 1 ? Event.PUBLICATION : Event.APPROVAL,
        "Story", "Published", "Public", Optional.of(URI.create("https://example.org")),
        Optional.empty());
    new NotificationQueue(settings, deliveries, ignored -> {}).publish("team", "story",
        Optional.of(new TicketId("CA-261220-ABC234")), revision, List.of(message));
    return deliveries.pending().iterator().next();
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
