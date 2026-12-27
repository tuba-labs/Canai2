package org.tubalabs.canai.app.deployment;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;

/** The permit covers submission only. Waiting for the launcher would deadlock preparation. */
@Service
@RequiredArgsConstructor
@Slf4j
public class TestDeployment {
  private static final Status UNAVAILABLE = new Status(false,
      "Managed deployment unavailable. Check the launcher, repository and testing branch.");
  private static final Status BUSY = Status.inProgress("Deployment already underway.");
  private static final Status FAILED = new Status(true,
      "Deployment failed. Check the launcher logs before retrying.");
  private final BoardDeploymentSchedule applications;
  private final DeploymentLauncher launcher;
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final RestartAdmission admission;
  private Optional<Status> last = Optional.empty();

  public void merged(BoardBaseDbo board, String branch, String commit) {
    applications.merged(board, DeploymentTrigger.merged(branch, commit));
  }

  public Optional<String> openTestUrl(BoardBaseDbo board) {
    return applications.openTestUrl(board);
  }

  public boolean showDeployNow(BoardBaseDbo board) {
    return applications.showDeployNow(board);
  }

  public Optional<Status> display(BoardBaseDbo board, Optional<String> branch) {
    return applications.display(board, branch).or(() -> managed(board, branch));
  }

  public boolean running(String id) {
    return applications.busy(id) || busy() && launcher.board().filter(id::equals).isPresent();
  }

  private synchronized Optional<Status> managed(BoardBaseDbo board, Optional<String> branch) {
    if (!launcher.manages(board)) {
      return Optional.empty();
    }
    if (busy()) {
      return last;
    }
    try {
      final Optional<String> commit = branch.isPresent()
          ? launcher.confirmed(board, branch.orElseThrow()) : Optional.empty();
      if (commit.isEmpty() || !launcher.installed()) {
        return Optional.of(UNAVAILABLE);
      }
      return last.or(() -> Optional.of(new Status(true,
          "Deployed " + commit.orElseThrow().substring(0, 10) + ".")));
    } catch (final IOException e) {
      return Optional.of(UNAVAILABLE);
    }
  }

  synchronized boolean busy() {
    return last.filter(Status::running).isPresent();
  }

  synchronized Optional<Permit> reserveUpgrade() {
    return busy() ? Optional.empty() : admission.reserveUpgrade();
  }

  public Status request(String id) {
    try {
      final Optional<BoardBaseDbo> registered = boards.find(id);
      if (registered.isEmpty()) {
        return UNAVAILABLE;
      }
      final BoardBaseDbo board = registered.orElseThrow();
      if (!showDeployNow(board)) {
        return new Status(false, "Manual deployment is disabled.");
      }
      final Optional<Status> application =
          applications.display(board, settings.loadBranches(board).testingBranch());
      if (application.isPresent()) {
        final Status current = application.orElseThrow();
        return current.available() ? applications.deploy(board) : current;
      }
      return requestManaged(id);
    } catch (final IOException e) {
      log.warn("Cannot read deployment settings for {}", id, e);
      return new Status(true, "Could not read board settings.");
    }
  }

  synchronized Status requestManaged(String id) {
    if (launcher.board().filter(id::equals).isEmpty()) {
      return UNAVAILABLE;
    }
    if (busy()) {
      return BUSY;
    }
    final Optional<Permit> permit = admission.background();
    if (permit.isEmpty()) {
      return new Status(false, "Deployment unavailable during restart.");
    }
    try (final Permit ignored = permit.orElseThrow()) {
      final Optional<BoardBaseDbo> registered = boards.find(id);
      if (registered.isEmpty()) {
        return UNAVAILABLE;
      }
      final BoardBaseDbo board = registered.orElseThrow();
      if (!managed(board, settings.loadBranches(board).testingBranch())
          .orElse(UNAVAILABLE).available()) {
        return UNAVAILABLE;
      }
      last = Optional.of(BUSY);
      launcher.start().whenComplete(this::finished);
      return Status.inProgress("Deployment requested. Checking the testing branch…");
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not start test deployment", e);
      last = Optional.of(FAILED);
      return FAILED;
    }
  }

  private synchronized void finished(Integer exit, Throwable failure) {
    // A successful replacement reports its own confirmed revision from running.json.
    last = Optional.of(failure != null ? FAILED : switch (exit) {
      case 0 -> new Status(true, "Application is up to date.");
      case 2 -> new Status(true, "Another deployment was already underway.");
      default -> FAILED;
    });
  }

  public record Status(boolean available, boolean running, String message) {
    Status(boolean available, String message) {
      this(available, false, message);
    }

    static Status inProgress(String message) {
      return new Status(false, true, message);
    }
  }
}
