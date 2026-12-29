package org.tubalabs.canai.integration.ai.codex.windows;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase.PROCESS_INFORMATION;
import com.sun.jna.ptr.IntByReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.codex.FixtureCodex;

@EnabledOnOs(OS.WINDOWS)
class WindowsStartupTest {
  @Test
  void suspendedRootAlreadyBelongsToOnlyItsAssignedInvocation(@TempDir Path directory)
      throws Exception {
    final ProcessBuilder command = FixtureCodex.command("child", directory)
        .redirectError(ProcessBuilder.Redirect.DISCARD);
    try (final ChildHandles handles = new ChildHandles();
         final WindowsJob own = WindowsJob.create();
         final WindowsJob other = WindowsJob.create()) {
      final WindowsStartup startup = new WindowsStartup();
      handles.prepare(startup, command);
      final PROCESS_INFORMATION process = startup.launch(own, command);
      try {
        final IntByReference member = new IntByReference();
        assertThat(JobApi.API.isProcessInJob(process.hProcess, own.handle(), member)).isTrue();
        assertThat(member.getValue()).isNotZero();
        assertThat(JobApi.API.isProcessInJob(process.hProcess, other.handle(), member)).isTrue();
        assertThat(member.getValue()).isZero();
      } finally {
        Kernel32.INSTANCE.CloseHandle(process.hThread);
        Kernel32.INSTANCE.CloseHandle(process.hProcess);
      }
    }
  }

  @Test
  void passesTheConfiguredEnvironmentAndLiteralArguments(@TempDir Path directory)
      throws Exception {
    final Path output = directory.resolve("received");
    final List<String> arguments = List.of("plain", "two words", "C:\\a b\\", "", "a\\\"b",
        "key={name='Å',value=\"quoted\"}");
    final ProcessBuilder command = FixtureCodex.command("arguments", output)
        .directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
    command.command().addAll(arguments);
    command.environment().put("FIXTURE_VALUE", "Unicode å and spaces");
    final Process process = WindowsProcess.start(command, false);
    try {
      assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
      assertThat(process.exitValue()).isZero();
      assertThat(Files.readAllLines(output)).isEqualTo(arguments);
      assertThat(directory.resolve("inherited")).hasContent("Unicode å and spaces");
    } finally {
      process.destroyForcibly();
    }
  }
}
