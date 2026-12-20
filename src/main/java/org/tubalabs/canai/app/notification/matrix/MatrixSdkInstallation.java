package org.tubalabs.canai.app.notification.matrix;

import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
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
    status = new Status(UUID.randomUUID(), true, false, 0, "Checking Node.js and npm…");
    try {
      Thread.startVirtualThread(() -> run(permit));
      return status;
    } catch (final RuntimeException failure) {
      permit.close();
      return finish(MatrixInstallResult.FAILED);
    }
  }

  private void run(Permit permit) {
    MatrixInstallResult result = MatrixInstallResult.FAILED;
    try {
      result = maintenance.install(this::progress);
    } catch (final IOException failure) {
      result = MatrixInstallResult.STORAGE;
    } catch (final RuntimeException failure) {
      // Never propagate private diagnostics to the log or the settings page.
      result = MatrixInstallResult.FAILED;
    } finally {
      finish(result);
      permit.close();
    }
  }

  private synchronized void progress(int percent, String message) {
    if (status.running() && percent >= status.percent() && percent < 100) {
      status = new Status(status.revision(), true, false, percent, message);
    }
  }

  private synchronized Status finish(MatrixInstallResult result) {
    final boolean ready = result.ready();
    status = new Status(status.revision(), false, ready, ready ? 100 : 0, result.message());
    return status;
  }

  public record Status(UUID revision, boolean running, boolean ready, int percent, String message) {
    static Status idle() {
      return new Status(UUID.randomUUID(), false, false, 0, "");
    }
  }
}
