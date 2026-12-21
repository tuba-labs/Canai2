package org.tubalabs.canai.integration.notification.matrix.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

class MatrixSessionsTest {
  private static final String KEY = "A".repeat(43);
  private static final MatrixSessionInput INPUT = input("alpha", "one", "fixture-token");
  @TempDir
  Path root;
  private MatrixSessions sessions;
  private MatrixSessionRepository repository;

  @BeforeEach
  void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    repository = new MatrixSessionRepository(runtime, JsonMapper.builder().build());
    sessions = new MatrixSessions(repository);
  }

  private static MatrixSessionInput input(String label, String host, String token) {
    return new MatrixSessionInput(label, "https://" + host + ".example", "@sender:test",
        "BOT", token, "@reader:test READER " + KEY, false, "!plain:test", false);
  }

  @Test
  void isolatesIdenticalDevicesAndKeepsOnePrivateStoreAcrossRoomsAndRotation() throws Exception {
    final UUID id = sessions.create("team", INPUT);
    final UUID second = sessions.create("other", input("alpha", "two", "other-token"));
    final MatrixSessionDbo before = repository.load("team", id);
    final MatrixSessionDbo other = repository.load("other", second);
    assertThat(other.passphrase()).hasSizeGreaterThan(24).isNotEqualTo(before.passphrase());
    assertThat(other.accessToken()).isEqualTo("other-token");
    assertThatThrownBy(() -> repository.load("other", id)).isInstanceOf(IOException.class);
    final MatrixRoute news = new MatrixRoute("team", id, "!news:test");
    final Path directory = sessions.use(news, (path, address) -> {
      assertThat(address.homeserver()).isEqualTo("https://one.example");
      return path;
    });
    final Path cursor = Files.createTempFile(directory, "since", "");
    Files.writeString(cursor, "cursor");
    restart();
    sessions.update("team", id, before.revision(), new MatrixSessionInput("alpha", "", "", "",
        "new-token", "", false, "", false));
    restart();
    final MatrixSessionDbo after = repository.load("team", id);
    assertThat(after.accessToken()).isEqualTo("new-token");
    assertThat(after.passphrase()).isEqualTo(before.passphrase());
    assertThat(after.trusted().get("@reader:test")).containsEntry("READER", KEY);
    assertThat(after.plainRooms()).containsExactly("!plain:test");
    final MatrixRoute alerts = new MatrixRoute("team", id, "!alerts:test");
    final Path reopened = sessions.use(alerts, (path, address) -> path);
    assertThat(reopened).isEqualTo(directory);
    assertThat(Files.readString(cursor)).isEqualTo("cursor");
    assertThat(INPUT.toString() + after + sessions.list("team")).doesNotContain("token",
        "example", "@sender", "BOT", KEY, before.passphrase());
    assertThatIllegalArgumentException().isThrownBy(() ->
        sessions.remove("team", id, before.revision()));
    sessions.remove("team", id, after.revision());
    assertThat(directory).doesNotExist();
    assertThat(sessions.list("team")).isEmpty();
    assertThat(repository.load("other", second)).isEqualTo(other);
  }

  @Test
  void fingerprintDecisionsSurviveRestartAndNeverOverwriteOtherAccess() throws IOException {
    final UUID id = sessions.create("team", INPUT);
    final MatrixRoute room = new MatrixRoute("team", id, "!news:test");
    final MatrixSessionDbo row = repository.load("team", id);
    final MatrixRoomState state = repository.rooms(row);
    state.remember(room.room());
    final Path file = state.inventory(room.room());
    final Path data = Files.createTempFile(file.getParent(), "query", ".tmp");
    final String fresh = "B".repeat(43);
    Files.writeString(data, """
        {"identity":"%s","checked":123456789,"devices":[
          {"account":"@reader:test","device":"READER","fingerprint":"%s"},
          {"account":"@reader:test","device":"PHONE","fingerprint":"%s"}]}
        """.formatted("C".repeat(43), KEY, fresh));
    Files.move(data, file);
    final MatrixTrust trust = new MatrixTrust(row.revision(), "@reader:test", "PHONE", fresh, true);
    assertThat(sessions.review(room).blockers())
        .containsExactly("@reader:test · PHONE · Unverified");
    sessions.trust(room, trust);
    restart();
    assertThat(sessions.review(room).ready()).isTrue();
    final MatrixSessionDbo checked = repository.load("team", id);
    assertThat(checked.trusted().get("@reader:test")).containsEntry("READER", KEY)
        .containsEntry("PHONE", fresh);
    assertThat(checked.passphrase()).isEqualTo(row.passphrase());
    assertThat(checked.plainRooms()).isEqualTo(row.plainRooms());
    assertThatIllegalArgumentException().isThrownBy(() -> sessions.trust(room, trust));
    sessions.trust(room,
        new MatrixTrust(checked.revision(), "@reader:test", "PHONE", fresh, false));
    restart();
    assertThat(sessions.review(room).ready()).isFalse();
    assertThat(repository.load("team", id).trusted()).isEqualTo(row.trusted());
  }

  @Test
  void deliveryInOneRoomExcludesConcurrentSessionEdits() throws Exception {
    final UUID id = sessions.create("team", INPUT);
    final MatrixRoute route = new MatrixRoute("team", id, "!news:test");
    final UUID revision = sessions.list("team").getFirst().revision();
    try (final ExecutorService worker = Executors.newSingleThreadExecutor()) {
      sessions.use(route, (path, address) -> {
        assertThatThrownBy(() -> worker.submit(() -> {
          sessions.remove("team", id, revision);
          return true;
        }).get(5, TimeUnit.SECONDS)).hasRootCauseInstanceOf(IllegalArgumentException.class);
        return true;
      });
    }
    sessions.remove("team", id, revision);
    assertThat(sessions.list("team")).isEmpty();
  }

  @Test
  void hidesCorruptProfileValuesAndRejectsNestedCheckoutsBeforeRemoval() throws IOException {
    final UUID id = sessions.create("team", INPUT);
    final MatrixRoute route = new MatrixRoute("team", id, "!news:test");
    final UUID revision = sessions.list("team").getFirst().revision();
    final Path directory = sessions.use(route, (path, address) -> path);
    Files.createFile(directory.resolve(".git"));
    assertThatThrownBy(() -> sessions.remove("team", id, revision)).isInstanceOf(IOException.class);
    Files.delete(directory.resolve(".git"));
    final Path file = directory.resolve("session.json");
    Files.writeString(file, "{\"id\":\"sensitive-value\"}");
    assertThatThrownBy(() -> sessions.list("team")).isInstanceOf(IOException.class)
        .hasNoCause().hasMessageNotContaining("sensitive-value");
  }

  @Test
  void refusesDuplicateDevicesAndInvalidTrustWithoutLeakingInput() throws IOException {
    sessions.create("team", INPUT);
    assertThatIllegalArgumentException().isThrownBy(() ->
        sessions.create("team", input("different", "one", "replacement")))
        .withMessageContaining("Reuse").withMessageNotContaining("replacement");
    final MatrixSessionInput invalid = new MatrixSessionInput("other", "https://private",
        "@user:test", "ID", "secret", "secret", false, "", false);
    assertThatIllegalArgumentException().isThrownBy(() -> sessions.create("team", invalid))
        .withMessageNotContaining("secret");
    assertThatIllegalArgumentException().isThrownBy(() -> sessions.create("../board", INPUT));
    assertThatIllegalArgumentException().isThrownBy(() -> sessions.create("", INPUT));
    assertThat(sessions.list("team")).hasSize(1);
  }

  @Test
  void rejectsGitAncestorsAndUnsafeExistingStorage() throws IOException {
    Files.createFile(root.resolve(".git"));
    assertThatThrownBy(() -> sessions.create("team", INPUT)).isInstanceOf(IOException.class);
    assertThat(root.resolve("notifications")).doesNotExist();
    Files.delete(root.resolve(".git"));
    final UUID id = sessions.create("team", INPUT);
    final MatrixRoute route = new MatrixRoute("team", id, "!news:test");
    final Path directory = sessions.use(route, (path, address) -> path);
    final Path profile = directory.resolve("session.json");
    final AclFileAttributeView acl = Files.getFileAttributeView(profile, AclFileAttributeView.class);
    if (acl == null) {
      Files.setPosixFilePermissions(profile, PosixFilePermissions.fromString("rw-r-----"));
    } else {
      final AclEntry grant = AclEntry.newBuilder().setType(AclEntryType.ALLOW)
          .setPrincipal(profile.getFileSystem().getUserPrincipalLookupService()
              .lookupPrincipalByName("Everyone"))
          .setPermissions(AclEntryPermission.READ_DATA).build();
      acl.setAcl(List.of(acl.getAcl().getFirst(), grant));
    }
    assertThatThrownBy(() -> sessions.use(route, (path, address) -> path))
        .isInstanceOf(IOException.class);
    assertThatThrownBy(() -> sessions.list("team")).isInstanceOf(IOException.class);
  }
}
