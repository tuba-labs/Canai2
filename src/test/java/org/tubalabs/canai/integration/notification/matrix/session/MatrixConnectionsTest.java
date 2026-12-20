package org.tubalabs.canai.integration.notification.matrix.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Reply;

class MatrixConnectionsTest {
  private static final String BOARD = "team";
  private static final String SERVER = "https://intranet:8448/chat/";
  private static final String SENDER = "@canai:test";
  private static final String ROOM = "!first:test";
  private static final String PASSWORD = " fixture password ";
  @TempDir
  Path root;
  private MatrixSessionRepository repository;
  private MatrixSessions sessions;
  private MatrixConnections connections;
  private Reply response;

  @BeforeEach
  void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    repository = new MatrixSessionRepository(runtime, JsonMapper.builder().build());
    sessions = new MatrixSessions(repository);
    connections = new MatrixConnections(repository, (directory, input) -> {
      assertThat(input.homeserver()).isEqualTo("https://intranet:8448/chat");
      assertThat(input.toString() + response).doesNotContain("private-token", PASSWORD);
      if (!input.password().isEmpty()) {
        assertThat(input.password()).isEqualTo(PASSWORD);
        assertThat(input.device()).startsWith("CANAI_");
        assertThat(input.accessToken()).isEmpty();
      }
      return response;
    });
  }

  @Test
  void passwordIsNeverSavedAndEncryptionSurvivesRestartBeforeFirstSend() throws IOException {
    response = new Reply("ENCRYPTED", "private-token");
    final MatrixConnection connection = connections.signIn(BOARD, "First", SERVER, SENDER,
        PASSWORD, "", "", ROOM, true);
    sessions.install(BOARD, connection, access -> false);
    restart();
    final UUID id = sessions.list(BOARD).getFirst().id();
    final MatrixRoute route = new MatrixRoute(BOARD, id, ROOM);
    assertThat(sessions.review(route).protection()).isEqualTo("Encrypted room");
    final MatrixSessionDbo row = repository.load(BOARD, id);
    assertThat(row.accessToken()).isEqualTo("private-token");
    assertThat(row.plainRooms()).isEmpty();
    assertThat(Files.readString(repository.checkedStore(row).resolve("session.json")))
        .doesNotContain(PASSWORD.strip());
    response = new Reply("PLAIN", null);
    final MatrixConnection downgrade = connections.reuse(route, true);
    assertThatIllegalArgumentException().isThrownBy(() ->
        sessions.install(BOARD, downgrade, access -> false)).withMessageContaining("encrypted");
    assertThat(repository.load(BOARD, id)).isEqualTo(row);
  }

  @Test
  void reconnectCannotDowngradeAnEncryptedRoomOnANewDevice() throws IOException {
    final MatrixLogin login = mock(MatrixLogin.class);
    when(login.check(any(), any())).thenReturn(new Reply("ENCRYPTED", "working-token"),
        new Reply("PLAIN", "new-token"), new Reply("PLAIN", null));
    final MatrixConnections checks = new MatrixConnections(repository, login);
    try (final MatrixConnection first = checks.signIn(BOARD, "First", SERVER, SENDER,
        PASSWORD, "", "", ROOM, true)) {
      sessions.install(BOARD, first, access -> false);
    }
    final MatrixSessionDbo saved = repository.list(BOARD).getFirst();
    try (final MatrixConnection fresh = checks.signIn(BOARD, "First", SERVER, SENDER,
        PASSWORD, "", "", ROOM, true);
         final MatrixConnection imported = checks.signIn(BOARD, "First", SERVER, SENDER,
             "", "DEDICATED", "imported-token", ROOM, true)) {
      assertThat(fresh.profile().device()).isNotEqualTo(saved.device());
      for (final MatrixConnection replacement : new MatrixConnection[]{fresh, imported}) {
        assertThatIllegalArgumentException().isThrownBy(() ->
            sessions.install(BOARD, replacement, access -> false)).withMessageContaining("encrypted");
      }
    }
    verify(login).retire("https://intranet:8448/chat", "new-token");
    verify(login).retire(any(), any());
    assertThat(repository.list(BOARD)).containsExactly(saved);
  }

  @Test
  void restoresConsentAfterFailedSaveAndRejectsAStaleRoomCheck() throws IOException {
    response = new Reply("PLAIN", null);
    final MatrixConnection first = connections.signIn(BOARD, "First", SERVER, SENDER,
        "", "ADVANCED", "private-token", ROOM, true);
    assertThatThrownBy(() -> sessions.install(BOARD, first, access -> {
      throw new IOException("Destination unavailable");
    })).isInstanceOf(IOException.class);
    assertThat(sessions.list(BOARD)).isEmpty();
    sessions.install(BOARD, first, access -> false);
    final UUID id = sessions.list(BOARD).getFirst().id();
    final MatrixRoute second = new MatrixRoute(BOARD, id, "!second:test");
    final MatrixConnection checked = connections.reuse(second, true);
    assertThatThrownBy(() -> sessions.install(BOARD, checked, access -> {
      throw new IOException("Destination unavailable");
    })).isInstanceOf(IOException.class);
    assertThat(repository.load(BOARD, id).plainRooms()).containsExactly(ROOM);
    sessions.install(BOARD, checked, access -> false);
    assertThat(repository.load(BOARD, id).plainRooms()).containsExactly(ROOM, second.room());
    assertThatIllegalArgumentException().isThrownBy(() ->
        sessions.install(BOARD, checked, access -> false)).withMessageContaining("changed");
  }

  @Test
  void distinguishesSetupFailuresAndRejectsUnsafeUrlsBeforeInvokingLogin() {
    for (final String server : new String[]{"http://local", "https://user@host", "https://host:0",
        "https://host/?token", "https://host/../path", "https://host/#fragment"}) {
      assertThatIllegalArgumentException().isThrownBy(() -> connections.signIn(BOARD, "First",
          server, SENDER, PASSWORD, "", "", ROOM, false)).withMessageContaining("HTTPS");
    }
    response = new Reply("NODE", null);
    assertThatIllegalArgumentException().isThrownBy(() -> connections.signIn(BOARD, "First",
        SERVER, SENDER, PASSWORD, "", "", ROOM, false)).withMessageContaining("Node.js");
    response = new Reply("SDK", null);
    assertThatIllegalArgumentException().isThrownBy(() -> connections.signIn(BOARD, "First",
        SERVER, SENDER, PASSWORD, "", "", ROOM, false)).withMessageContaining("0.8.0");
  }
}
