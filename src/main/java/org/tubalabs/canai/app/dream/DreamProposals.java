package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.DreamCatalog;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.DreamFile;

@Component
@RequiredArgsConstructor
final class DreamProposals {
  private final DreamEvidence git;

  List<DreamReviewDbo> validate(DreamScope scope, Dream response, DreamJournal journal)
      throws IOException {
    final Set<String> paths = Set.copyOf(scope.files().stream().map(DreamFile::path).toList());
    if (!paths.equals(Set.copyOf(response.files()))
        || !Set.copyOf(response.checked()).equals(Set.copyOf(scope.checks().stream()
        .map(DreamCheckDbo::entry).toList()))
        || !Set.copyOf(response.tickets()).equals(Set.copyOf(scope.tickets()))) {
      throw new IllegalArgumentException("Incomplete dream coverage.");
    }
    final List<DreamFinding> findings = scope.allowed(response.findings());
    scope.discovery().ifPresent(selection ->
        selection.validate(scope.catalog(), findings));
    if (scope.task().isPresent()) {
      validateCategories(scope, findings);
    }
    final List<DreamReviewDbo> known = new ArrayList<>();
    for (final DreamRunDbo run : journal.runs()) {
      known.addAll(journal.reviews(run.id()));
    }
    final List<DreamReviewDbo> reviews = new ArrayList<>();
    final Set<UUID> targets = new HashSet<>();
    final Set<UUID> kept = new HashSet<>();
    final KnowledgeSnapshot catalog = scope.catalog().snapshot();
    for (final DreamFinding item : findings) {
      final boolean reference = scope.task().isPresent()
          && (scope.catalog().categories().contains(item.citation()) || response.checked().stream()
              .anyMatch(key -> key.toString().equals(item.citation())));
      if (!reference && !scope.tickets().contains(item.citation())
          && (!DreamFile.eligible(item.citation()) || !paths.contains(item.citation())
              && (scope.checks().isEmpty() && scope.tickets().isEmpty() && !paths.isEmpty()
                  || !git.file(scope.source(), scope.testing(), item.citation())))) {
        throw new IllegalArgumentException("Unknown dream citation.");
      }
      final DreamReviewDbo review = review(scope.id(), catalog, item);
      if (item.action() == Action.MERGE) {
        journal.categories(scope.id()).propose(item.category(), item.content(), item.reason());
        reviews.add(review);
        continue;
      }
      if (!targets.add(review.entry())) {
        throw new IllegalArgumentException("Conflicting findings.");
      }
      item.keep().ifPresent(kept::add);
      if (item.kind() == Kind.CATEGORY && scope.catalog().categories().contains(item.category())) {
        continue;
      }
      if (item.target().isPresent() && item.action() != Action.REGRESSION
          && known.stream().anyMatch(saved -> saved.state() == State.REGRESSION
              && saved.entry().equals(review.entry()))) {
        continue;
      }
      if (!unchanged(catalog, review) && !DreamCatalog.duplicate(catalog, review.entry(), item)
          && known.stream().noneMatch(saved -> repeats(review, saved))) {
        reviews.add(review);
        known.add(review);
      }
    }
    if (kept.stream().anyMatch(targets::contains)) {
      throw new IllegalArgumentException("A consolidation must retain an unchanged entry.");
    }
    // A new dependent can arrive after an earlier batch proposed the same category.
    // Keep a local decision for it without repeating empty category proposals.
    for (final DreamFinding item : findings) {
      final String name = item.category();
      if (item.action() == Action.CREATE && item.kind() == Kind.CATEGORY
          && !scope.catalog().categories().contains(name)
          && reviews.stream().anyMatch(row -> row.editable() && row.category().equals(name))
          && reviews.stream().noneMatch(row -> row.proposal() && row.category().equals(name))) {
        reviews.add(review(scope.id(), catalog, item));
      }
    }
    return reviews;
  }

  private static void validateCategories(DreamScope scope, List<DreamFinding> findings) {
    final Set<String> names = new HashSet<>(scope.catalog().categories());
    findings.stream().filter(item -> item.kind() == Kind.CATEGORY && item.action() == Action.CREATE)
        .map(DreamFinding::category).forEach(names::add);
    for (final DreamFinding item : findings) {
      if (!item.category().isEmpty() && (!names.contains(item.category())
          || !scope.catalog().aliases().canonical(item.category()).equals(item.category()))) {
        throw new IllegalArgumentException("Use an existing or proposed category.");
      }
    }
  }

  private static boolean unchanged(KnowledgeSnapshot catalog, DreamReviewDbo review) {
    final DreamFinding change = review.finding();
    if (change.action() != Action.UPDATE) {
      return false;
    }
    if (change.kind() == Kind.PRODUCT) {
      final MemoryDbo before = catalog.products().get(review.entry());
      return before.memory().equals(change.content())
          && before.memorySummary().equals(change.summary())
          && before.category().equals(List.of(change.category()));
    }
    final LessonDbo before = catalog.lessons().get(review.entry());
    return before.content().equals(change.content()) && before.summary().equals(change.summary())
        && before.categories().equals(List.of(change.category()));
  }

  private static boolean repeats(DreamReviewDbo next, DreamReviewDbo saved) {
    final DreamFinding a = next.finding();
    return repeats(next, saved, a, saved.finding()) || saved.original()
        .filter(original -> repeats(next, saved, a, original)).isPresent();
  }

  private static boolean repeats(DreamReviewDbo next, DreamReviewDbo saved, DreamFinding a,
      DreamFinding b) {
    if (a.kind() != b.kind() || a.action() != b.action()
        || !a.target().equals(b.target()) || !a.keep().equals(b.keep())
        || !next.expected().equals(saved.expected())) {
      return false;
    }
    if (a.action() == Action.CREATE && saved.open() && a.kind() != Kind.CATEGORY) {
      return a.content().strip().equals(b.content().strip());
    }
    if (a.kind() == Kind.CATEGORY) {
      return a.category().equals(b.category()) && (next.run().equals(saved.run())
          || a.content().equals(b.content()));
    }
    if (a.content().isEmpty()) {
      return a.summary().equals(b.summary()) && a.evidence().equals(b.evidence());
    }
    return a.content().strip().equals(b.content().strip()) && a.category().equals(b.category());
  }

  private static DreamReviewDbo review(UUID run, KnowledgeSnapshot snapshot, DreamFinding item) {
    final State state = item.action() == Action.REGRESSION ? State.REGRESSION : State.PENDING;
    final DreamReviewDbo result = new DreamReviewDbo(run, UUID.randomUUID(), item, state,
        Optional.empty(),
        item.target().map(id -> describe(snapshot, item.kind(), id)).orElse(""),
        item.target().map(snapshot.revisions()::get).orElse(""),
        item.keep().map(id -> describe(snapshot, item.kind(), id)).orElse(""),
        item.keep().map(snapshot.revisions()::get).orElse(""));
    if (!item.category().isEmpty()) {
      return result;
    }
    final List<String> names = item.kind() == Kind.PRODUCT
        ? snapshot.products().get(result.entry()).category()
        : snapshot.lessons().get(result.entry()).categories();
    return result.toBuilder().group(names.stream().findFirst()).build();
  }

  private static String describe(KnowledgeSnapshot snapshot, Kind kind, UUID id) {
    if (kind == Kind.PRODUCT && snapshot.products().containsKey(id)) {
      final MemoryDbo value = snapshot.products().get(id);
      return value.memorySummary() + " · " + value.category().getFirst() + "\n"
          + value.memory();
    }
    if (kind == Kind.LESSON && snapshot.lessons().containsKey(id)) {
      final LessonDbo value = snapshot.lessons().get(id);
      return value.summary() + " · " + value.categories().getFirst() + "\n" + value.content();
    }
    throw new IllegalArgumentException("Unknown dream entry or wrong kind.");
  }
}
