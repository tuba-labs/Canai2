package org.tubalabs.canai.integration.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.node.LocalNodeProbe;
import org.tubalabs.canai.integration.node.NodeTools;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixNodeSelection;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRuntimeCheck;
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
    final JsonMapper json = JsonMapper.builder().build();
    final MatrixNodeSelection selection = new MatrixNodeSelection(runtime, json);
    final MatrixProcess helper = new MatrixProcess(runtime, json, selection);
    final MatrixSdkStorage storage = new MatrixSdkStorage(runtime, helper, selection,
        new LocalNodeProbe());
    final Optional<NodeTools> existing = storage.existing(root);
    assertThat(existing).isPresent();
    final Path sdk = root.resolve("notifications/matrix/sdk");
    final Path workspace = Path.of("target/matrix").toAbsolutePath();
    assertThat(storage.publish(workspace, root, existing)).isEqualTo(MatrixRuntimeCheck.READY);
    assertThat(selection.command(sdk)).isEqualTo(existing.get().executable().toString());
    assertThat(helper.loads(sdk)).isTrue();
    Files.writeString(sdk.resolve("index.js"), "module.exports = {};");
    assertThat(helper.loads(sdk)).isFalse();
    assertThat(storage.publish(workspace, root, existing)).isEqualTo(MatrixRuntimeCheck.READY);
    assertThat(selection.command(sdk)).isEqualTo(existing.get().executable().toString());
    assertThat(helper.loads(sdk)).isTrue();
    assertThat(sessions.list("first")).containsExactly(original);
  }

  @Test
  void installsManagedNodeAndReloadsItAfterRestart(@TempDir Path root) throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final JsonMapper json = JsonMapper.builder().build();
    final MatrixNodeSelection selection = new MatrixNodeSelection(runtime, json);
    final MatrixProcess helper = new MatrixProcess(runtime, json, selection);
    final MatrixSdkStorage storage = new MatrixSdkStorage(runtime, helper, selection,
        new LocalNodeProbe());
    final Path workspace = Path.of("target/matrix").toAbsolutePath();
    assertThat(storage.publish(workspace, root, Optional.empty()))
        .isEqualTo(MatrixRuntimeCheck.READY);
    final MatrixNodeSelection reopened = new MatrixNodeSelection(runtime, json);
    final Path node = Path.of(reopened.command(reopened.sdk()));
    assertThat(node.startsWith(root.resolve("notifications/matrix"))).isTrue();
    assertThat(storage.existing(root).orElseThrow().executable()).isEqualTo(node);
    final MatrixProcess restarted = new MatrixProcess(runtime, json, reopened);
    assertThat(restarted.loads(reopened.sdk())).isTrue();
    final MatrixSdkStorage failed = new MatrixSdkStorage(runtime, sdk -> false, reopened,
        new LocalNodeProbe());
    assertThat(failed.publish(workspace, root, new LocalNodeProbe().find(root)))
        .isEqualTo(MatrixRuntimeCheck.NATIVE_LOAD);
    assertThat(reopened.command(reopened.sdk())).isEqualTo(node.toString());
    assertThat(restarted.loads(reopened.sdk())).isTrue();
  }
}
