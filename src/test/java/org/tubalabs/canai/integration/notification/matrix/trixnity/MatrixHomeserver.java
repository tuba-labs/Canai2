package org.tubalabs.canai.integration.notification.matrix.trixnity;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin;

/** One accessible room behind a private CA. All other paths fail and stay visible in calls. */
public final class MatrixHomeserver implements AutoCloseable {
  static final String PREFIX = "/chat/api-v3/_matrix/client/v3/";
  static final String STATE = "GET rooms/!one:test/state";
  static final String WHO = "GET account/whoami";
  static final String TOKEN = "fixture-token";
  static final String PASSWORD = " fixture password ";
  static final String OWNER = "\"user_id\":\"@bot:test\",\"device_id\":\"DEVICE\"";
  static final String CREATE = """
      {"type":"m.room.create","state_key":"","room_id":"!one:test","content":{}}
      """;
  static final String JOIN = """
      {"type":"m.room.member","state_key":"@bot:test","content":{"membership":"join"}}
      """;
  static final String ENCRYPTION = """
      {"type":"m.room.encryption","state_key":"","content":{"algorithm":"m.megolm.v1.aes-sha2"}}
      """;
  private final HttpsServer server;
  public final MatrixLogin login;
  final List<String> calls = new CopyOnWriteArrayList<>();
  final List<String> authorization = new CopyOnWriteArrayList<>();
  volatile String methods = "{\"flows\":[{\"type\":\"m.login.password\"}]}";
  volatile String identity = "{" + OWNER + "}";
  volatile String issued = "{" + OWNER + ",\"access_token\":\"" + TOKEN + "\"}";
  volatile String state = "[" + CREATE + "," + JOIN + "]";
  volatile String fail;
  volatile int status;
  volatile JsonNode submitted;

  public MatrixHomeserver() throws IOException {
    final HeldCertificate ca = new HeldCertificate.Builder().certificateAuthority(0).build();
    final HeldCertificate site = new HeldCertificate.Builder().addSubjectAlternativeName("localhost")
        .signedBy(ca).build();
    final HandshakeCertificates tls = new HandshakeCertificates.Builder()
        .heldCertificate(site, ca.certificate()).build();
    login = new TrixnityLogin(new HandshakeCertificates.Builder()
        .addTrustedCertificate(ca.certificate()).build().sslContext());
    server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setHttpsConfigurator(new HttpsConfigurator(tls.sslContext()));
    server.createContext("/", this::respond);
    server.start();
  }

  public String url() {
    return "https://localhost:" + server.getAddress().getPort() + "/chat/api-v3";
  }

  public void rejectState(int status) {
    this.status = status;
    fail = STATE;
  }

  public void leaveRoom() {
    fail = null;
    state = "[" + CREATE + "]";
  }

  public List<String> requests() {
    return List.copyOf(calls);
  }

  public boolean usedToken(String token) {
    return authorization.getLast().equals("Bearer " + token);
  }

  private void respond(HttpExchange request) throws IOException {
    try (request) {
      final String path = request.getRequestURI().getPath();
      final String call = request.getRequestMethod() + " "
          + (path.startsWith(PREFIX) ? path.substring(PREFIX.length()) : path);
      calls.add(call);
      authorization.add(request.getRequestHeaders().getFirst("Authorization"));
      if ("POST login".equals(call)) {
        submitted = JsonMapper.builder().build().readTree(request.getRequestBody());
      }
      if (call.equals(fail)) {
        request.getResponseHeaders().add("Location", url() + "/redirect");
        send(request, status, """
            {"errcode":"M_PRIVATE","error":"private-response fixture-token fixture password "}
            """);
        return;
      }
      final String body = switch (call) {
        case "GET login" -> methods;
        case "POST login" -> issued;
        case WHO -> identity;
        case STATE -> state;
        case "POST logout" -> "{}";
        default -> null;
      };
      if (body == null) {
        send(request, 403, "{}");
      } else {
        send(request, 200, body);
      }
    }
  }

  private static void send(HttpExchange request, int status, String body) throws IOException {
    final byte[] bytes = body.getBytes(UTF_8);
    request.getResponseHeaders().add("Content-Type", "application/json");
    request.sendResponseHeaders(status, bytes.length);
    request.getResponseBody().write(bytes);
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
