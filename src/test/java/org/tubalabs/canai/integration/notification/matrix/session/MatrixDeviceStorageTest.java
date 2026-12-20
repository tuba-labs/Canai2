package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.trixnity.FixtureServer;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityDevices;

@Tag("automated-integration")
@EnabledOnOs({OS.WINDOWS, OS.LINUX})
@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64|x64|x86-64")
class MatrixDeviceStorageTest {
  private static final String SERVER = "https://chat.example";
  private static final String ROOM = "!news:test";
  private static final String TOKEN = "fixture-token";
  private static final String SENDER = "@bot:test";
  private static final String KEY = "A".repeat(43);
  private static final MatrixSessionInput INPUT = new MatrixSessionInput("Sender", SERVER,
      SENDER, "BOT", TOKEN, "@reader:test PHONE " + KEY, false, "!plain:test", false);
  @TempDir
  Path root;
  private final FixtureServer server = new FixtureServer("BOT");
  private final JsonMapper json = JsonMapper.builder().build();
  private MatrixSessionRepository repository;
  private MatrixSessions sessions;
  private TrixnityDevices devices;

  @BeforeEach
  void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    repository = new MatrixSessionRepository(runtime, json);
    sessions = new MatrixSessions(repository);
    devices = new TrixnityDevices(sessions, server.clients());
  }

  @AfterEach
  void close() {
    server.close();
  }

  private String use(Access access, boolean write) throws IOException {
    final String token = server.getToken();
    return devices.use(access, (profile, client) -> {
      assertThat(profile.accessToken()).isEqualTo(token);
      assertThat(profile.toString()).doesNotContain(token, SENDER);
      return server.operation(write).apply(client);
    });
  }

  @Test
  void reloadsRealOlmAndMegolmAndCursorWithReplacedCredentialsAcrossRooms() throws IOException {
    final UUID id = sessions.create("team", INPUT);
    final MatrixSessionDbo before = repository.load("team", id);
    final MatrixRoute news = new MatrixRoute("team", id, ROOM);
    repository.rooms(before).remember(ROOM);
    final String identity = use(news.access(), true);
    assertThat(identity).hasSizeGreaterThan(43);
    restart();
    sessions.update("team", id, before.revision(), new MatrixSessionInput("Renamed", "", "", "",
        "replacement", "", false, "", false));
    server.setToken("replacement");
    restart();
    final MatrixRoute other = new MatrixRoute("team", id, "!plain:test");
    final String actual = devices.use(other.access(), (profile, client) -> {
      assertThat(profile.trusted().get("@reader:test")).containsEntry("PHONE", KEY);
      assertThat(profile.plainAllowed()).isTrue();
      profile.rememberEncryption();
      assertThat(profile.plainAllowed()).isFalse();
      return server.operation(false).apply(client);
    });
    assertThat(actual).isEqualTo(identity);
    restart();
    assertThat(sessions.review(other).encrypted()).isTrue();
    assertThat(use(news.access(), false)).isEqualTo(identity);
    assertThat(server.getUploads().get()).isEqualTo(1);
    assertThat(sessions.review(news).encrypted()).isTrue();
    assertThatThrownBy(() -> sessions.remove("team", id, before.revision()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void refusesUnknownPublicKeysAndNeverReplacesAnInitializedDevice() throws IOException {
    final UUID id = sessions.create("team", INPUT);
    final Access access = new MatrixRoute("team", id, ROOM).access();
    server.setPublished("{}");
    assertThatThrownBy(() -> use(access, true)).isInstanceOf(MatrixDeviceException.class);
    server.setPublished("");
    server.setIdentifiedDevice("FOREIGN");
    assertThatThrownBy(() -> use(access, true)).isInstanceOf(MatrixDeviceException.class);
    assertThat(server.getUploads().get()).isZero();
    server.setIdentifiedDevice("BOT");
    final String original = use(access, true);
    final String keys = server.getPublished();
    server.setToken("unexpected");
    assertThatThrownBy(() -> use(access, false)).isInstanceOfSatisfying(MatrixDeviceException.class,
        error -> assertThat(error.getFeedback()).isEqualTo(DeliveryFeedback.AUTH));
    server.setToken(TOKEN);
    server.setPublished(keys.replace(original.substring(0, 43), KEY));
    assertThatThrownBy(() -> use(access, false)).isInstanceOf(MatrixDeviceException.class);
    server.setPublished(keys);
    assertThat(use(access, false)).isEqualTo(original);
    assertThat(server.getUploads().get()).isOne();
  }

  @Test
  void secondBoardCannotAdoptAnExistingSenderEvenIfTheServerForgetsItsKeys() throws IOException {
    final UUID first = sessions.create("team", INPUT);
    final Access access = new MatrixRoute("team", first, ROOM).access();
    final String original = use(access, true);
    final String keys = server.getPublished();
    server.setPublished("");
    final UUID second = sessions.create("other", INPUT);
    final Access other = new MatrixRoute("other", second, ROOM).access();
    assertThatThrownBy(() -> use(other, true)).isInstanceOf(MatrixDeviceException.class);
    assertThatThrownBy(() -> use(access, true)).isInstanceOf(MatrixDeviceException.class);
    server.setPublished(keys);
    assertThat(use(access, false)).isEqualTo(original);
    assertThat(server.getUploads().get()).isOne();
  }

  @Test
  void rejectsEditsAndQueuesASecondRoomUntilTheFirstClientCloses() throws Exception {
    final UUID id = sessions.create("team", INPUT);
    final UUID revision = repository.load("team", id).revision();
    final MatrixRoute first = new MatrixRoute("team", id, ROOM);
    final MatrixRoute next = new MatrixRoute("team", id, "!plain:test");
    final CountDownLatch active = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<String> refresh = workers.submit(() -> devices.use(first.access(),
          (profile, client) -> {
            active.countDown();
            try {
              assertThat(release.await(15, TimeUnit.SECONDS)).isTrue();
            } catch (final InterruptedException interrupted) {
              throw new AssertionError(interrupted);
            }
            return server.operation(true).apply(client);
          }));
      final Future<String> delivery;
      try {
        assertThat(active.await(15, TimeUnit.SECONDS)).isTrue();
        restart();
        delivery = workers.submit(() -> use(next.access(), false));
        assertThatThrownBy(() -> sessions.update("team", id, revision, new MatrixSessionInput(
            "Edit", "", "", "", "alternate", "", false, "", false)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("busy");
        assertThatThrownBy(() -> sessions.remove("team", id, revision))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("busy");
        assertThat(delivery.isDone()).isFalse();
      } finally {
        release.countDown();
      }
      assertThat(delivery.get(15, TimeUnit.SECONDS)).isEqualTo(refresh.get());
      assertThat(server.getUploads().get()).isOne();
    }
  }

  @Test
  void sharesServerDelayAcrossRoomsAfterRestartButNotWithAnotherBoard() throws IOException {
    final UUID id = sessions.create("team", INPUT);
    server.setLimited(true);
    final long start = System.currentTimeMillis();
    assertThatThrownBy(() -> use(new MatrixRoute("team", id, ROOM).access(), true))
        .isInstanceOfSatisfying(MatrixDeviceException.class, error -> {
          assertThat(error.getFeedback()).isEqualTo(DeliveryFeedback.LIMIT);
          assertThat(error.getRetryAt()).isGreaterThanOrEqualTo(start + 60_000);
        });
    restart();
    server.setLimited(false);
    assertThatThrownBy(() -> use(new MatrixRoute("team", id, "!plain:test").access(), true))
        .isInstanceOfSatisfying(MatrixDeviceException.class,
            error -> assertThat(error.getFeedback()).isEqualTo(DeliveryFeedback.LIMIT));
    assertThat(server.getRequests().get()).isOne();
    final UUID second = sessions.create("other", new MatrixSessionInput("Independent",
        "https://other.example", SENDER, "BOT", TOKEN, "", false, "", false));
    assertThat(use(new MatrixRoute("other", second, ROOM).access(), true)).isNotBlank();
    assertThat(server.getUploads().get()).isOne();
  }

  @Test
  void incompatibleStoreAndCredentialsRemainRecoverable() throws IOException {
    final UUID id = sessions.create("team", INPUT);
    final MatrixSessionDbo row = repository.load("team", id);
    final MatrixRoute route = new MatrixRoute("team", id, ROOM);
    final Path directory = repository.checkedStore(row);
    final Path state = directory.resolve("state-BOT");
    final MatrixStorage storage = new MatrixStorage(root, false);
    final MatrixPrivateFiles files = new MatrixPrivateFiles(storage, json);
    storage.create(state);
    final String roomKey = MatrixStoreCipher.digest(ROOM.getBytes(UTF_8));
    files.save(state.resolve("encrypted-" + roomKey), true);
    final MatrixSessionInput second = new MatrixSessionInput("Other", SERVER, SENDER, "OTHER",
        "other-token", "", false, ROOM, false);
    final MatrixRoute other = new MatrixRoute("team", sessions.create("team", second), ROOM);
    assertThat(sessions.review(other).plainAllowed()).isTrue();
    final Path database = storage.child(state.resolve("crypto"), true)
        .resolve("original.db");
    files.save(database, "original");
    files.save(state.resolve("identity"), KEY);
    files.save(directory.resolve("identity"), KEY);
    assertThatThrownBy(() -> use(route.access(), true)).isInstanceOf(MatrixDeviceException.class)
        .hasMessageContaining("fresh device").hasMessageNotContaining(TOKEN);
    assertThat(files.load(database, String.class)).isEqualTo("original");
    assertThat(repository.load("team", id)).isEqualTo(row);
    assertThat(server.getRequests().get()).isZero();
    assertThat(sessions.review(route).encrypted()).isTrue();
    restart();
    assertThat(sessions.review(other).plainAllowed()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"identity-BOT", "state-BOT/identity", "state-BOT/since",
      "state-BOT/crypto", "state-BOT/devices-room", "state-BOT/trixnity-0"})
  void partialDeviceStateBlocksPlainDeliveryBeforeUse(String evidence) throws IOException {
    final Path matrix = repository.prepare("team");
    MatrixSessionFixture.manual(new CanaiRuntimeDirectory("", root.toString()), INPUT);
    final MatrixStorage storage = new MatrixStorage(root, false);
    final MatrixPrivateFiles files = new MatrixPrivateFiles(storage, json);
    final Path state = storage.child(matrix.resolve("state-BOT"), true);
    final Path marker = matrix.resolve(evidence);
    if (evidence.endsWith("crypto")) {
      storage.create(marker);
    } else {
      files.save(marker, KEY);
    }
    final MatrixAddress address = new MatrixAddress(SERVER, SENDER, "BOT", "!plain:test");
    assertThatThrownBy(() -> repository.devices().exchange(Optional.empty(), address,
        profile -> {
          throw new AssertionError("Unsafe device opened");
        })).isInstanceOfSatisfying(MatrixDeviceException.class,
            failure -> assertThat(failure.getFeedback()).isEqualTo(DeliveryFeedback.ENCRYPTION));
    assertThat(marker).exists();
    assertThat(state.resolve("owner")).doesNotExist();
    assertThat(matrix.resolve("identities")).doesNotExist();
  }

  @Test
  void inheritedManualDeviceRejectsCorruptionAndStoreLossBeforeNetwork()
      throws IOException {
    final Path matrix = repository.prepare("team");
    final MatrixPrivateFiles files = new MatrixPrivateFiles(new MatrixStorage(root, false), json);
    final Path profile = matrix.resolve("device-BOT.json");
    final MatrixSessionDbo row = INPUT.create("team");
    final MatrixManualDbo manual = new MatrixManualDbo(SERVER, SENDER, "BOT", TOKEN,
        row.passphrase(), row.trusted(), row.plainRooms());
    files.save(profile, manual);
    final Access access = MatrixAddress.input(SERVER, SENDER, "BOT", ROOM);
    final String identity = use(access, true);
    files.save(profile, manual.toBuilder().accessToken("renewed").build());
    server.setToken("renewed");
    restart();
    assertThat(use(access, false)).isEqualTo(identity);
    final int requests = server.getRequests().get();
    final Path directory = matrix.resolve("state-BOT");
    final Path receipt = new MatrixStorage(root, false)
        .entries(matrix.resolve("identities")).getFirst();
    final MatrixIdentityDbo pin = files.load(receipt, MatrixIdentityDbo.class);
    final Path slot = directory.resolve("trixnity-" + pin.slot());
    final byte[] original = Files.readAllBytes(slot);
    files.save(profile, manual.toBuilder().passphrase("different".repeat(5)).build());
    assertThatThrownBy(() -> use(access, false)).isInstanceOf(MatrixDeviceException.class);
    files.save(profile, manual.toBuilder().accessToken("renewed").build());
    assertThat(new String(original, java.nio.charset.StandardCharsets.ISO_8859_1))
        .doesNotContain("fixture-cursor", TOKEN, row.passphrase(), SENDER);
    Files.writeString(slot, "private-corruption");
    assertThatThrownBy(() -> use(access, true)).isInstanceOf(MatrixDeviceException.class)
        .hasNoCause().hasMessageNotContaining("private-corruption");
    Files.write(slot, original);
    Files.createFile(directory.resolve(".git"));
    assertThatThrownBy(() -> use(access, false)).isInstanceOf(IOException.class);
    Files.delete(directory.resolve(".git"));
    Files.move(receipt, matrix.resolve("receipt-backup"));
    assertThatThrownBy(() -> use(access, false)).isInstanceOf(MatrixDeviceException.class);
    Files.move(matrix.resolve("receipt-backup"), receipt);
    Files.move(directory, matrix.resolve("backup"));
    restart();
    assertThatThrownBy(() -> use(access, true)).isInstanceOf(MatrixDeviceException.class);
    assertThatThrownBy(() -> repository.devices().exchange(Optional.empty(),
        MatrixAddress.parse(access), ignored -> true)).isInstanceOf(MatrixDeviceException.class);
    assertThat(server.getRequests().get()).isEqualTo(requests);
    assertThat(directory).doesNotExist();
    Files.move(matrix.resolve("backup"), directory);
    assertThat(use(access, false)).isEqualTo(identity);
    assertThat(server.getUploads().get()).isEqualTo(1);
  }
}
