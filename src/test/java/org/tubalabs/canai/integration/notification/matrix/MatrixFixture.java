package org.tubalabs.canai.integration.notification.matrix;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.matrix.MatrixClient.Response;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceStorage;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixNodeSelection;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityRooms;

public final class MatrixFixture {
  private final JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
  public final List<Call> calls = new ArrayList<>();

  public NotificationProvider provider(CanaiRuntimeDirectory runtime, MatrixSessions sessions,
      TrixnityRooms rooms) {
    return new MatrixProvider(transport(runtime, rooms), sessions);
  }

  MatrixTransport transport(CanaiRuntimeDirectory runtime, TrixnityRooms rooms) {
    final MatrixProcess legacy = new MatrixProcess(runtime, mapper,
        new MatrixNodeSelection(runtime, mapper));
    return new MatrixTransport(new MatrixDeviceStorage(runtime, mapper), rooms, legacy);
  }

  public NotificationProvider provider(MatrixSessions sessions) {
    return new MatrixProvider(request -> {
      try {
        calls.add(new Call(request.directory(), request.parent(), request.transaction(),
            mapper.writeValueAsString(request)));
      } catch (final JsonProcessingException failure) {
        throw new AssertionError(failure);
      }
      return new Response("ENCRYPTED", "$event" + calls.size(), 0);
    }, sessions);
  }

  public record Call(Optional<Path> directory, Optional<String> parent, UUID transaction,
                     String payload) {
  }
}
