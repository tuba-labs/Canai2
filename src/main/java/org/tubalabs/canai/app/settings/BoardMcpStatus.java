package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;

/** Share passive inspections across views. Explicit checks and installation always reach Git. */
@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class BoardMcpStatus {
  private final BoardMcpInstallation installation;
  private final BoardSettingsManager settings;
  private final Clock clock;
  private final Map<BoardBaseDbo, Inspection> inspections = new ConcurrentHashMap<>();

  @Autowired
  BoardMcpStatus(BoardMcpInstallation installation, BoardSettingsManager settings) {
    this(installation, settings, Clock.systemUTC());
  }

  public Status cached(BoardBaseDbo board) {
    return check(board, false);
  }

  public Status inspect(BoardBaseDbo board) {
    return check(board, true);
  }

  private Status check(BoardBaseDbo board, boolean refresh) {
    final Inspection inspection = inspection(board);
    synchronized (inspection) {
      if (!refresh && inspection.checked != null && clock.instant().isBefore(
          inspection.checked.plusSeconds(settings.cacheLifetimes(board).backgroundStatus()))
          && matches(board, inspection.status)) {
        return inspection.status;
      }
      inspection.status = installation.inspect(board);
      inspection.checked = clock.instant();
      return inspection.status;
    }
  }

  public Status install(BoardBaseDbo board, String testing, String deployment, String revision) {
    final Inspection inspection = inspection(board);
    synchronized (inspection) {
      // A rejected submission says nothing about the saved configuration.
      inspection.checked = null;
      final Status status = installation.install(board, testing, deployment, revision);
      if (status.result().state() == State.CURRENT) {
        inspection.status = status;
        inspection.checked = clock.instant();
      }
      return status;
    }
  }

  private Inspection inspection(BoardBaseDbo board) {
    return inspections.computeIfAbsent(board, ignored -> new Inspection());
  }

  private boolean matches(BoardBaseDbo board, Status status) {
    try {
      final BoardBranches branches = settings.loadBranches(board);
      return branches.testingBranch().orElse("").equals(status.testing())
          && branches.deploymentBranch().orElse("").equals(status.deployment());
    } catch (final IOException | IllegalArgumentException e) {
      return false;
    }
  }

  private static final class Inspection {
    private Status status;
    private Instant checked;
  }
}
