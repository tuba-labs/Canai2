package org.tubalabs.canai.app.dream;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.board.categories.CategoryScan;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.integration.git.DreamFile;
import org.tubalabs.canai.tools.RepositoryFiles;

/** One local directory rename publishes the scope, checked entries and proposals together. */
final class DreamJournal {
  private final Path root;
  private final RepositoryFiles files;

  DreamJournal(Path directory) throws IOException {
    root = directory.resolve("dreaming");
    files = new RepositoryFiles(directory.getParent());
  }

  void categories(UUID id, CategoryScan scan) throws IOException {
    files.writeText(root.resolve(".tickets").resolve(id + ".json"),
        new ObjectMapper().writeValueAsString(scan));
  }

  CategoryScan categories(UUID id) throws IOException {
    return new ObjectMapper().readValue(files.text(root.resolve(".tickets")
        .resolve(id + ".json")), CategoryScan.class);
  }

  void pin(TicketId ticket, DreamScope scope, boolean automatic,
      Map<String, List<String>> alternateNames) throws IOException {
    if (scope.task().flatMap(DreamTaskDbo::range).isPresent()) {
      final DreamInputs inputs = new DreamInputs(scope.id(), scope.fromTesting(), scope.base(),
          scope.archives(), scope.checks(), scope.files());
      files.writeText(inputPath(scope.id()), new ObjectMapper().writeValueAsString(inputs));
    }
    write(planPath(ticket), new DreamPlanDbo(ticket, scope.id(), scope.at(), scope.testing(),
        scope.history(), scope.catalog().revision(), automatic, scope.discovery(), alternateNames,
        scope.task()));
  }

  private Path inputPath(UUID id) {
    return root.resolve(".tickets").resolve(id + ".inputs.json");
  }

  DreamInputs inputs(UUID id) throws IOException {
    final DreamInputs inputs = new ObjectMapper().readValue(files.text(inputPath(id)),
        DreamInputs.class);
    if (!inputs.run().equals(id)) {
      throw new IOException("Dreaming scope mismatch.");
    }
    return inputs;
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
    record(run, checks, reviews, List.of());
  }

  void batch(UUID run, DreamBatchDbo batch) throws IOException {
    write(root.resolve(".batches").resolve(run.toString())
        .resolve("%08d.yml".formatted(batch.index())), batch);
  }

  List<DreamBatchDbo> batches(UUID run) throws IOException {
    final List<DreamBatchDbo> result = new ArrayList<>();
    for (final Path file : files.entries(root.resolve(".batches").resolve(run.toString()))) {
      if (file.getFileName().toString().endsWith(".yml")) {
        result.add(TicketYaml.read(files, file, DreamBatchDbo.class));
      }
    }
    return result;
  }

  DreamJournal pages(UUID run) throws IOException {
    final Path parent = root.resolve(".pages");
    files.createDirectories(parent);
    return new DreamJournal(parent.resolve(run.toString()));
  }

  Path workspace(UUID run) throws IOException {
    final Path snapshots = root.resolve(".snapshots").resolve(run.toString());
    files.createDirectories(snapshots);
    return Files.createTempDirectory(snapshots, "page-");
  }

  void clearSnapshots(UUID run) throws IOException {
    final Path snapshots = root.resolve(".snapshots").resolve(run.toString());
    if (files.directory(snapshots)) {
      FileSystemUtils.deleteRecursively(snapshots);
    }
  }

  List<DreamFile> coverage(UUID run) throws IOException {
    final Path manifest = path(run).resolve("files.tsv");
    if (!files.regular(manifest)) {
      return List.of();
    }
    return files.text(manifest).lines().map(line -> {
      final String[] fields = line.split("\\t", 2);
      return new DreamFile(fields[1], fields[0]);
    }).toList();
  }

  void record(DreamRunDbo run, List<DreamCheckDbo> checks, List<DreamReviewDbo> reviews,
      List<DreamFile> coverage) throws IOException {
    files.createDirectories(root);
    final Path stage = Files.createTempDirectory(root, ".staging-");
    write(stage.resolve("run.yml"), run);
    final StringBuilder manifest = new StringBuilder();
    coverage.forEach(file -> manifest.append(file.blob()).append('\t')
        .append(file.path()).append('\n'));
    files.writeText(stage.resolve("files.tsv"), manifest.toString());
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
    for (final Path file : reviewPaths(run).values()) {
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
    if (item.proposal() && (item.state() == DreamReviewDbo.State.MERGED
        || item.state() == DreamReviewDbo.State.ACCEPTED && item.original().isPresent())) {
      final String source = item.original().orElseThrow().category();
      final List<DreamReviewDbo> changes = new ArrayList<>();
      changes.add(item);
      for (final DreamReviewDbo child : reviews(item.run())) {
        if (child.editable() && child.category().equals(source)) {
          changes.add(child.edit(item.category(), child.finding().summary(),
              child.finding().content()));
        }
      }
      saveTogether(item.run(), changes);
    } else {
      write(reviewPaths(item.run()).get(item.id() + ".yml"), item);
    }
  }

  // A directory rename publishes every affected review together, including after restart.
  void saveTogether(UUID run, List<DreamReviewDbo> changes) throws IOException {
    final Path edits = path(run).resolve("edits");
    files.createDirectories(edits);
    final Path stage = Files.createTempDirectory(path(run), ".edit-");
    for (final DreamReviewDbo change : changes) {
      write(stage.resolve(change.id() + ".yml"), change);
    }
    TicketFiles.move(stage, edits.resolve("%010d".formatted(files.entries(edits).size())));
  }

  private Map<String, Path> reviewPaths(UUID run) throws IOException {
    final Map<String, Path> paths = new LinkedHashMap<>();
    for (final Path file : children(run, "reviews")) {
      paths.put(file.getFileName().toString(), file);
    }
    for (final Path edit : files.entries(path(run).resolve("edits"))) {
      for (final Path file : files.entries(edit)) {
        if (file.getFileName().toString().endsWith(".yml")) {
          paths.put(file.getFileName().toString(), file);
        }
      }
    }
    return paths;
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
