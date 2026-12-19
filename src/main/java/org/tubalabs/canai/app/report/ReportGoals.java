package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.report.ReportSnapshot.Goal;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.RepositoryFiles;

@RequiredArgsConstructor
final class ReportGoals {
  private final RepositoryFiles files;

  void write(Path directory, ReportEntryDbo entry, List<Goal> goals) throws IOException {
    final Path folder = Files.createDirectory(directory.resolve("goals"));
    for (int i = 0; i < goals.size(); i++) {
      final Goal goal = goals.get(i);
      final ReportedGoalDbo row = new ReportedGoalDbo(entry.ticket(), entry.revision(), i,
          goal.text(), goal.result(), goal.tested());
      final String name = String.format(Locale.ROOT, "%010d.yml", i);
      Files.write(folder.resolve(name), TicketYaml.bytes(row));
    }
  }

  List<Goal> read(Path directory, ReportEntryDbo entry) throws IOException {
    final List<Goal> goals = new ArrayList<>();
    final Path folder = directory.resolve("goals");
    files.requireDirectory(folder);
    for (final Path path : files.entries(folder)) {
      final ReportedGoalDbo row = TicketYaml.read(files, path, ReportedGoalDbo.class);
      if (!row.ticket().equals(entry.ticket()) || row.revision() != entry.revision()
          || row.position() != goals.size()) {
        throw new IOException("Blog goal identity mismatch.");
      }
      goals.add(new Goal(row.text(), row.result(), row.tested()));
    }
    return List.copyOf(goals);
  }
}
