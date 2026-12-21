package org.tubalabs.canai.integration.notification.matrix.session;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Path;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityLogin;

public final class MatrixSessionFixture {
  private MatrixSessionFixture() {
  }

  public static MatrixSessions sessions(CanaiRuntimeDirectory runtime) {
    return new MatrixSessions(new MatrixSessionRepository(runtime, JsonMapper.builder().build()));
  }

  public static MatrixConnections connections(CanaiRuntimeDirectory runtime) {
    return new MatrixConnections(new MatrixSessionRepository(runtime, JsonMapper.builder().build()),
        new TrixnityLogin());
  }

  public static void manual(CanaiRuntimeDirectory runtime, MatrixSessionInput input)
      throws IOException {
    final MatrixStorage storage = new MatrixStorage(runtime.path(), true);
    final MatrixPrivateFiles files = new MatrixPrivateFiles(storage, JsonMapper.builder().build());
    final MatrixSessionDbo row = input.create("team");
    final Path path = storage.root().resolve("device-" + row.device() + ".json");
    files.save(path, new MatrixManualDbo(row.homeserver(), row.sender(), row.device(),
        row.accessToken(), row.passphrase(), row.trusted(), row.plainRooms()));
  }
}
