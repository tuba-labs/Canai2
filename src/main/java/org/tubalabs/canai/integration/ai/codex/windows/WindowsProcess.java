package org.tubalabs.canai.integration.ai.codex.windows;

import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.API;
import static org.tubalabs.canai.integration.ai.codex.windows.JobApi.check;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase.PROCESS_INFORMATION;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.tubalabs.canai.integration.ai.AgentException;

/** Reap independently of stdout, which can stay open in an orphaned descendant. */
public final class WindowsProcess extends Process {
  private final ProcessHandle child;
  private final PipeReader stdout;
  private final PipeWriter stdin;
  private final CompletableFuture<Integer> exit;
  private volatile boolean cancelled;

  public static Process start(ProcessBuilder command, boolean leaveWorkOpen) throws IOException {
    try (final ChildHandles handles = new ChildHandles()) {
      final WindowsStartup startup = new WindowsStartup();
      handles.prepare(startup, command);
      final WindowsJob job = WindowsJob.create();
      try {
        final PROCESS_INFORMATION process = startup.launch(job, command);
        try {
          final WindowsProcess result = new WindowsProcess(process, handles, job, leaveWorkOpen);
          handles.transfer();
          return result;
        } catch (final IOException | RuntimeException | Error failure) {
          Kernel32.INSTANCE.CloseHandle(process.hProcess);
          throw failure;
        } finally {
          Kernel32.INSTANCE.CloseHandle(process.hThread);
        }
      } catch (final IOException | RuntimeException | Error failure) {
        job.close();
        throw failure;
      }
    } catch (final LinkageError | RuntimeException failure) {
      throw new IOException("Could not start Codex in a Windows job.", failure);
    }
  }

  private WindowsProcess(PROCESS_INFORMATION process, ChildHandles handles, WindowsJob job,
      boolean leaveWorkOpen) throws IOException {
    child = ProcessHandle.of(process.dwProcessId.longValue())
        .orElseThrow(() -> new IOException("Could not track the suspended Codex process."));
    stdin = handles.writer();
    stdout = handles.reader();
    check(API.resumeThread(process.hThread) == 1, "ResumeThread");
    exit = child.onExit().handleAsync((ignored, failure) ->
        reap(process.hProcess, job, leaveWorkOpen, failure), Thread::startVirtualThread);
  }

  private int reap(HANDLE process, WindowsJob job, boolean leaveWorkOpen, Throwable error) {
    try {
      try (final JobMembers members = new JobMembers(); job) {
        if (error != null) {
          throw new AgentException("Lost the Codex process.", error);
        }
        final IntByReference code = new IntByReference();
        check(Kernel32.INSTANCE.GetExitCodeProcess(process, code), "GetExitCodeProcess");
        if (leaveWorkOpen && !cancelled && code.getValue() == 0) {
          job.leaveWorkOpen();
        } else {
          members.shutdown(job.handle());
        }
        return code.getValue();
      } finally {
        Kernel32.INSTANCE.CloseHandle(process);
        stdin.close();
        stdout.finish();
      }
    } catch (final IOException failure) {
      throw new AgentException("Could not finish Windows Codex execution.", failure);
    }
  }

  @Override
  public ProcessHandle toHandle() {
    return child;
  }

  @Override
  public InputStream getInputStream() {
    return stdout;
  }

  @Override
  public OutputStream getOutputStream() {
    return stdin;
  }

  @Override
  public InputStream getErrorStream() {
    return InputStream.nullInputStream();
  }

  @Override
  public int waitFor() throws InterruptedException {
    try {
      return exit.get();
    } catch (final ExecutionException failure) {
      throw new AgentException("Windows Codex execution failed.", failure.getCause());
    }
  }

  @Override
  public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
    try {
      exit.get(timeout, unit);
      return true;
    } catch (final TimeoutException pending) {
      return false;
    } catch (final ExecutionException failure) {
      throw new AgentException("Windows Codex execution failed.", failure.getCause());
    }
  }

  @Override
  public int exitValue() {
    if (!exit.isDone()) {
      throw new IllegalThreadStateException();
    }
    return exit.join();
  }

  @Override
  public CompletableFuture<Process> onExit() {
    return exit.thenApply(ignored -> this);
  }

  @Override
  public void destroy() {
    cancelled = true;
    child.destroyForcibly();
  }
}
