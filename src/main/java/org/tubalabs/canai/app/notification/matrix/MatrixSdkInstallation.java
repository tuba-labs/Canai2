package org.tubalabs.canai.app.notification.matrix;

import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.notification.matrix.MatrixSdkMaintenance.Result;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

/** One installation for the runtime, including cancellation and independent verification. */
@Service
@RequiredArgsConstructor
public final class MatrixSdkInstallation {
  private final MatrixSdkMaintenance maintenance;
  private final RestartAdmission admission;
  private Status status = Status.idle();

  public synchronized Status status() {
    return status;
  }

  public synchronized void required(Status beforeConnection) {
    if (status.ready() && status.equals(beforeConnection)) {
      status = Status.idle();
    }
  }

  public synchronized Status start(UUID revision) {
    if (status.running() || status.ready() || !status.revision().equals(revision)) {
      return status;
    }
    final Permit permit = admission.interactive(Operation.MATRIX_SDK);
    status = new Status(UUID.randomUUID(), true, false, 0, "Starting Codex…");
    try {
      Thread.startVirtualThread(() -> run(permit));
      return status;
    } catch (final RuntimeException failure) {
      permit.close();
      return finish(Result.FAILED);
    }
  }

  private void run(Permit permit) {
    Result result = Result.FAILED;
    try {
      result = maintenance.install(this::progress);
    } catch (final IOException failure) {
      result = Result.STORAGE;
    } catch (final RuntimeException failure) {
      // Never propagate private diagnostics to the log or the settings page.
      result = Result.FAILED;
    } finally {
      finish(result);
      permit.close();
    }
  }

  private synchronized void progress(int percent) {
    if (percent >= status.percent() && percent <= 100) {
      status = new Status(status.revision(), true, false, Math.min(percent, 99),
          percent == 100 ? "Verifying the SDK and native binary…" : "Installing with Codex…");
    }
  }

  private synchronized Status finish(Result result) {
    final boolean ready = result == Result.READY;
    status = new Status(status.revision(), false, ready, ready ? 100 : 0, result.getMessage());
    return status;
  }

  public record Status(UUID revision, boolean running, boolean ready, int percent, String message) {
    static Status idle() {
      return new Status(UUID.randomUUID(), false, false, 0, "");
    }
  }
}
