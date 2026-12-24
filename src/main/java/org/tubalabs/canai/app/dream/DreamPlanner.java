package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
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
    if (pin.flatMap(DreamPlanDbo::discovery).isPresent()) {
      final DreamPlanDbo plan = pin.orElseThrow();
      return DreamScope.discover(plan.run(), now, source, board, testing, catalog,
          plan.discovery().orElseThrow()).toBuilder().files(git.tree(source, testing)).build();
    }
    final List<DreamRunDbo> runs = journal.maintenanceRuns();
    for (final DreamRunDbo run : runs) {
      if (!journal.complete(run.id())) {
        throw new IOException("Finish the previous dream before advancing its checkpoint.");
      }
    }
    final Optional<DreamRunDbo> previous = runs.stream().findFirst();
    final String from = previous.map(DreamRunDbo::testing).orElse("");
    final String base = previous.map(DreamRunDbo::checkpoint).orElse("");
    final String cursor = previous.map(DreamRunDbo::after).orElse("");
    // Keep the upper bound fixed until every page has been examined.
    final String head = pin.map(DreamPlanDbo::history).orElseGet(() ->
        cursor.isEmpty() ? git.head(board) : previous.orElseThrow().history());
    final List<String> remaining = git.archives(board, base, head).stream()
        .filter(path -> path.compareTo(cursor) > 0).toList();
    final List<String> batch = remaining.stream().limit(TICKETS).toList();
    final UUID id = pin.map(DreamPlanDbo::run).orElseGet(UUID::randomUUID);
    final List<DreamCheckDbo> checks = due(id, journal, runs, catalog.snapshot(), now);
    return new DreamScope(id, now, source, board, from, testing, base, head,
        remaining.size() > batch.size() ? batch.getLast() : "", batch, catalog, checks,
        Optional.empty(), batch(journal, source, from, testing));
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

  private List<DreamFile> batch(DreamJournal journal, Path source, String from, String testing)
      throws IOException {
    final Set<DreamFile> done = new HashSet<>();
    final Set<String> seen = new HashSet<>();
    for (final DreamRunDbo run : journal.runs()) {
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

  private List<DreamCheckDbo> due(UUID id, DreamJournal journal, List<DreamRunDbo> runs,
      KnowledgeSnapshot snapshot, Instant now) throws IOException {
    final Map<UUID, String> revisions = snapshot.revisions();
    final Map<UUID, Instant> seen = new HashMap<>();
    for (final DreamRunDbo run : runs) {
      for (final DreamCheckDbo check : journal.checks(run.id())) {
        if (check.revision().equals(revisions.get(check.entry()))) {
          seen.putIfAbsent(check.entry(), run.at());
        }
      }
    }
    final Instant cutoff = now.minus(Duration.ofDays(30));
    return revisions.keySet().stream()
        .filter(key -> !seen.getOrDefault(key, Instant.MIN).isAfter(cutoff))
        .sorted(Comparator.<UUID, Instant>comparing(key -> seen.getOrDefault(key, Instant.MIN))
            .thenComparing(Comparator.naturalOrder()))
        .limit(ENTRIES)
        .map(key -> new DreamCheckDbo(id, key, revisions.get(key),
            snapshot.products().containsKey(key) ? snapshot.products().get(key).memorySummary()
                : snapshot.lessons().get(key).summary())).toList();
  }
}
