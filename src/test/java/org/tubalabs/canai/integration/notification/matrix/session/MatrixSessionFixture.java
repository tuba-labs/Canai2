package org.tubalabs.canai.integration.notification.matrix.session;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

public final class MatrixSessionFixture {
  private MatrixSessionFixture() {
  }

  public static MatrixSessions sessions(CanaiRuntimeDirectory runtime) {
    return new MatrixSessions(new MatrixSessionRepository(runtime, JsonMapper.builder().build()));
  }
}
