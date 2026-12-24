package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixConnection;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixConnections;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;

@Component
@RequiredArgsConstructor
final class MatrixDestinationForm {
  private final NotificationSettings settings;
  private final MatrixConnections connections;

  String save(String board, Destination item, Optional<UUID> revision, Map<String, String> fields,
      boolean connect) throws IOException {
    final String session = fields.getOrDefault("matrixSession", "");
    final String room = fields.getOrDefault("room", "").strip();
    if (connect || !session.isEmpty() && !room.isEmpty()) {
      return connect(board, item, revision, fields, session);
    }
    final Access access = retainedOrManual(board, item.id(), fields).toBuilder()
        .trustAllDevices("on".equals(fields.get("trustAllDevices"))).build();
    settings.save(board, item, revision, access, fields.containsKey("clear"));
    return "Destination saved.";
  }

  private String connect(String board, Destination item, Optional<UUID> revision,
      Map<String, String> fields, String session) throws IOException {
    if (board.isEmpty() || !item.provider().equals(MatrixAddress.PROVIDER) || session.isEmpty()) {
      throw new InvalidSetting("matrixSession", "Choose a Matrix sender in Board settings.");
    }
    final String room = fields.getOrDefault("room", "").strip();
    settings.validateDestination(board, item, revision);
    final boolean plain = fields.containsKey("allowPlain");
    final MatrixConnection connection;
    if (session.equals("password") || session.equals("token")) {
      final boolean password = session.equals("password");
      final String secret = fields.getOrDefault(password ? "matrixPassword" : "accessToken", "");
      if (secret.isEmpty() || item.name().contains(secret) || item.canaiUrl().contains(secret)) {
        final String field = secret.isEmpty() ? (password ? "matrixPassword" : "accessToken")
            : item.name().contains(secret) ? "name" : "canaiUrl";
        throw new InvalidSetting(field, "Enter credentials only in the private sign-in field.");
      }
      connection = connections.signIn(board, item.name(), fields.getOrDefault("homeserver", ""),
          fields.getOrDefault("sender", ""), password ? secret : "",
          password ? "" : fields.getOrDefault("device", ""), password ? "" : secret, room, plain);
    } else {
      connection = connections.reuse(new MatrixRoute(board, MatrixRoute.identifier(session), room),
          plain);
    }
    try (connection) {
      final boolean trustAllDevices = "on".equals(fields.get("trustAllDevices"));
      settings.connect(board, item, revision, connection, trustAllDevices);
      return connection.notice(trustAllDevices);
    }
  }

  private Access retainedOrManual(String board, UUID destination, Map<String, String> fields)
      throws IOException {
    final String session = fields.getOrDefault("matrixSession", "");
    final String room = fields.getOrDefault("room", "").strip();
    if (session.isEmpty()) {
      final Access manual = MatrixAddress.input(fields.getOrDefault("homeserver", ""),
          fields.getOrDefault("sender", ""), fields.getOrDefault("device", ""), room);
      if (manual.address().isEmpty() && fields.containsKey("matrixSession")
          && settings.list(board).stream().anyMatch(view ->
              view.destination().id().equals(destination) && view.matrixSession().isPresent())) {
        throw new InvalidSetting("homeserver",
            "Enter the full route to switch to a manual device.");
      }
      return manual;
    }
    final UUID id = MatrixRoute.identifier(session);
    if (room.isEmpty() && settings.list(board).stream()
        .anyMatch(view -> view.destination().id().equals(destination)
            && view.matrixSession().filter(id::equals).isPresent())) {
      return new Access("", "");
    }
    throw new InvalidSetting("room", "Enter the Matrix room ID for this sender.");
  }

}
