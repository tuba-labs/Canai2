package org.tubalabs.canai.integration.notification.matrix;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixConnection;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixTrust;
import org.tubalabs.canai.integration.notification.matrix.trixnity.LiveRecipient;
import org.tubalabs.canai.integration.notification.matrix.trixnity.RecipientDevice;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityClients;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityRooms;

/** Test-only entry point for the executable JAR's PropertiesLauncher. */
public final class MatrixLiveScenario {
  private static final String BOARD = "fixture";
  private static final Optional<URI> LINK = Optional.of(URI.create("https://example.org/canai-test"));
  private static final Notification POST = new Notification(Event.PUBLICATION, "Canai sample",
      "In testing", "Public excerpt", LINK, Optional.empty());
  private final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", setting("RUNTIME"));
  private final MatrixSessions sessions = MatrixSessionFixture.sessions(runtime);
  private final MatrixTransport transport = new MatrixFixture().transport(runtime,
      new TrixnityRooms(new TrixnityClients()));
  private final NotificationProvider provider = new MatrixProvider(transport, sessions);
  private final boolean trustAllDevices =
      Boolean.parseBoolean(System.getenv("CANAI_MATRIX_TEST_TRUST_ALL_DEVICES"));

  public static void main(String[] args) throws Exception {
    if (args.length == 0) {
      run(true);
    } else {
      new MatrixLiveScenario().resume(UUID.fromString(args[0]));
    }
  }

  static void run(boolean packaged) throws Exception {
    final String server = setting("SERVER");
    MatrixAddress.requireHomeserver(server);
    try (final LiveRecipient reader = new LiveRecipient(server, setting("READER_TOKEN"))) {
      reader.upload();
      final UUID transaction = UUID.randomUUID();
      new MatrixLiveScenario().publish(reader.getDevice(), transaction);
      if (packaged) {
        restart(transaction);
      } else {
        new MatrixLiveScenario().resume(transaction);
      }
      reader.verify(setting("ROOM"), setting("SENDER"), List.of(
          "Canai test notification · Test\nEncrypted delivery check",
          "Canai sample · In testing\nPublic excerpt\nhttps://example.org/canai-test",
          "Canai sample · Approved\nPublic excerpt\nhttps://example.org/canai-test"));
      System.out.println("Verified three encrypted messages and the approval reply.");
    }
  }

  private void publish(RecipientDevice reader, UUID transaction) throws Exception {
    require(sessions.list(BOARD).isEmpty(), "Use an empty test runtime");
    try (final MatrixConnection connection = MatrixSessionFixture.connections(runtime)
        .signIn(BOARD, "Sample", setting("SERVER"), setting("SENDER"), setting("PASSWORD"),
            "", "", setting("ROOM"), false)) {
      sessions.install(BOARD, connection, access -> true);
    }
    final MatrixRoute route = route();
    final DeliveryFeedback review = sessions.use(route, transport::refresh);
    require(review == DeliveryFeedback.ENCRYPTED, "Device review failed " + review);
    if (!trustAllDevices) {
      sessions.trust(route, new MatrixTrust(sessions.review(route).revision(), reader.getUser(),
          reader.getId(), reader.getFingerprint(), true));
    }
    final Access access = access(route);
    final Notification test = new Notification(Event.TEST, "Canai test notification", "Test",
        "Encrypted delivery check", Optional.empty(), Optional.empty());
    verified(provider.send(access, UUID.randomUUID(), test, Optional.empty()));
    final Result post = provider.send(access, transaction, POST, Optional.empty());
    if (Boolean.parseBoolean(System.getenv("CANAI_MATRIX_TEST_LOST_ACK"))) {
      require(post.status() == Status.RETRY && post.feedback().orElseThrow()
          == DeliveryFeedback.NETWORK, "Expected an interrupted publication response");
    } else {
      verified(post);
    }
  }

  private void resume(UUID transaction) throws Exception {
    final Access access = access(route());
    final String event = verified(provider.send(access, transaction, POST, Optional.empty()));
    final Notification approval = new Notification(Event.APPROVAL, "Canai sample", "Approved",
        "Public excerpt", LINK, Optional.empty());
    final String reply = verified(provider.send(access, UUID.randomUUID(), approval,
        Optional.of(event)));
    require(!event.equals(reply), "Missing approval");
    if (trustAllDevices) {
      require(sessions.list(BOARD).getFirst().devices() == 0, "Unexpected saved fingerprint");
    }
  }

  private Access access(MatrixRoute route) {
    return route.access().toBuilder().trustAllDevices(trustAllDevices).build();
  }

  private MatrixRoute route() throws Exception {
    return new MatrixRoute(BOARD, sessions.list(BOARD).getFirst().id(), setting("ROOM"));
  }

  private static void restart(UUID transaction) throws Exception {
    final ProcessBuilder child = new ProcessBuilder(
        ProcessHandle.current().info().command().orElseThrow(),
        "-Dloader.path=" + System.getProperty("loader.path"),
        "-Dloader.main=" + MatrixLiveScenario.class.getName(),
        "-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"),
        "-Duser.home=" + System.getProperty("user.home"),
        "-cp", System.getProperty("java.class.path"),
        "org.springframework.boot.loader.launch.PropertiesLauncher", transaction.toString());
    final String trust = System.getProperty("javax.net.ssl.trustStore");
    if (trust != null) {
      child.command().add(1, "-Djavax.net.ssl.trustStore=" + trust);
    }
    child.environment().remove("CANAI_MATRIX_TEST_PASSWORD");
    child.environment().remove("CANAI_MATRIX_TEST_READER_TOKEN");
    final Process restarted = child.inheritIO().start();
    try {
      require(restarted.waitFor() == 0, "Restart failed");
    } finally {
      if (restarted.isAlive()) {
        restarted.destroyForcibly().waitFor();
      }
    }
  }

  private static String verified(Result result) {
    require(result.status() == Status.DELIVERED && result.feedback().orElseThrow()
        == DeliveryFeedback.ENCRYPTED, "Matrix delivery failed " + result.feedback());
    return result.messageId().orElseThrow();
  }

  private static String setting(String name) {
    final String value = System.getenv("CANAI_MATRIX_TEST_" + name);
    require(value != null && !value.isBlank(), "Missing test setting " + name);
    return value;
  }

  private static void require(boolean condition, String message) {
    if (!condition) {
      throw new AssertionError(message);
    }
  }
}
