package org.tubalabs.canai.integration.path;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExecutablePathTest {
  @Test
  void findsWindowsLaunchersAndIgnoresDirectories(@TempDir Path root) throws IOException {
    final Path bin = Files.createDirectory(root.resolve("bin with spaces"));
    Files.createFile(bin.resolve("claude.cmd"));
    Files.createFile(bin.resolve("copilot.ps1"));
    Files.createFile(bin.resolve("gemini.tool"));
    Files.createDirectory(bin.resolve("opencode.exe"));
    final String searchPath = root + File.pathSeparator + "\"" + bin + "\"";
    final ExecutablePath path = new ExecutablePath(searchPath, ".EXE;.TOOL", true);

    assertThat(path.contains("claude")).isTrue();
    assertThat(path.contains("copilot")).isTrue();
    assertThat(path.contains("gemini")).isTrue();
    assertThat(path.contains("opencode")).isFalse();
  }

  @Test
  void findsAnExactExecutableName() {
    final String executable = System.getProperty("os.name").startsWith("Windows")
        ? "java.exe" : "java";
    final Path bin = Path.of(System.getProperty("java.home"), "bin");
    final ExecutablePath path = new ExecutablePath(bin.toString(), null, false);

    assertThat(path.contains(executable)).isTrue();
    assertThat(path.contains("absent-canai-tool")).isFalse();
  }

  @Test
  void recognizesTheCursorLauncherAlias(@TempDir Path bin) throws IOException {
    Files.createFile(bin.resolve("agent.exe"));
    final ExecutablePath path = new ExecutablePath(bin.toString(), null, true);
    final PathTool cursor = new PathToolConfiguration(path).cursorPathTool();

    assertThat(cursor.isAvailable()).isTrue();
    assertThat(cursor.version()).isEmpty();
  }
}
