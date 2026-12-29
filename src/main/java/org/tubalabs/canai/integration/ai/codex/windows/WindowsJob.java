package org.tubalabs.canai.integration.ai.codex.windows;

import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.API;
import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.check;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import java.io.IOException;

/** One unnamed, non-inheritable job. Only the launching JVM holds a handle. */
record WindowsJob(HANDLE handle) implements AutoCloseable {
  private static final int JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x2000;
  private static final int EXTENDED_LIMIT_INFORMATION = 9;

  static WindowsJob create() throws IOException {
    final WindowsJob job = new WindowsJob(API.createJobObjectW(null, null));
    check(job.handle != null, "CreateJobObject");
    try {
      job.limits(JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE);
      return job;
    } catch (final IOException | RuntimeException | Error failure) {
      job.close();
      throw failure;
    }
  }

  private void limits(int flags) throws IOException {
    // JOBOBJECT_EXTENDED_LIMIT_INFORMATION begins with two LARGE_INTEGERs and LimitFlags.
    try (final Memory data = new Memory(Native.POINTER_SIZE == 8 ? 144 : 112)) {
      data.clear();
      data.setInt(16, flags);
      check(API.setInformationJobObject(handle, EXTENDED_LIMIT_INFORMATION, data,
          (int) data.size()), "SetInformationJobObject");
    }
  }

  void leaveWorkOpen() throws IOException {
    limits(0);
  }

  @Override
  public void close() {
    if (!Kernel32.INSTANCE.CloseHandle(handle)) {
      throw new IllegalStateException("Cannot close Codex job, Windows error "
          + Native.getLastError());
    }
  }
}
