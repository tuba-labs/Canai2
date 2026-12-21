package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.investigation.CreationBatch;
import org.tubalabs.canai.board.investigation.CreationLedger;
import org.tubalabs.canai.board.investigation.CreationStateDbo;
import org.tubalabs.canai.board.investigation.InvestigationConflict;

/** A single invocation can submit only its next batch. No caller-supplied target identifiers. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class CreationSession implements AutoCloseable {
  private final BoardBaseDbo board;
  private final CreationStateDbo state;
  private final int maximum;
  private final CreationLedger ledger;
  private final BooleanSupplier active;
  private boolean closed;
  private boolean submitted;

  public synchronized boolean available(BoardBaseDbo target) {
    return board.equals(target) && !closed && active.getAsBoolean();
  }

  public record Coverage(int registered, int maximum, String remaining, boolean submitted,
                         List<CreationLedger.Entry> tickets) {
  }

  public synchronized Coverage inspect(BoardBaseDbo target, int first) {
    check(target);
    return new Coverage(state.registered(), maximum, state.remaining(), submitted,
        ledger.page(first));
  }

  public synchronized void submit(BoardBaseDbo target, CreationBatch batch) throws IOException {
    check(target);
    if (submitted) {
      throw new InvestigationConflict("Batch already accepted. End this turn.");
    }
    ledger.stage(state, batch);
    submitted = true;
  }

  private void check(BoardBaseDbo target) {
    if (!available(target)) {
      throw new InvestigationConflict("Creation session closed.");
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
  }
}
