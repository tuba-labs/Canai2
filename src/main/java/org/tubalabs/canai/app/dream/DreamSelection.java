package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.app.dream.DreamRangeDbo.Category;
import org.tubalabs.canai.app.dream.DreamRequest.Range;
import org.tubalabs.canai.app.settings.DreamApprovalDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.DreamFile;

/** Categories with identical coverage can share one ticket and one pass over source files. */
final class DreamSelection {
  private final DreamEvidence git;
  private final DreamJournal journal;
  private final Path source;
  private final Path board;
  private final String testing;
  private final String history;
  private final KnowledgeVersion catalog;
  private final DreamRequest request;
  private final Instant now;
  private final Optional<DreamDate> date;
  private final List<DreamFile> tree;
  private final Map<String, List<String>> categories = new HashMap<>();
  private final Map<String, List<String>> archives = new HashMap<>();

  DreamSelection(DreamEvidence git, DreamJournal journal, Path source, Path board,
      String testing, KnowledgeVersion catalog, DreamRequest request, Instant now) {
    this.git = git;
    this.journal = journal;
    this.source = source;
    this.board = board;
    this.testing = testing;
    this.catalog = catalog;
    this.request = request;
    this.now = now;
    if (!catalog.categories().containsAll(request.categories())) {
      throw new InvalidSetting("categories", "Categories changed. Review your selection.");
    }
    history = git.head(board);
    date = request.date().map(day -> DreamDate.resolve(git, source, board, testing, history, day));
    tree = git.tree(source, testing);
  }

  List<DreamScope> scopes(DreamAssignment job, List<DreamRunDbo> runs,
      List<CategoryInstructionsDbo> documents, String revision, DreamApprovalDbo approval,
      boolean scheduled, MemoryService products) throws IOException {
    final List<DreamRunDbo> previous = runs.stream().filter(run -> run.task()
        .filter(task -> task.assignment() == job).isPresent()).toList();
    final Map<List<DreamRunDbo>, Map<String, Category>> groups = new LinkedHashMap<>();
    for (final CategoryInstructionsDbo doc : documents) {
      final String name = doc.category();
      if (!request.categories().isEmpty() && !request.categories().contains(name)) {
        continue;
      }
      final String identity = catalog.aliases().reference(name);
      final List<DreamRunDbo> covered = previous.stream().filter(run ->
          run.task().flatMap(DreamTaskDbo::range).map(range ->
              range.revisions().containsKey(name)
                  && range.revisions().get(name).reference().equals(identity)).orElse(true))
          .toList();
      final boolean examined = date.isEmpty() || date.get().changed(name, catalog);
      groups.computeIfAbsent(request.range() == Range.CHANGES ? covered : List.of(),
          key -> new LinkedHashMap<>()).put(name, new Category(identity,
              examined ? Optional.of(doc.revision()) : Optional.empty()));
    }
    // Uncategorized feedback belongs to all-category reviews only. A targeted run cannot
    // advance that checkpoint, even when it happens to select every current category.
    final List<DreamRunDbo> global = request.range() == Range.CHANGES ? previous.stream()
        .filter(run -> run.task().flatMap(DreamTaskDbo::range)
            .map(DreamRangeDbo::unassigned).orElse(true)).toList() : List.of();
    if (request.categories().isEmpty()) {
      groups.putIfAbsent(global, Map.of());
    }
    final List<DreamScope> result = new ArrayList<>();
    for (final Map.Entry<List<DreamRunDbo>, Map<String, Category>> group : groups.entrySet()) {
      final boolean unassigned = request.categories().isEmpty() && group.getKey().equals(global);
      final boolean all = unassigned && (groups.size() == 1 || group.getValue().isEmpty());
      final DreamRangeDbo range = new DreamRangeDbo(scheduled, all, unassigned,
          request.date(), group.getValue());
      final DreamTaskDbo task = new DreamTaskDbo(job, request.range() == Range.ALL, revision,
          approval, Optional.of(range));
      final DreamScope scope = scope(task, range, group.getKey(), products);
      if (task.full() || !scope.archives().isEmpty() || !scope.checks().isEmpty()
          || !scope.files().isEmpty() || changed(range, group.getKey(), revision)) {
        result.add(scope);
      }
    }
    return result;
  }

  private boolean changed(DreamRangeDbo range, List<DreamRunDbo> runs, String revision) {
    for (final Map.Entry<String, Category> entry : range.revisions().entrySet()) {
      if (date.isPresent()) {
        if (entry.getValue().instructions().isPresent()) {
          return true;
        }
        continue;
      }
      boolean seen = false;
      for (final DreamRunDbo run : runs) {
        final DreamTaskDbo task = run.task().orElseThrow();
        if (task.range().isEmpty()) {
          seen = revision.equals(task.categories());
          break;
        }
        final DreamRangeDbo prior = task.range().get();
        final Category saved = prior.revisions().get(entry.getKey());
        if (saved.instructions().isPresent()) {
          seen = entry.getValue().equals(saved);
          break;
        }
      }
      if (!seen) {
        return true;
      }
    }
    return false;
  }

  private DreamScope scope(DreamTaskDbo task, DreamRangeDbo range, List<DreamRunDbo> runs,
      MemoryService products) throws IOException {
    final UUID id = UUID.randomUUID();
    final Set<DreamFile> seen = new HashSet<>();
    final Set<String> examined = new HashSet<>();
    String base = date.map(DreamDate::board).orElse("");
    String from = date.map(DreamDate::source).orElse("");
    boolean checkpoint = false;
    for (final DreamRunDbo run : runs) {
      if (!journal.complete(run.id())) {
        throw new IOException("Finish the previous dream before advancing its checkpoint.");
      }
      seen.addAll(journal.coverage(run.id()));
      if (!checkpoint) {
        if (run.task().flatMap(DreamTaskDbo::range).flatMap(DreamRangeDbo::date).isPresent()) {
          final Set<String> newer = Set.copyOf(archives(run.history()));
          journal.inputs(run.id()).archives().stream().filter(path -> !newer.contains(path))
              .forEach(examined::add);
        } else {
          base = run.checkpoint();
          from = run.testing();
          checkpoint = true;
          if (!run.after().isEmpty()) {
            final Set<String> newer = Set.copyOf(archives(run.history()));
            git.archives(board, base, run.history()).stream()
                .filter(path -> path.compareTo(run.after()) <= 0 && !newer.contains(path))
                .forEach(examined::add);
          }
        }
      }
    }
    date.ifPresent(day -> seen.addAll(day.previous()));
    final boolean unassignedOnly = range.revisions().isEmpty() && !catalog.categories().isEmpty();
    final List<DreamFile> files = unassignedOnly ? List.of()
        : tree.stream().filter(file -> !seen.contains(file)).toList();
    final List<DreamCheckDbo> checks = DreamPlanner.due(id, journal, runs, catalog.snapshot(),
        request.range() != Range.CHANGES, Long.MAX_VALUE).stream()
        .filter(check -> range.all() && !unassignedOnly
            || range.includes(check.entry(), catalog.snapshot()))
        .filter(check -> date.isEmpty() || date.get().changed(check.entry(), catalog, products))
        .toList();
    final List<String> tickets = archives(base).stream().filter(path -> !examined.contains(path))
        .filter(path -> range.all() && !unassignedOnly || matches(path, range)).toList();
    return new DreamScope(id, now, source, board, from, testing, base, history, "", tickets,
        catalog, checks, Optional.empty(), files, Optional.of(task));
  }

  private List<String> archives(String base) {
    return archives.computeIfAbsent(base, key -> git.archives(board, key, history));
  }

  private boolean matches(String path, DreamRangeDbo range) {
    final List<String> names = categories.computeIfAbsent(path, archive ->
        git.categories(board, history, archive).stream().map(catalog.aliases()::canonical)
            .filter(catalog.categories()::contains).toList());
    return names.isEmpty() ? range.unassigned()
        : names.stream().anyMatch(range.revisions()::containsKey);
  }
}
