package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.http.BoardBatchResponse;
import org.tubalabs.canai.http.BoardBatchResponse.Result;
import org.tubalabs.canai.tools.ProgressReporter;

@Slf4j
final class InvestigationBatch {
  private final BoardBaseDbo board;
  private final InvestigationAccess access;
  private final List<InvestigationSelection> checks;
  private final Action action;
  private final BooleanSupplier authorized;

  InvestigationBatch(BoardBaseDbo board, InvestigationAccess access, List<String> selected,
      Action action) {
    this.board = board;
    this.access = access;
    this.checks = InvestigationSelection.parse(selected);
    this.action = action;
    // Capture the transport identity on the request thread and check grants as each room opens.
    this.authorized = access.authorization(board);
  }

  Result run(ProgressReporter updates) {
    final List<UUID> trashed = new ArrayList<>();
    final String verb = action == Action.TRASH ? "trash" : "archive";
    int skipped = 0;
    int failed = 0;
    for (int done = 0; done < checks.size(); done++) {
      final InvestigationSelection check = checks.get(done);
      BoardBatchResponse.checking(updates, done, checks.size(), "investigation " + (done + 1));
      try {
        final InvestigationRoom room = access.room(board, check.id(), authorized);
        if (action == Action.TRASH) {
          room.trash(check.revision());
          trashed.add(check.id());
        } else {
          room.archive(check.revision());
        }
      } catch (final InvestigationConflict | NoSuchElementException e) {
        skipped++;
      } catch (final IOException e) {
        log.error("Could not {} investigation {} on board {}", verb, check.id(), board.id(), e);
        failed++;
      }
    }
    final List<String> issues = new ArrayList<>();
    if (skipped > 0) {
      issues.add("Skipped " + skipped + " changed, running or missing " + noun(skipped) + ".");
    }
    if (failed > 0) {
      issues.add("Could not " + verb + " " + failed + " " + noun(failed)
          + ". Check the application log.");
    }
    return new Result(checks.size(), checks.size() - skipped - failed, issues, trashed);
  }

  private static String noun(int count) {
    return count == 1 ? "investigation" : "investigations";
  }

  enum Action {
    ARCHIVE, TRASH
  }
}
