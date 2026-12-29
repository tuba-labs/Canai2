package org.tubalabs.canai.integration.ai.codex.windows;

import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.API;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinError;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;

/** Retain process handles, never another job handle. Wait for termination after job close. */
@Slf4j
final class JobMembers implements AutoCloseable {
  private static final int BASIC_PROCESS_ID_LIST = 3;
  private static final Duration GRACE = Duration.ofMillis(1500);
  private final Map<Integer, HANDLE> members = new HashMap<>();

  void shutdown(HANDLE job) {
    if (!collect(job)) {
      return;
    }
    try {
      User32.INSTANCE.EnumWindows((window, ignored) -> {
        final IntByReference pid = new IntByReference();
        User32.INSTANCE.GetWindowThreadProcessId(window, pid);
        final HANDLE owner = members.get(pid.getValue());
        if (owner != null && Kernel32.INSTANCE.WaitForSingleObject(owner, 0)
            == WinError.WAIT_TIMEOUT) {
          User32.INSTANCE.PostMessage(window, WinUser.WM_CLOSE, null, null);
        }
        return true;
      }, null);
    } catch (final RuntimeException | LinkageError unavailable) {
      log.debug("Could not request graceful application shutdown", unavailable);
    }
    final long deadline = System.nanoTime() + GRACE.toNanos();
    try {
      // Include processes started during shutdown. The job itself covers even later arrivals.
      while (collect(job) && System.nanoTime() < deadline) {
        Thread.sleep(25);
      }
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  private boolean collect(HANDLE job) {
    // Two DWORD counts followed by a variable-length ULONG_PTR array.
    for (int capacity = 32; capacity <= 1_048_576; capacity *= 2) {
      try (final Memory data = new Memory(8L + (long) capacity * Native.POINTER_SIZE)) {
        if (!API.queryInformationJobObject(job, BASIC_PROCESS_ID_LIST, data,
            (int) data.size(), null)) {
          if (Native.getLastError() == WinError.ERROR_MORE_DATA) {
            continue;
          }
          return true;
        }
        final int count = data.getInt(4);
        for (int i = 0; i < count; i++) {
          final int pid = data.getInt(8L + (long) i * Native.POINTER_SIZE);
          members.computeIfAbsent(pid, id -> open(job, id));
        }
        return count > 0;
      }
    }
    return true;
  }

  private static HANDLE open(HANDLE job, int pid) {
    final HANDLE process = Kernel32.INSTANCE.OpenProcess(
        WinNT.PROCESS_QUERY_LIMITED_INFORMATION | WinNT.SYNCHRONIZE, false, pid);
    if (process != null) {
      final IntByReference member = new IntByReference();
      if (API.isProcessInJob(process, job, member) && member.getValue() != 0) {
        return process;
      }
      Kernel32.INSTANCE.CloseHandle(process);
    }
    return null;
  }

  @Override
  public void close() throws IOException {
    final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    try {
      for (final HANDLE process : members.values()) {
        final long remaining = Math.max(0, deadline - System.nanoTime());
        if (Kernel32.INSTANCE.WaitForSingleObject(process,
            (int) TimeUnit.NANOSECONDS.toMillis(remaining)) != 0) {
          throw new IOException("Windows did not confirm Codex job shutdown.");
        }
      }
    } finally {
      members.values().forEach(Kernel32.INSTANCE::CloseHandle);
    }
  }
}
