package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.RepositoryFiles;

/** One local directory rename publishes the scope, checked entries and proposals together. */
final class DreamJournal {
  private final Path root;
  private final RepositoryFiles files;

  DreamJournal(Path directory) throws IOException {
    root = directory.resolve("dreaming");
    files = new RepositoryFiles(directory.getParent());
  }

  void pin(TicketId ticket, DreamScope scope, boolean automatic) throws IOException {
    write(planPath(ticket), new DreamPlanDbo(ticket, scope.id(), scope.at(), scope.testing(),
        scope.history(), scope.catalog().revision(), automatic, scope.discovery()));
  }

  DreamPlanDbo plan(TicketId ticket) throws IOException {
    final DreamPlanDbo plan = TicketYaml.read(files, planPath(ticket), DreamPlanDbo.class);
    if (!ticket.equals(plan.ticket())) {
      throw new IOException("Dreaming ticket mismatch.");
    }
    return plan;
  }

  private Path planPath(TicketId ticket) {
    return root.resolve(".tickets").resolve(ticket.value() + ".yml");
  }

  void record(DreamRunDbo run, List<DreamCheckDbo> checks, List<DreamReviewDbo> reviews)
      throws IOException {
    files.createDirectories(root);
    final Path stage = Files.createTempDirectory(root, ".staging-");
    write(stage.resolve("run.yml"), run);
    for (final DreamCheckDbo check : checks) {
      write(stage.resolve("checks").resolve(check.entry() + ".yml"), check);
    }
    for (final DreamReviewDbo review : reviews) {
      write(stage.resolve("reviews").resolve(review.id() + ".yml"), review);
    }
    TicketFiles.move(stage, path(run.id()));
  }

  List<DreamRunDbo> maintenanceRuns() throws IOException {
    return runs().stream().filter(run -> run.discovery().isEmpty()).toList();
  }

  List<DreamRunDbo> runs() throws IOException {
    final List<DreamRunDbo> runs = new ArrayList<>();
    for (final Path folder : files.entries(root)) {
      if (!folder.getFileName().toString().startsWith(".")) {
        runs.add(run(folder));
      }
    }
    runs.sort(Comparator.comparing(DreamRunDbo::at).reversed());
    return runs;
  }

  DreamRunDbo run(UUID id) throws IOException {
    return run(path(id));
  }

  private DreamRunDbo run(Path folder) throws IOException {
    final DreamRunDbo run = TicketYaml.read(files, folder.resolve("run.yml"), DreamRunDbo.class);
    if (!folder.equals(path(run.id()))) {
      throw new IOException("Dream identity mismatch.");
    }
    return run;
  }

  List<DreamCheckDbo> checks(UUID run) throws IOException {
    final List<DreamCheckDbo> checks = new ArrayList<>();
    for (final Path file : children(run, "checks")) {
      final DreamCheckDbo item = TicketYaml.read(files, file, DreamCheckDbo.class);
      require(run, item.run(), file, item.entry());
      checks.add(item);
    }
    return checks;
  }

  List<DreamReviewDbo> reviews(UUID run) throws IOException {
    final List<DreamReviewDbo> reviews = new ArrayList<>();
    for (final Path file : children(run, "reviews")) {
      final DreamReviewDbo item = TicketYaml.read(files, file, DreamReviewDbo.class);
      require(run, item.run(), file, item.id());
      reviews.add(item);
    }
    reviews.sort(Comparator.comparing(item -> item.finding().kind() != Kind.CATEGORY));
    return reviews;
  }

  DreamReviewDbo review(UUID run, UUID review) throws IOException {
    return reviews(run).stream().filter(row -> row.id().equals(review)).findFirst().orElseThrow();
  }

  void save(DreamReviewDbo item) throws IOException {
    write(path(item.run()).resolve("reviews").resolve(item.id() + ".yml"), item);
  }

  boolean complete(UUID run) throws IOException {
    return files.regular(path(run).resolve("complete"));
  }

  void finish(UUID run) throws IOException {
    files.writeText(path(run).resolve("complete"), run.toString());
  }

  private Path path(UUID run) {
    return root.resolve(run.toString());
  }

  private List<Path> children(UUID run, String name) throws IOException {
    return files.entries(path(run).resolve(name)).stream()
        .filter(path -> path.getFileName().toString().endsWith(".yml")).toList();
  }

  private static void require(UUID run, UUID parent, Path file, UUID id) throws IOException {
    if (!run.equals(parent) || !file.getFileName().toString().equals(id + ".yml")) {
      throw new IOException("Dream record identity mismatch.");
    }
  }

  private void write(Path file, Object value) throws IOException {
    files.writeText(file, new String(TicketYaml.bytes(value), StandardCharsets.UTF_8));
  }
}
