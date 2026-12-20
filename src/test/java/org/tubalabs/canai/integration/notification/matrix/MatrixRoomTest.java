package org.tubalabs.canai.integration.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceStorage;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixReview;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionInput;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixTrust;
import org.tubalabs.canai.integration.notification.matrix.trixnity.RecipientDevice;
import org.tubalabs.canai.integration.notification.matrix.trixnity.RoomServer;

@Tag("automated-integration")
@EnabledOnOs({OS.WINDOWS, OS.LINUX})
@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64|x64|x86-64")
class MatrixRoomTest {
  private static final String READER = "@reader:test";
  private static final String ROOM = "!news:test";
  private final RoomServer server = new RoomServer();
  private final RecipientDevice phone = server.getPhone();
  private final RecipientDevice tablet = server.getTablet();
  @TempDir
  Path root;
  private MatrixSessions sessions;
  private MatrixTransport transport;
  private MatrixRoute route;

  @BeforeEach
  void create() throws IOException {
    restart();
    final MatrixSessionInput input = new MatrixSessionInput("News", "https://chat.test/proxy/chat",
        "@bot:test", "BOT", "fixture-token", "", false, ROOM, false);
    route = new MatrixRoute("team", sessions.create("team", input), ROOM);
  }

  private void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    sessions = MatrixSessionFixture.sessions(runtime);
    transport = new MatrixTransport(new MatrixDeviceStorage(runtime, JsonMapper.builder().build()),
        server.rooms(), mock(MatrixProcess.class));
  }

  @AfterEach
  void close() {
    server.close();
  }

  @Test
  void onlyVerifiedRecipientsReceiveFreshDecryptableSessionsAcrossRestart() throws IOException {
    final MatrixReview first = refresh();
    assertThat(first.identity()).hasSize(43);
    assertThat(first.blockers()).containsExactly(READER + " · PHONE · Unverified");
    assertThat(server.getShares()).isEmpty();
    assertThat(server.getPosts()).isEmpty();
    assertThat(server.getCalls()).noneMatch(path -> path.contains("claim"));
    send(DeliveryFeedback.TRUST);
    decide(phone, true);
    assertThat(refresh().ready()).isTrue();
    send(DeliveryFeedback.ENCRYPTED);
    decrypt(0);
    restart();
    assertThat(refresh().identity()).isEqualTo(first.identity());
    send(DeliveryFeedback.ENCRYPTED);
    decrypt(1);
    assertThat(server.getCalls()).noneMatch(path -> path.contains("sync") || path.endsWith("/versions")
        || path.endsWith("/capabilities")
        || path.contains("messages") || path.contains("timeline") || path.contains("/join"));
    assertThat(server.getCalls()).filteredOn(path -> path.endsWith("keys/claim")).hasSize(1);
    assertThat(server.getPosts()).allMatch(body -> !body.contains("Private notification"));
    final JsonMapper json = JsonMapper.builder().build();
    assertThat(json.readTree(server.getPosts().getFirst()).get("session_id"))
        .isNotEqualTo(json.readTree(server.getPosts().getLast()).get("session_id"));
    decide(phone, false);
    send(DeliveryFeedback.TRUST);
    assertThat(server.getShares()).hasSize(2);
    assertThat(server.getPosts()).hasSize(2);
  }

  @Test
  void changedInvalidAndMissingKeysNeverInheritTrust() throws IOException {
    refresh();
    decide(phone, true);
    server.setKeys("\"PHONE\":" + server.getReplacement().getKeys());
    send(DeliveryFeedback.TRUST);
    assertThat(refresh().blockers()).containsExactly(READER + " · PHONE · Changed");
    assertThatIllegalArgumentException().isThrownBy(() -> decide(phone, true));
    server.setKeys("\"PHONE\":" + phone.getKeys().replace(phone.getCurve(), tablet.getCurve()));
    send(DeliveryFeedback.KEYS);
    assertThat(refresh().blockers()).containsExactly(READER + " · PHONE · Missing");
    server.setKeys("");
    assertThat(refresh().blockers()).contains(READER + " · PHONE · Missing",
        READER + " · No device keys · Missing");
    send(DeliveryFeedback.KEYS);
    assertThat(server.getShares()).isEmpty();
    assertThat(server.getPosts()).isEmpty();
  }

  @Test
  void noPartialShareWhenOneOrAllSessionsAreMissing() throws IOException {
    refresh();
    decide(phone, true);
    server.setProvideKeys(false);
    send(DeliveryFeedback.KEYS);
    assertThat(sessions.review(route).blockers())
        .containsExactly(READER + " · PHONE · Missing session keys");
    server.setProvideKeys(true);
    addTablet();
    send(DeliveryFeedback.TRUST);
    decide(tablet, true);
    send(DeliveryFeedback.KEYS);
    assertThat(sessions.review(route).blockers())
        .containsExactly(READER + " · TABLET · Missing session keys");
    assertThat(server.getShares()).isEmpty();
    assertThat(server.getPosts()).isEmpty();
  }

  @Test
  void rejectsAmbiguousOrReflectedDevicesWithoutAllowingThePreviousKey() throws IOException {
    refresh();
    decide(phone, true);
    server.setKeys("\"PHONE\":{},\"PHONE\":" + phone.getKeys());
    send(DeliveryFeedback.KEYS);
    server.setKeys("\"fixture-token\":{}");
    send(DeliveryFeedback.KEYS);
    assertThat(sessions.review(route).accounts().toString()).doesNotContain("fixture-token");
    assertThat(server.getShares()).isEmpty();
    assertThat(server.getPosts()).isEmpty();
  }

  @Test
  void changesDuringClaimAndAfterSharingStopDelivery() throws IOException {
    refresh();
    decide(phone, true);
    server.setAfterClaim(this::addTablet);
    send(DeliveryFeedback.TRUST);
    assertThat(server.getShares()).isEmpty();
    server.setKeys("\"PHONE\":" + phone.getKeys());
    server.setAfterShare(() -> server.setMember(false));
    send(DeliveryFeedback.KEYS);
    assertThat(server.getShares()).hasSize(1);
    assertThat(server.getPosts()).isEmpty();
    assertThat(sessions.review(route).accounts()).isEmpty();
  }

  @Test
  void deliversToEveryVerifiedDeviceAndRequiresRemovalForRetiredDevices() throws IOException {
    addTablet();
    server.setProvideTablet(true);
    refresh();
    decide(phone, true);
    decide(tablet, true);
    send(DeliveryFeedback.ENCRYPTED);
    decrypt(0);
    assertThat(tablet.decrypt(server.getShares().getFirst(), server.getPosts().getFirst()))
        .contains("Private notification");
    server.setKeys("\"PHONE\":" + phone.getKeys());
    send(DeliveryFeedback.TRUST);
    assertThat(sessions.review(route).blockers()).containsExactly(READER + " · TABLET · Missing");
    decide(tablet, false);
    send(DeliveryFeedback.ENCRYPTED);
    decrypt(1);
    assertThat(server.getShares().getLast()).doesNotContain("TABLET");
  }

  @Test
  void rejectsIncompleteFederationQueriesAndRemembersClaimLimits() throws IOException {
    refresh();
    decide(phone, true);
    server.setFailures(true);
    send(DeliveryFeedback.KEYS);
    server.setFailures(false);
    server.setLimitClaim(true);
    send(DeliveryFeedback.LIMIT);
    restart();
    final int count = server.getCalls().size();
    send(DeliveryFeedback.LIMIT);
    assertThat(server.getCalls()).hasSize(count);
    assertThat(server.getShares()).isEmpty();
    assertThat(server.getPosts()).isEmpty();
  }

  @Test
  void encryptionObservationProtectsOtherSendersWithPreviousConsent() throws IOException {
    final MatrixSessionInput other = new MatrixSessionInput("Second", "https://chat.test/proxy/chat",
        "@bot:test", "OTHER", "other-token", "", false, ROOM, false);
    final MatrixRoute second = new MatrixRoute("team", sessions.create("team", other), ROOM);
    assertThat(sessions.review(second).plainAllowed()).isTrue();
    refresh();
    restart();
    assertThat(sessions.review(second).plainAllowed()).isFalse();
    server.setEncryption("");
    send(DeliveryFeedback.ROOM);
    assertThat(server.getPosts()).isEmpty();
  }

  @Test
  void inconsistentOrUnavailableEncryptionCannotEnablePlaintext() throws IOException {
    server.setEncryption(server.getEncryption().replace("algorithm", "other"));
    send(DeliveryFeedback.ENCRYPTION);
    restart();
    server.setEncryption("");
    send(DeliveryFeedback.ROOM);
    server.setUnavailable(true);
    send(DeliveryFeedback.NETWORK);
    assertThat(server.getPosts()).isEmpty();
    assertThat(sessions.review(route).plainAllowed()).isFalse();
  }

  @Test
  void plainRequiresIndependentStateMissBeforeEachPost() {
    server.setEncryption("");
    send(DeliveryFeedback.PLAIN);
    server.setIndependentState(true);
    send(DeliveryFeedback.ROOM);
    server.setIndependentState(false);
    send(DeliveryFeedback.ROOM);
    assertThat(server.getPosts()).hasSize(1);
    assertThat(server.getSender()).isEmpty();
  }

  private void addTablet() {
    server.setKeys("\"PHONE\":" + phone.getKeys() + ",\"TABLET\":" + tablet.getKeys());
  }

  private void decrypt(int index) {
    assertThat(phone.decrypt(server.getShares().get(index), server.getPosts().get(index)))
        .contains("Private notification", "m.room.message", ROOM);
  }

  private MatrixReview refresh() throws IOException {
    final DeliveryFeedback result = sessions.use(route, transport::refresh);
    assertThat(result).as("Requests %s", server.getCalls()).isEqualTo(DeliveryFeedback.ENCRYPTED);
    return sessions.review(route);
  }

  private void decide(RecipientDevice device, boolean verify) throws IOException {
    sessions.trust(route, new MatrixTrust(sessions.review(route).revision(), READER,
        device.getId(), device.getFingerprint(), verify));
  }

  private void send(DeliveryFeedback expected) {
    final Notification notification = new Notification(Notification.Event.TEST, "Private notification",
        "Test", "Encrypted text", Optional.empty(), Optional.empty());
    final MatrixProvider provider = new MatrixProvider(transport, sessions);
    assertThat(provider.send(route.access(), UUID.randomUUID(), notification, Optional.empty())
        .feedback()).as("Requests %s", server.getCalls()).contains(expected);
  }
}
