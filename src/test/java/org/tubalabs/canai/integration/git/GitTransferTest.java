package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.tools.ProgressReporter;

class GitTransferTest {
  @Test
  void reportsStagePercentAndSizeWithoutForwardingRemoteOutput() {
    final List<String> updates = new ArrayList<>();
    final GitTransferOutput output = new GitTransferOutput("source repository",
        (percent, text) -> updates.add(percent.orElseThrow() + " " + text));
    output.read(bytes("Cloning into '/private/path'...\n"
        + "remote: Counting objects:  20% (1/5)\r"
        + "remote: " + "secret".repeat(1000) + "\n"
        + "Receiving objects:  56% (56/100), 322.61 MiB | 9.20 MiB/s\r"
        + "Receiving objects:  57% (57/100), unauthorized data\r"
        + "Resolving deltas: 100% (22/22), done.\nUpdating files:  80% (8/10)"));
    assertThat(updates).containsExactly(
        "20 Counting objects · source repository",
        "56 Receiving objects · source repository · 322.61 MiB",
        "57 Receiving objects · source repository",
        "100 Resolving deltas · source repository",
        "80 Updating files · source repository");
  }

  @Test
  @Timeout(5)
  void moreOutputExtendsTheWaitEvenWhenTheFirstWaitExpired() throws Exception {
    final Process process = mock(Process.class);
    final GitTransferOutput output = mock(GitTransferOutput.class);
    when(process.isAlive()).thenReturn(true, true, false);
    when(output.silentNanos()).thenReturn(0L, Duration.ofSeconds(10).toNanos());
    GitTransfer.CLONE.await(process, output);
    verify(process).waitFor(Duration.ofMinutes(3).toNanos(), TimeUnit.NANOSECONDS);
    verify(process).waitFor(Duration.ofSeconds(170).toNanos(), TimeUnit.NANOSECONDS);
  }

  @Test
  @Timeout(5)
  void workspaceProgressExtendsTheTransferBeyondTheIdleLimit() throws Exception {
    final AtomicLong elapsed = new AtomicLong();
    final GitTransferOutput output = new GitTransferOutput("local checkout",
        ProgressReporter.NONE, elapsed::get);
    final Process process = mock(Process.class);
    when(process.getErrorStream()).thenReturn(InputStream.nullInputStream());
    final long minute = Duration.ofMinutes(1).toNanos();
    when(process.isAlive()).thenAnswer(call -> elapsed.get() < 5 * minute);
    when(process.waitFor(anyLong(), eq(TimeUnit.NANOSECONDS))).thenAnswer(call -> {
      final long now = elapsed.addAndGet(call.getArgument(0, Long.class));
      if (now % minute == 0) {
        output.read(bytes("Receiving objects: 20% (1/5)\n"));
      }
      return now >= 5 * minute;
    });

    GitTransfer.WORKSPACE.await(process, output);

    assertThat(elapsed.get()).isEqualTo(5 * minute);
    assertThat(output.silentNanos()).isZero();
  }

  @Test
  void anIdleTransferTimesOutWithoutNeedingALiveRemote() throws Exception {
    final Process process = mock(Process.class);
    final GitTransferOutput output = mock(GitTransferOutput.class);
    when(output.silentNanos()).thenReturn(Duration.ofMinutes(3).toNanos());
    when(process.isAlive()).thenReturn(true);
    assertThatThrownBy(() -> GitTransfer.CLONE.await(process, output))
        .isInstanceOf(GitCheckoutException.class)
        .hasMessageContaining("stopped reporting progress").hasMessageContaining("3 minutes");
  }

  @Test
  void reportsActionableTransferErrorsWithoutPassingAlongStderr() throws Exception {
    final Process process = mock(Process.class);
    when(process.getErrorStream()).thenReturn(bytes("fatal: secret: No space left on device"));
    when(process.isAlive()).thenReturn(true, false);
    when(process.waitFor(anyLong(), eq(TimeUnit.NANOSECONDS))).thenReturn(true);
    when(process.exitValue()).thenReturn(128);
    final GitTransferOutput output = new GitTransferOutput("board history", ProgressReporter.NONE);
    assertThatThrownBy(() -> GitTransfer.BOARD.await(process, output))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("board history")
        .hasMessageContaining("Free up space").hasMessageNotContaining("secret");
  }

  private static ByteArrayInputStream bytes(String value) {
    return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
  }
}
