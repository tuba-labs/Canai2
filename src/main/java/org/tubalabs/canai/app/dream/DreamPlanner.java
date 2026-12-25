package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.DreamFile;

@Component
@RequiredArgsConstructor
final class DreamPlanner {
  private static final int TICKETS = 16;
  private static final int ENTRIES = 10;
  private static final int FILES = 24;
  private final DreamEvidence git;

  Optional<DreamScope> plan(DreamJournal journal, Path source, Path board, String testing,
      KnowledgeVersion catalog, Instant now) throws IOException {
    final DreamScope scope = scope(journal, source, board, testing, catalog, now, Optional.empty());
    return scope.archives().isEmpty() && scope.checks().isEmpty()
        && scope.files().isEmpty() ? Optional.empty() : Optional.of(scope);
  }

  DreamScope scope(DreamJournal journal, Path source, Path board, String testing,
      KnowledgeVersion catalog, Instant now, Optional<DreamPlanDbo> pin) throws IOException {
    return scope(journal, source, board, testing, catalog, now, pin,
        pin.flatMap(DreamPlanDbo::task));
  }

  DreamScope scope(DreamJournal journal, Path source, Path board, String testing,
      KnowledgeVersion catalog, Instant now, Optional<DreamPlanDbo> pin,
      Optional<DreamTaskDbo> task) throws IOException {
    if (pin.isPresent() && task.flatMap(DreamTaskDbo::range).isPresent()) {
      final DreamPlanDbo plan = pin.get();
      final DreamInputs inputs = journal.inputs(plan.run());
      return new DreamScope(plan.run(), now, source, board, inputs.from(), testing,
          inputs.base(), plan.history(), "", inputs.archives(), catalog, inputs.checks(),
          Optional.empty(), inputs.files(), task);
    }
    if (pin.flatMap(DreamPlanDbo::discovery).isPresent()) {
      final DreamPlanDbo plan = pin.orElseThrow();
      return DreamScope.discover(plan.run(), now, source, board, testing, catalog,
          plan.discovery().orElseThrow()).toBuilder().files(git.tree(source, testing)).build();
    }
    final boolean full = task.filter(DreamTaskDbo::full).isPresent();
    final List<DreamRunDbo> runs = journal.maintenanceRuns().stream()
        .filter(run -> run.task().map(DreamTaskDbo::assignment)
            .equals(task.map(DreamTaskDbo::assignment))).toList();
    for (final DreamRunDbo run : runs) {
      if (!journal.complete(run.id())) {
        throw new IOException("Finish the previous dream before advancing its checkpoint.");
      }
    }
    final Optional<DreamRunDbo> previous = full ? Optional.empty() : runs.stream().findFirst();
    final String from = previous.map(DreamRunDbo::testing).orElse("");
    final String base = previous.map(DreamRunDbo::checkpoint).orElse("");
    final String cursor = previous.map(DreamRunDbo::after).orElse("");
    // Keep the upper bound fixed until every page has been examined.
    final String head = pin.map(DreamPlanDbo::history).orElseGet(() ->
        cursor.isEmpty() ? git.head(board) : previous.orElseThrow().history());
    final List<String> remaining = git.archives(board, base, head).stream()
        .filter(path -> path.compareTo(cursor) > 0).toList();
    final List<String> batch = remaining.stream().limit(full ? Long.MAX_VALUE : TICKETS).toList();
    final UUID id = pin.map(DreamPlanDbo::run).orElseGet(UUID::randomUUID);
    final List<DreamCheckDbo> checks = due(id, journal, runs, catalog.snapshot(), full);
    return new DreamScope(id, now, source, board, from, testing, base, head,
        remaining.size() > batch.size() ? batch.getLast() : "", batch, catalog, checks,
        Optional.empty(), full ? git.tree(source, testing)
            : batch(journal, source, from, testing, task, runs), task);
  }

  DreamSelection select(DreamJournal journal, Path source, Path board, String testing,
      KnowledgeVersion catalog, DreamRequest request, Instant now) {
    return new DreamSelection(git, journal, source, board, testing, catalog, request, now);
  }

  String overview(DreamScope full, Path workspace) throws IOException {
    return DreamOverview.build(git, full, workspace);
  }

  void export(DreamScope scope, Path workspace) throws IOException {
    git.export(scope.source(), scope.files(), workspace);
    if (!scope.checks().isEmpty() || !scope.archives().isEmpty()) {
      git.reference(scope.source(), scope.testing(),
          Files.createDirectory(workspace.resolve("reference")));
    }
    if (!scope.archives().isEmpty()) {
      git.feedback(scope.board(), scope.history(), scope.archives(),
          Files.createDirectory(workspace.resolve("feedback")));
    }
  }

  private List<DreamFile> batch(DreamJournal journal, Path source, String from, String testing,
      Optional<DreamTaskDbo> task, List<DreamRunDbo> runs) throws IOException {
    final Set<DreamFile> done = new HashSet<>();
    final Set<String> seen = new HashSet<>();
    for (final DreamRunDbo run : task.isEmpty() ? journal.runs() : runs) {
      if (journal.complete(run.id())) {
        done.addAll(journal.coverage(run.id()));
      }
    }
    done.forEach(file -> seen.add(file.path()));
    final Set<DreamFile> previous = from.isEmpty() || from.equals(testing)
        ? Set.of() : Set.copyOf(git.tree(source, from));
    final List<DreamFile> remaining = git.tree(source, testing).stream()
        .filter(file -> !done.contains(file)).toList();
    final Set<DreamFile> selected = new LinkedHashSet<>();
    remaining.stream().filter(file -> seen.contains(file.path())
        || !previous.isEmpty() && !previous.contains(file)).limit(FILES / 2).forEach(selected::add);
    remaining.stream().filter(file -> !seen.contains(file.path())
        && (previous.isEmpty() || previous.contains(file))).limit(FILES / 2).forEach(selected::add);
    remaining.stream().limit(FILES).forEach(selected::add);
    return selected.stream().limit(FILES).toList();
  }

  private static boolean generated(KnowledgeSnapshot snapshot, DreamReviewDbo row) {
    final MemoryDbo product = snapshot.products().get(row.entry());
    if (product != null) {
      return product.memory().equals(row.finding().content())
          && product.memorySummary().equals(row.finding().summary())
          && product.category().equals(List.of(row.category()));
    }
    final LessonDbo lesson = snapshot.lessons().get(row.entry());
    return lesson != null && lesson.revision().equals(row.id());
  }

  static List<DreamCheckDbo> due(UUID id, DreamJournal journal, List<DreamRunDbo> runs,
      KnowledgeSnapshot snapshot, boolean full) throws IOException {
    return due(id, journal, runs, snapshot, full, full ? Long.MAX_VALUE : ENTRIES);
  }

  static List<DreamCheckDbo> due(UUID id, DreamJournal journal, List<DreamRunDbo> runs,
      KnowledgeSnapshot snapshot, boolean full, long limit) throws IOException {
    final Map<UUID, String> revisions = snapshot.revisions();
    final Set<UUID> seen = new HashSet<>();
    if (!full) {
      for (final DreamRunDbo run : journal.maintenanceRuns()) {
        for (final DreamReviewDbo row : journal.reviews(run.id())) {
          if (row.state() == DreamReviewDbo.State.AUTOMATIC
              && generated(snapshot, row)) {
            seen.add(row.entry());
          }
        }
      }
    }
    for (final DreamRunDbo run : runs) {
      for (final DreamCheckDbo check : journal.checks(run.id())) {
        if (check.revision().equals(revisions.get(check.entry()))) {
          seen.add(check.entry());
        }
      }
    }
    return revisions.keySet().stream().filter(key -> full || !seen.contains(key))
        .sorted().limit(limit)
        .map(key -> new DreamCheckDbo(id, key, revisions.get(key),
            snapshot.products().containsKey(key) ? snapshot.products().get(key).memorySummary()
                : snapshot.lessons().get(key).summary())).toList();
  }
}
