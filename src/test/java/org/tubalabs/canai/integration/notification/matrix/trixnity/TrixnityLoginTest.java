package org.tubalabs.canai.integration.notification.matrix.trixnity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver.CREATE;
import static org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver.ENCRYPTION;
import static org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver.JOIN;
import static org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver.PASSWORD;
import static org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver.STATE;
import static org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver.TOKEN;
import static org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver.WHO;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Credentials;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Reply;

@ExtendWith(OutputCaptureExtension.class)
class TrixnityLoginTest {
  private static final String ROOM = "!one:test";
  private static final String BEARER = "Bearer " + TOKEN;
  @TempDir
  Path root;
  private MatrixHomeserver server;

  @BeforeEach
  void start() throws IOException {
    server = new MatrixHomeserver();
  }

  @AfterEach
  void stop(CapturedOutput output) {
    server.close();
    assertThat(output.getAll()).doesNotContain(PASSWORD.strip(), TOKEN, "private-response");
  }

  @Test
  void passwordLoginUsesDedicatedDeviceAndOnlyTheSelectedRoom() {
    server.state = state(ENCRYPTION);
    final Reply result = password();
    assertThat(server.calls).containsExactly("GET login", "POST login", WHO, STATE);
    assertThat(server.authorization).containsExactly(null, null, BEARER, BEARER);
    assertThat(server.submitted.path("password").asText()).isEqualTo(PASSWORD);
    assertThat(server.submitted.path("device_id").asText()).isEqualTo("DEVICE");
    assertThat(server.submitted.path("initial_device_display_name").asText())
        .isEqualTo("Canai notifications");
    assertThat(server.submitted.path("type").asText()).isEqualTo("m.login.password");
    assertThat(server.submitted.at("/identifier/type").asText()).isEqualTo("m.id.user");
    assertThat(server.submitted.at("/identifier/user").asText()).isEqualTo("@bot:test");
    assertThat(result.code()).isEqualTo("ENCRYPTED");
    assertThat(result.accessToken()).isEqualTo(TOKEN);
    assertThat(result.toString()).doesNotContain(PASSWORD, TOKEN);
  }

  @Test
  void tokenCheckAndPlainConsentNeverStartOrRetireADevice() {
    assertThat(server.login.check(root, token(server.url(), "")).code()).isEqualTo("IDENTIFIED");
    assertThat(server.calls).containsExactly(WHO);
    assertThat(server.login.check(root, new Credentials(server.url(), "@bot:test", "DEVICE",
        "", TOKEN, ROOM, false)).code()).isEqualTo("CONSENT");
    assertThat(token().code()).isEqualTo("PLAIN");
    assertThat(server.calls).containsExactly(WHO, WHO, STATE, WHO, STATE);
    assertThat(server.authorization).containsOnly(BEARER);
  }

  @Test
  void rejectedPasswordOrUnsupportedFlowLeavesNoSessionToRetire() {
    server.methods = "{\"flows\":[{\"type\":\"m.login.sso\"}]}";
    assertThat(password().code()).isEqualTo("UNSUPPORTED");
    assertThat(server.calls).containsExactly("GET login");
    server.methods = "{\"flows\":[{\"type\":\"m.login.password\"}]}";
    server.fail = "POST login";
    server.status = 403;
    assertThat(password().code()).isEqualTo("PASSWORD");
    assertThat(server.calls).containsExactly("GET login", "GET login", "POST login");
  }

  @Test
  void checksBothIdentitiesAndRetiresOnlyTheNewToken() {
    for (final String identity : List.of(server.identity.replace("bot", "other"),
        server.identity.replace("DEVICE", "OTHER"), "{\"user_id\":\"@bot:test\"}")) {
      server.identity = identity;
      assertThat(token().code()).isEqualTo("IDENTITY");
      assertThat(password().code()).isEqualTo("IDENTITY");
      assertThat(server.calls).containsExactly(WHO, "GET login", "POST login", WHO, "POST logout");
      assertThat(server.authorization.getLast()).isEqualTo(BEARER);
      server.calls.clear();
    }
    server.issued = server.issued.replace("DEVICE", "OTHER");
    assertThat(password().code()).isEqualTo("IDENTITY");
    assertThat(server.calls).containsExactly("GET login", "POST login", "POST logout");
  }

  @Test
  void classifiesRoomFailuresWithoutDisclosingBodiesOrSending() {
    Map.of(401, "AUTH", 403, "DENIED", 404, "UNKNOWN_ROOM", 429, "LIMIT", 502, "NETWORK")
        .forEach((status, expected) -> {
          server.rejectState(status);
          final Reply result = token();
          assertThat(result.code()).isEqualTo(expected);
          assertThatIllegalArgumentException().isThrownBy(result::requireSuccess)
              .withMessageNotContaining("private-response").withMessageNotContaining(TOKEN)
              .withMessageNotContaining(PASSWORD.strip()).withNoCause();
        });
    server.fail = WHO;
    server.status = 403;
    assertThat(token().code()).isEqualTo("AUTH");
    server.fail = null;
    server.state = state().replace("join", "invite");
    assertThat(token().code()).isEqualTo("MEMBERSHIP");
    server.state = state().replace("!one:test", "!other:test");
    assertThat(token().code()).isEqualTo("ROOM");
    assertThat(server.calls).containsOnly(WHO, STATE);
  }

  @Test
  void eventSpecificPowerAndEncryptionMustMatch() {
    final String power = """
        {"type":"m.room.power_levels","state_key":"","content":{"users_default":10,
        "events_default":50,"users":{"@bot:test":20},"events":{"m.room.encrypted":20}}}
        """;
    server.state = state(power);
    assertThat(token().code()).isEqualTo("PERMISSION");
    server.state = state(power, ENCRYPTION);
    assertThat(token().code()).isEqualTo("ENCRYPTED");
    server.state = state(power.replace("encrypted", "message"), ENCRYPTION);
    assertThat(token().code()).isEqualTo("PERMISSION");
    server.state = state(power.replace("encrypted", "message"));
    assertThat(token().code()).isEqualTo("PLAIN");
    server.state = state(ENCRYPTION.replace("algorithm", "missing"));
    assertThat(token().code()).isEqualTo("ENCRYPTION");
    server.state = state(ENCRYPTION.replace("m.megolm.v1.aes-sha2", "unsupported"));
    assertThat(token().code()).isEqualTo("ENCRYPTION");
    assertThat(server.calls).containsOnly(WHO, STATE);
  }

  @Test
  void retiresFailedPasswordLoginEvenWhenRoomRequiresConsent() {
    assertThat(password().code()).isEqualTo("CONSENT");
    assertThat(server.calls).containsExactly("GET login", "POST login", WHO, STATE, "POST logout");
    assertThat(server.authorization.getLast()).isEqualTo(BEARER);
  }

  @Test
  void invalidRoomIdentifiersNeverReachTheServer() {
    for (final String room : List.of("#alias:test", "!bad/../other:test", "!")) {
      assertThat(server.login.check(root, token(server.url(), room)).code())
          .isEqualTo("UNKNOWN_ROOM");
    }
    assertThat(server.calls).isEmpty();
  }

  @Test
  void rejectsUntrustedIssuerHostnameMismatchAndCredentialBearingRedirects() {
    assertThat(new TrixnityLogin().check(root, token(server.url(), ROOM)).code()).isEqualTo("TLS");
    final String wrong = server.url().replace("localhost", "127.0.0.1");
    assertThat(server.login.check(root, token(wrong, ROOM)).code()).isEqualTo("TLS");
    assertThat(server.calls).isEmpty();
    server.fail = "POST login";
    server.status = 307;
    assertThat(password().code()).isEqualTo("REDIRECT");
    server.fail = WHO;
    server.status = 302;
    assertThat(token().code()).isEqualTo("REDIRECT");
    assertThat(server.calls).containsExactly("GET login", "POST login", WHO);
  }

  private Reply password() {
    return server.login.check(root, new Credentials(server.url(), "@bot:test", "DEVICE",
        PASSWORD, "", ROOM, false));
  }

  private Reply token() {
    return server.login.check(root, token(server.url(), ROOM));
  }

  private Credentials token(String url, String room) {
    return new Credentials(url, "@bot:test", "DEVICE", "", TOKEN, room, true);
  }

  private String state(String... extra) {
    return "[" + CREATE + "," + JOIN + (extra.length == 0 ? "" : "," + String.join(",", extra))
        + "]";
  }
}
