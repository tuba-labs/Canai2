package org.tubalabs.canai.integration.notification.matrix.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.matrix.MatrixSdkVerifier;

class MatrixSdkStorageTest {
  @Test
  void rejectsAgentSuppliedCodeBeforeLoadingAndRechecksProtectedRoot(@TempDir Path runtime,
      @TempDir Path workspace) throws IOException {
    final Path root = new MatrixStorage(runtime, true).root();
    final Path device = Files.writeString(root.resolve("device-ONE.json"), "private fixture");
    final MatrixSdkVerifier verifier = mock(MatrixSdkVerifier.class);
    final MatrixSdkStorage storage = new MatrixSdkStorage(
        new CanaiRuntimeDirectory("", runtime.toString()), verifier);
    final Path module = Files.createDirectories(
        workspace.resolve("node_modules/@matrix-org/matrix-sdk-crypto-nodejs"));
    Files.writeString(module.resolve("package.json"), "{\"version\":\"0.8.0\"}");
    Files.writeString(module.resolve("index.js"), "throw Error()");
    Files.writeString(module.resolve("matrix-sdk-crypto.win32-x64-msvc.node"), "fake");
    assertThat(storage.publish(workspace)).isFalse();
    assertThat(root.resolve("sdk")).doesNotExist();
    Files.createDirectory(root.resolve(".git"));
    assertThatThrownBy(storage::prepare).isInstanceOf(IOException.class);
    assertThatThrownBy(() -> storage.publish(workspace)).isInstanceOf(IOException.class);
    verifyNoInteractions(verifier);
    assertThat(Files.readString(device)).isEqualTo("private fixture");
  }
}
