package org.tubalabs.canai.integration.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.integration.notification.NotificationProvider.Status;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceStorage;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixNodeSelection;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionFixture;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityClients;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityRooms;

@Tag("manual-integration")
class MatrixIT {
  @Test
  void encryptedTestPublicationAndReply() throws Exception {
    if (System.getenv("CANAI_MATRIX_TEST_READER_TOKEN") != null) {
      MatrixLiveScenario.run(false);
      return;
    }
    final String runtime = System.getenv("CANAI_MATRIX_TEST_RUNTIME");
    assertThat(runtime).as("Dedicated non-production runtime required").isNotBlank();
    final CanaiRuntimeDirectory directory = new CanaiRuntimeDirectory("", runtime);
    final Access access = access();
    final MatrixProvider provider = provider(directory);
    final Notification test = new Notification(Event.TEST, "Canai test notification", "Test",
        "Encrypted delivery check", Optional.empty(), Optional.empty());
    verify(provider.send(access, UUID.randomUUID(), test, Optional.empty()));
    final Optional<URI> url = Optional.of(URI.create("https://example.org/canai-test"));
    final Notification post = new Notification(Event.PUBLICATION, "Canai sample", "In testing",
        "Public excerpt", url, Optional.empty());
    final UUID key = UUID.randomUUID();
    final Result root = provider.send(access, key, post, Optional.empty());
    verify(root);
    final MatrixProvider restarted = provider(directory);
    assertThat(restarted.send(access, key, post, Optional.empty())).isEqualTo(root);
    final Notification update = new Notification(Event.APPROVAL, "Canai sample", "Approved",
        "Public excerpt", url, Optional.empty());
    final Result reply = restarted.send(access, UUID.randomUUID(), update, root.messageId());
    verify(reply);
    assertThat(reply.messageId()).isNotEqualTo(root.messageId());
  }

  private static Access access() {
    final String board = System.getenv("CANAI_MATRIX_TEST_BOARD");
    final String room = System.getenv("CANAI_MATRIX_TEST_ROOM");
    if (board != null) {
      return new MatrixRoute(board, UUID.fromString(System.getenv("CANAI_MATRIX_TEST_SESSION")),
          room).access();
    }
    return MatrixAddress.input(System.getenv("CANAI_MATRIX_TEST_SERVER"),
        System.getenv("CANAI_MATRIX_TEST_SENDER"), System.getenv("CANAI_MATRIX_TEST_DEVICE"), room);
  }

  private static MatrixProvider provider(CanaiRuntimeDirectory directory) {
    final JsonMapper json = JsonMapper.builder().findAndAddModules().build();
    final MatrixProcess legacy = new MatrixProcess(directory, json,
        new MatrixNodeSelection(directory, json));
    final MatrixTransport transport = new MatrixTransport(new MatrixDeviceStorage(directory, json),
        new TrixnityRooms(new TrixnityClients()), legacy);
    return new MatrixProvider(transport, MatrixSessionFixture.sessions(directory));
  }

  private static void verify(Result sent) {
    assertThat(sent.status()).as("Matrix result %s", sent.feedback()).isEqualTo(Status.DELIVERED);
    assertThat(sent.feedback()).contains(DeliveryFeedback.ENCRYPTED);
    assertThat(sent.messageId()).isPresent();
  }
}
