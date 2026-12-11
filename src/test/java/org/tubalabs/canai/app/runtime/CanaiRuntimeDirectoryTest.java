package org.tubalabs.canai.app.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanaiRuntimeDirectoryTest {
  @TempDir
  Path temporaryDirectory;

  @Test
  void usesOverriddenRuntimeDirectory() {
    final Path home = temporaryDirectory.resolve("home");
    final Path override = temporaryDirectory.resolve("Canai runtime").resolve("data");
    final CanaiRuntimeDirectory runtimeDirectory =
        new CanaiRuntimeDirectory(home.toString(), override.toString());

    assertThat(runtimeDirectory.path()).isEqualTo(override);
    assertThat(home.resolve(".canai")).doesNotExist();
  }
}
