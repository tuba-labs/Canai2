package org.tubalabs.canai.integration.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSdkStorage;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionInput;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;

@Tag("manual-integration")
class MatrixSdkIT {
  @Test
  void promotesAndLoadsPinnedRuntimeWithoutChangingSessions(@TempDir Path root) throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final MatrixSessions sessions = MatrixSessionFixture.sessions(runtime);
    sessions.create("first", new MatrixSessionInput("Sender", "https://matrix.test", "@bot:test",
        "ONE", "private-fixture", "", false, "", false));
    final MatrixSessions.View original = sessions.list("first").getFirst();
    final MatrixProcess helper = new MatrixProcess(runtime, JsonMapper.builder().build());
    final MatrixSdkStorage storage = new MatrixSdkStorage(runtime, helper);
    final Path sdk = root.resolve("notifications/matrix/sdk");
    final Path workspace = Path.of("target/matrix").toAbsolutePath();
    assertThat(storage.publish(workspace)).isTrue();
    assertThat(helper.loads(sdk)).isTrue();
    Files.writeString(sdk.resolve("index.js"), "module.exports = {};");
    assertThat(helper.loads(sdk)).isFalse();
    assertThat(storage.publish(workspace)).isTrue();
    assertThat(helper.loads(sdk)).isTrue();
    assertThat(sessions.list("first")).containsExactly(original);
  }
}
