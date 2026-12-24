package org.tubalabs.canai.app.usage.tests;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** One active runner invocation per managed connection. A retry retains the original window. */
@RequiredArgsConstructor
public final class TestTimingSession {
  private final UUID attempt;
  private final Path workspace;
  private final Clock clock;
  private int sequence;
  private Instant start;
  private String receipt;
  private int nextBatch;
  private MeasuredCases pending;

  public TestTimingSession(UUID attempt, Path workspace) {
    this(attempt, workspace, Clock.systemUTC());
  }

  public record Batch(int number, boolean more, List<?> cases) {
  }

  public synchronized String report(Path board, int run, String action, Batch batch)
      throws IOException {
    if (run < 1) {
      return "INVALID_RUN";
    }
    if ("begin".equals(action)) {
      return begin(board, run);
    }
    if (run != sequence) {
      return "UNKNOWN_RUN";
    }
    if (receipt != null) {
      return receipt;
    }
    final TestRunId id = new TestRunId(attempt, sequence);
    final Instant end = clock.instant();
    if ("surefire".equals(action) && nextBatch == 1) {
      pending = new MeasuredCases(id);
      new SurefireReader(workspace.toAbsolutePath().normalize(), start, end).collect(pending);
    } else if ("cases".equals(action) && batch != null) {
      if (batch.number() != nextBatch) {
        return "NEXT_BATCH " + nextBatch;
      }
      pending.batch(batch.cases());
      if (batch.more()) {
        nextBatch++;
        return "NEXT_BATCH " + nextBatch;
      }
    } else {
      return "INVALID_BATCH";
    }
    return finish(board, id, end);
  }

  private String begin(Path board, int run) throws IOException {
    if (run <= sequence) {
      return run == sequence && receipt == null ? "STARTED" : "ALREADY_REPORTED";
    }
    final TestRunId id = new TestRunId(attempt, run);
    if (!new TestTimingRepository(board).begin(id, clock.millis())) {
      return "ALREADY_REPORTED";
    }
    sequence = run;
    start = clock.instant();
    receipt = null;
    nextBatch = 1;
    pending = new MeasuredCases(id);
    return "STARTED";
  }

  private String finish(Path board, TestRunId id, Instant end) throws IOException {
    final int count = pending.getValues().size();
    final boolean partial = pending.partial || count == 0;
    receipt = "UNAVAILABLE";
    try {
      new TestTimingRepository(board).save(new TestRunDbo(id, end.toEpochMilli(), partial, count),
          pending.getValues());
      receipt = "MEASURED " + count + (partial ? " PARTIAL" : "");
    } finally {
      pending = null;
    }
    return receipt;
  }
}
