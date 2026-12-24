package org.tubalabs.canai.app.usage.tests;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.tools.RepositoryFiles;

/** An open header marks a missing report. Publish the count only after all cases are saved. */
record TestTimingRepository(Path board) {
  private static final JsonMapper JSON = new JsonMapper();

  private Path directory(UUID attempt) {
    return board.resolve("tests").resolve(attempt.toString());
  }

  boolean begin(TestRunId id, long at) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(board);
    final Path folder = directory(id.attempt());
    files.createDirectories(folder);
    final Path header = folder.resolve(id.sequence() + ".json");
    if (files.regular(header)) {
      return false;
    }
    files.writeText(header, JSON.writeValueAsString(new TestRunDbo(id, at, true, null)));
    return true;
  }

  void save(TestRunDbo run, List<MeasurementDbo> cases) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(board);
    final Path folder = directory(run.id().attempt());
    final int sequence = run.id().sequence();
    files.writeText(folder.resolve(sequence + "-cases.json"), JSON.writeValueAsString(cases));
    files.writeText(folder.resolve(sequence + ".json"), JSON.writeValueAsString(run));
  }

  void read(UUID attempt, long from, long to, TestRanking ranking) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(board);
    final Path folder = directory(attempt);
    boolean reported = false;
    for (final Path header : files.entries(folder)) {
      final String filename = header.getFileName().toString();
      if (!filename.matches("[1-9][0-9]*\\.json")) {
        continue;
      }
      try {
        final TestRunDbo run = JSON.readValue(files.text(header), TestRunDbo.class);
        if (!attempt.equals(run.id().attempt())
            || !filename.equals(run.id().sequence() + ".json")) {
          ranking.partial = true;
          continue;
        }
        reported = true;
        if (run.at() >= from && run.at() < to) {
          if (run.measurements() == null || run.measurements() <= 0) {
            ranking.partial = true;
            continue;
          }
          final Path data = folder.resolve(run.id().sequence() + "-cases.json");
          final MeasurementDbo[] rows = JSON.readValue(files.text(data), MeasurementDbo[].class);
          ranking.partial |= run.partial() || rows.length != run.measurements();
          for (final MeasurementDbo row : rows) {
            if (row != null && run.id().equals(row.run())) {
              ranking.include(row);
            } else {
              ranking.partial = true;
            }
          }
        }
      } catch (final IOException | RuntimeException invalid) {
        ranking.partial = true;
      }
    }
    ranking.partial |= !reported;
  }
}
