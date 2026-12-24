package org.tubalabs.canai.integration.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mockConstruction;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;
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
  private RoomServer server;
  private RecipientDevice phone;
  private RecipientDevice tablet;
  @TempDir
  Path root;
  private MatrixSessions sessions;
  private MatrixTransport transport;
  private MatrixRoute route;

  @BeforeEach
  void create(TestInfo test) throws IOException {
    server = test.getTags().contains("plain-room") ? plainRoom() : new RoomServer();
    phone = server.getPhone();
    tablet = server.getTablet();
    restart();
    final MatrixSessionInput input = new MatrixSessionInput("News", "https://chat.test/proxy/chat",
        "@bot:test", "BOT", "fixture-token", "", false, ROOM, false);
    route = new MatrixRoute("team", sessions.create("team", input), ROOM);
  }

  private static RoomServer plainRoom() {
    // RoomServer eagerly provisions four native accounts even for a plain room.
    try (final MockedConstruction<RecipientDevice> ignored =
        mockConstruction(RecipientDevice.class)) {
      final RoomServer room = new RoomServer();
      room.setEncryption("");
      return room;
    }
  }

  private void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    sessions = MatrixSessionFixture.sessions(runtime);
    transport = new MatrixTransport(new MatrixDeviceStorage(runtime, JsonMapper.builder().build()),
        server.rooms(), post -> Optional.of(new byte[]{1, 2, 3, 4}));
  }

  @AfterEach
  void close(TestInfo test) {
    try (final RoomServer room = server) {
      if (test.getTags().contains("plain-room")) {
        assertThat(room.getCalls()).noneMatch(path -> path.contains("/keys/"));
      }
    }
  }

  @Test
  void captionAndEncryptedPreviewPrecedeTheBodyReply() throws IOException {
    refresh();
    decide(phone, true);
    final MatrixProvider provider = new MatrixProvider(transport, sessions);
    final BlogPost post = new BlogPost("team", "First paragraph\n\nNext paragraph",
        Optional.of(URI.create("https://www.youtube.com/watch?v=first_video")),
        "CA-261219-ABC234-2-", 2, "digest");
    final Notification lead = new Notification(Notification.Event.PUBLICATION, "Filter board",
        "In testing", "Filter by date", Optional.of(URI.create("https://team.test/blog/1.html")),
        Optional.empty(), Optional.of(post), false);
    final UUID key = UUID.randomUUID();
    final Result first = provider.send(route.access(), key, lead, Optional.empty());
    assertThat(first.feedback()).contains(DeliveryFeedback.ENCRYPTED);
    assertThat(provider.send(route.access(), key, lead, Optional.empty())).isEqualTo(first);
    assertThat(server.getUploads()).singleElement().satisfies(bytes ->
        assertThat(bytes).isNotEqualTo(new byte[]{1, 2, 3, 4}));
    assertThat(server.getPosts().getFirst()).doesNotContain("Filter", "preview", "youtube");
    assertThat(phone.decrypt(server.getShares().getFirst(), server.getPosts().getFirst()))
        .contains("m.image", "mxc://chat.test/preview", "A256CTR", "Filter board", "Filter by date",
            "watch?v=first_video")
        .doesNotContain("Next paragraph", "1.html", "Screenshot:", "ABC234-2-0.png",
            "ABC234-2-1.png");
    final Result reply = provider.send(route.access(), UUID.randomUUID(),
        lead.toBuilder().bodyReply(true).build(), first.messageId());
    assertThat(reply.feedback()).contains(DeliveryFeedback.ENCRYPTED);
    assertThat(phone.decrypt(server.getShares().getLast(), server.getPosts().getLast()))
        .contains("First paragraph", "Next paragraph", "https://team.test/blog/1.html")
        .doesNotContain("youtube", ".png");
    assertThat(server.getPosts().getLast()).contains("m.in_reply_to", "$event1");
    assertThat(server.getUploads()).hasSize(1);
  }

  @Test
  @Tag("plain-room")
  void plainRoomShowsCaptionAndUsesJustTextWhenThereIsNoMedia() {
    final MatrixProvider provider = new MatrixProvider(transport, sessions);
    final BlogPost post = new BlogPost("team", "One\n\nTwo", Optional.empty(),
        "CA-261219-ABC234-1-", 1, "digest");
    final Notification lead = new Notification(Notification.Event.PUBLICATION, "Title",
        "In testing", "One", Optional.of(URI.create("https://team.test/blog/1.html")),
        Optional.empty(), Optional.of(post), false);
    final Result sent = provider.send(route.access(), UUID.randomUUID(), lead, Optional.empty());
    assertThat(sent.feedback()).contains(DeliveryFeedback.PLAIN);
    assertThat(server.getUploads().getFirst()).containsExactly(1, 2, 3, 4);
    assertThat(server.getPosts().getFirst()).contains("m.image", "mxc://chat.test/preview",
        "Title", "One").doesNotContain("Two", "youtube", "Screenshot:", "ABC234-1-0.png");
    final BlogPost text = new BlogPost("team", post.body(), Optional.empty(),
        post.imagePrefix(), 0, "digest");
    provider.send(route.access(), UUID.randomUUID(), lead.toBuilder().post(Optional.of(text))
        .build(), Optional.empty());
    assertThat(server.getPosts().getLast()).contains("m.text", "Title")
        .doesNotContain("m.image", "Screenshot", "youtube");
    assertThat(server.getUploads()).hasSize(1);
  }

  @Test
  @Tag("plain-room")
  void screenshotLinksReplaceAnUnavailableOrRefusedPreview() {
    final BlogPost post = new BlogPost("team", "One", Optional.empty(),
        "CA-261219-ABC234-1-", 2, "digest");
    final Notification lead = new Notification(Notification.Event.PUBLICATION, "Title",
        "In testing", "One", Optional.of(URI.create("https://team.test/blog/1.html")),
        Optional.empty(), Optional.of(post), false);
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final MatrixTransport missing = new MatrixFixture().transport(runtime, server.rooms());
    server.setRefuseUpload(true);
    for (final MatrixTransport client : new MatrixTransport[]{missing, transport}) {
      final MatrixProvider provider = new MatrixProvider(client, sessions);
      final Result sent = provider.send(route.access(), UUID.randomUUID(), lead, Optional.empty());
      assertThat(sent.feedback()).contains(DeliveryFeedback.PLAIN);
      assertThat(server.getPosts().getLast()).contains("m.text", "Title", "One",
          "Screenshot: https://team.test/blog/CA-261219-ABC234-1-0.png",
          "Screenshot: https://team.test/blog/CA-261219-ABC234-1-1.png")
          .doesNotContain("m.image");
    }
    assertThat(server.getUploads()).hasSize(1);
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
  void automaticDeliveryIncludesNewMembersAndDevicesWithoutSavingTrust() throws IOException {
    final UUID original = refresh().revision();
    assertThat(sessions.review(route, true).ready()).isTrue();
    sendAutomatic(DeliveryFeedback.ENCRYPTED);
    decrypt(0);
    restart();
    addTablet();
    server.setProvideTablet(true);
    server.setGuestJoined(true);
    sendAutomatic(DeliveryFeedback.ENCRYPTED);
    decrypt(1);
    for (final RecipientDevice recipient : new RecipientDevice[]{tablet, server.getGuest()}) {
      assertThat(recipient.decrypt(server.getShares().getLast(), server.getPosts().getLast()))
          .contains("Private notification", "m.room.message", ROOM);
    }
    final MatrixReview review = sessions.review(route, true);
    assertThat(review.revision()).isEqualTo(original);
    assertThat(review.automaticCount()).isEqualTo(3);
    assertThat(review.verifiedCount()).isZero();
    send(DeliveryFeedback.TRUST);
    assertThat(sessions.review(route).blockers()).hasSize(3);
    assertThat(server.getShares()).hasSize(2);
    assertThat(server.getPosts()).hasSize(2);
  }

  @Test
  void automaticDeliveryRejectsMissingSessionsAndChangingInventory() throws IOException {
    addTablet();
    sendAutomatic(DeliveryFeedback.KEYS);
    assertThat(sessions.review(route, true).blockers())
        .containsExactly(READER + " · TABLET · Missing session keys");
    server.setProvideTablet(true);
    server.setAfterClaim(() -> server.setGuestJoined(true));
    sendAutomatic(DeliveryFeedback.TRUST);
    assertThat(server.getShares()).isEmpty();
    assertThat(server.getPosts()).isEmpty();
  }

  @Test
  void changedInvalidAndMissingKeysNeverInheritTrust() throws IOException {
    refresh();
    decide(phone, true);
    server.setKeys("\"PHONE\":" + server.getReplacement().getKeys());
    send(DeliveryFeedback.TRUST);
    sendAutomatic(DeliveryFeedback.TRUST);
    assertThat(sessions.review(route, true).ready()).isFalse();
    assertThat(refresh().blockers()).containsExactly(READER + " · PHONE · Changed");
    assertThatIllegalArgumentException().isThrownBy(() -> decide(phone, true));
    server.setKeys("\"PHONE\":" + phone.getKeys().replace(phone.getCurve(), tablet.getCurve()));
    send(DeliveryFeedback.KEYS);
    sendAutomatic(DeliveryFeedback.KEYS);
    assertThat(refresh().blockers()).containsExactly(READER + " · PHONE · Missing");
    server.setKeys("");
    sendAutomatic(DeliveryFeedback.KEYS);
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
    sendAutomatic(DeliveryFeedback.ROOM);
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
  @Tag("plain-room")
  void plainRequiresIndependentStateMissBeforeEachPost() {
    send(DeliveryFeedback.PLAIN);
    server.setIndependentState(true);
    send(DeliveryFeedback.ROOM);
    server.setIndependentState(false);
    send(DeliveryFeedback.ROOM);
    assertThat(server.getPosts()).hasSize(1);
    assertThat(server.getSender()).isEmpty();
  }

  @Test
  @Tag("plain-room")
  void missingRequiresAnExplicitMatrixMissOrMatchingRedaction() {
    final UUID id = UUID.randomUUID();
    final String base = """
        {"room_id":"!news:test","event_id":"$article","type":"m.room.message",
         "sender":"@bot:test","content":{},"unsigned":{"redacted_because":%s}}
        """;
    for (final String malformed : new String[]{"{}", "{\"errcode\":\"M_FORBIDDEN\"}",
        "{\"errcode\":\"other\",\"errcode\":\"M_NOT_FOUND\"}"}) {
      server.intercept("/event/", 404, malformed);
      assertThat(reply(id).feedback()).contains(DeliveryFeedback.PARENT);
    }
    server.intercept("/event/", 200, base.formatted("{}"));
    assertThat(reply(id).feedback()).contains(DeliveryFeedback.PARENT);
    final String redaction = """
        {"type":"m.room.redaction","content":{"redacts":"$article"}}
        """;
    server.intercept("/event/", 200, base.formatted(redaction.replace("article", "wrong")));
    assertThat(reply(id).feedback()).contains(DeliveryFeedback.PARENT);
    server.intercept("/event/", 200, base.formatted(redaction));
    assertThat(reply(id).status()).isEqualTo(Status.MISSING_PARENT);
    server.intercept("/event/", 503, "{}");
    assertThat(reply(id).feedback()).contains(DeliveryFeedback.NETWORK);
    assertThat(server.getPosts()).isEmpty();
  }

  @Test
  void unknownPutKeepsScopeThroughRefusalRestartAndRoomUpgrade() {
    final String encryption = server.getEncryption();
    server.setEncryption("");
    final UUID id = UUID.randomUUID();
    server.intercept("/event/", 200, """
        {"event_id":"$article","room_id":"!news:test","sender":"@bot:test",
         "type":"m.room.message","content":{"body":"Story"}}
        """);
    server.setReceipt("{\"event_id\":\"$one\",\"event_id\":\"$two\"}");
    assertThat(reply(id).feedback()).contains(DeliveryFeedback.NETWORK);
    restart();
    server.intercept("/send/", 403, "{\"errcode\":\"M_FORBIDDEN\"}");
    assertThat(reply(id).feedback()).contains(DeliveryFeedback.PERMISSION);
    server.intercept("/event/", 404, "{\"errcode\":\"M_NOT_FOUND\"}");
    server.setReceipt(null);
    server.setEncryption(encryption);
    assertThat(reply(id).feedback()).contains(DeliveryFeedback.ROOM);
    assertThat(server.getCalls()).filteredOn(call -> call.contains("/event/")).hasSize(1);
    assertThat(server.getAccepted()).hasSize(1);
    assertThat(server.getShares()).isEmpty();
  }

  @Test
  @Tag("plain-room")
  void recoversConfirmedReplyAfterCrashBeforeQueueSaveWithoutInspectingParent() {
    final UUID id = UUID.randomUUID();
    server.intercept("/event/", 200, """
        {"event_id":"$article","room_id":"!news:test","sender":"@bot:test",
         "type":"m.room.message","content":{"body":"Original"}}
        """);
    final Result sent = reply(id);
    assertThat(sent.status()).isEqualTo(Status.DELIVERED);
    final int calls = server.getCalls().size();
    restart();
    server.intercept("/event/", 404, "{\"errcode\":\"M_NOT_FOUND\"}");
    assertThat(reply(id)).isEqualTo(sent);
    route = new MatrixRoute("team", route.session(), "!other:test");
    assertThat(reply(id).feedback()).contains(DeliveryFeedback.ROOM);
    assertThat(server.getCalls()).hasSize(calls);
  }

  @Test
  @Tag("plain-room")
  void rateLimitSurvivesRestartAcrossRoomsAndHonorsBothHints() {
    server.intercept("/send/", 429, "{\"retry_after_ms\":60000}");
    final long start = System.currentTimeMillis();
    final Result result = send();
    assertThat(result.feedback()).contains(DeliveryFeedback.LIMIT);
    assertThat(result.retryAt()).isGreaterThanOrEqualTo(start + 120_000);
    final int calls = server.getCalls().size();
    restart();
    route = new MatrixRoute("team", route.session(), "!other:test");
    assertThat(send()).isEqualTo(result);
    assertThat(server.getCalls()).hasSize(calls);
  }

  @Test
  @Tag("plain-room")
  void freshRefusalAllowsParentRecheckAndReflectedCredentialsCannotBecomeReceipts() {
    final UUID id = UUID.randomUUID();
    send(DeliveryFeedback.PLAIN);
    final Notification approval = new Notification(Notification.Event.APPROVAL, "Story",
        "Approved", "Excerpt", Optional.empty(), Optional.empty());
    final MatrixProvider provider = new MatrixProvider(transport, sessions);
    server.intercept("/send/", 403, "{}");
    assertThat(provider.send(route.access(), id, approval, Optional.of("$event1")).feedback())
        .contains(DeliveryFeedback.PERMISSION);
    server.intercept("/event/", 404, "{\"errcode\":\"M_NOT_FOUND\"}");
    assertThat(provider.send(route.access(), id, approval, Optional.of("$event1")).status())
        .isEqualTo(Status.MISSING_PARENT);
    server.setReceipt("{\"event_id\":\"$fixture-token\"}");
    final Result reflected = send();
    assertThat(reflected.feedback()).contains(DeliveryFeedback.NETWORK);
    assertThat(reflected.toString()).doesNotContain("fixture-token");
  }

  @Test
  void temporaryClaimFailureAndInvalidTokenRemainDistinctFromMissingKeys() throws IOException {
    refresh();
    decide(phone, true);
    server.intercept("keys/claim", 502, "{}");
    send(DeliveryFeedback.NETWORK);
    server.intercept("keys/claim", 401, "{}");
    send(DeliveryFeedback.AUTH);
    server.intercept("account/whoami", 403, "{\"errcode\":\"M_UNKNOWN_TOKEN\"}");
    send(DeliveryFeedback.AUTH);
    assertThat(server.getShares()).isEmpty();
    assertThat(server.getPosts()).isEmpty();
  }

  private Result reply(UUID id) {
    final Notification approval = new Notification(Notification.Event.APPROVAL, "Approval",
        "Approved", "Excerpt", Optional.empty(), Optional.empty());
    return new MatrixProvider(transport, sessions).send(route.access(), id, approval,
        Optional.of("$article"));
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
    assertThat(send().feedback()).as("Requests %s", server.getCalls()).contains(expected);
  }

  private Result send() {
    return send(false);
  }

  private void sendAutomatic(DeliveryFeedback expected) {
    assertThat(send(true).feedback()).as("Requests %s", server.getCalls()).contains(expected);
  }

  private Result send(boolean trustAllDevices) {
    final Notification notification = new Notification(Notification.Event.TEST, "Private notification",
        "Test", "Encrypted text", Optional.empty(), Optional.empty());
    final MatrixProvider provider = new MatrixProvider(transport, sessions);
    return provider.send(route.access().toBuilder().trustAllDevices(trustAllDevices).build(),
        UUID.randomUUID(), notification, Optional.empty());
  }
}
