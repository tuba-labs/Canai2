package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.dream.DreamReports.Report;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.CategoryRequiredException;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryService;

record DreamEditor(DreamJournal journal, DreamDecisions decisions, MemoryService catalog) {
  void apply(Report report, UUID id, DreamEdit edit) throws IOException {
    final DreamReviewDbo item = report.reviews().stream().filter(row -> row.id().equals(id))
        .findFirst().orElseThrow();
    if (!report.complete() || item.state() != State.PENDING) {
      throw new IllegalStateException("Finding unavailable.");
    }
    final DreamGroup group = report.groups().stream()
        .filter(value -> value.name().equals(item.category())).findFirst().orElseThrow();
    if (!group.revision().equals(edit.revision()) && (!edit.revision().isEmpty()
        || item.original().isPresent() || edit.action() != DreamEdit.Action.ACCEPT
        && edit.action() != DreamEdit.Action.REJECT)) {
      throw new IllegalStateException("The category changed.");
    }
    final List<String> names = report.destinations(catalog.listCategories());
    switch (edit.action()) {
      case ACCEPT_ALL -> {
        if (!group.approvable().contains(item)) {
          throw new IllegalArgumentException("Review this finding individually.");
        }
        for (final DreamReviewDbo row : group.approvable()) {
          decisions.decide(row, true);
        }
      }
      case REJECT_ALL -> reject(group);
      case REJECT -> {
        if (item.proposal()) {
          throw new IllegalArgumentException("Confirm Reject all for this category.");
        }
        decisions.decide(item, false);
      }
      case ACCEPT, LESSON -> {
        if (!item.proposal() && group.proposal().isPresent()) {
          throw new CategoryRequiredException();
        }
        if (edit.action() == DreamEdit.Action.LESSON) {
          acceptAsLesson(item, edit);
        } else {
          decisions.decide(draft(item, edit, group), true, edit.publication());
        }
      }
      case RENAME -> {
        final String name;
        try {
          name = MemoryCategoryName.normalize(edit.destination());
        } catch (final IllegalArgumentException invalid) {
          throw new InvalidSetting("newName", invalid.getMessage(), invalid);
        }
        if (!item.proposal()
            || MemoryCategoryName.keys(names).contains(MemoryCategoryName.key(name))
            || !catalog.aliases().canonical(name).equals(name)) {
          throw new InvalidSetting("newName", "Choose a new name or use Merge into.");
        }
        decisions.decide(move(item, name), true);
      }
      case MOVE, MERGE -> {
        final boolean merge = edit.action() == DreamEdit.Action.MERGE;
        if (merge != item.proposal() || !merge && !item.editable()
            || !names.contains(edit.destination()) || item.category().equals(edit.destination())) {
          throw new InvalidSetting("destination", "Choose another category.");
        }
        final DreamReviewDbo moved = move(merge ? item : text(item, edit), edit.destination());
        journal.save(merge ? moved.toBuilder().state(State.MERGED)
            .decided(Optional.of(Instant.now())).build() : moved);
      }
    }
  }

  private void acceptAsLesson(DreamReviewDbo item, DreamEdit edit) throws IOException {
    if (!item.canAcceptAsLesson()) {
      throw new IllegalArgumentException("Choose a Product knowledge addition or edit.");
    }
    final DreamFinding lesson = text(item, edit).finding().toBuilder().kind(Kind.LESSON)
        .action(DreamFinding.Action.CREATE).target(Optional.empty()).build();
    synchronized (catalog) {
      if (item.finding().target().isPresent()) {
        catalog.refreshProducts();
        catalog.find(item.entry()).filter(entry -> entry.revision().equals(item.expected()))
            .orElseThrow(() -> new IllegalStateException("The reviewed entry changed."));
      }
      decisions.decide(item.toBuilder().finding(lesson)
          .original(item.original().or(() -> Optional.of(item.finding()))).build(), true);
    }
  }

  private void reject(DreamGroup group) throws IOException {
    final Instant now = Instant.now();
    final List<DreamReviewDbo> changes = group.rejectable().stream().map(row ->
        row.toBuilder().state(State.REJECTED).decided(Optional.of(now)).build()).toList();
    journal.saveTogether(changes.getFirst().run(), changes);
  }

  private DreamReviewDbo draft(DreamReviewDbo item, DreamEdit edit, DreamGroup group) {
    if (!item.editable()) {
      return item;
    }
    final DreamReviewDbo draft = text(item, edit);
    if (item.finding().kind() != Kind.INSTRUCTIONS) {
      return draft;
    }
    final CategoryInstructionsDbo before = catalog.categoryInstructions(List.of(item.category()))
        .getFirst();
    final String confirmation = before.revision().isEmpty() && group.multipleInstructions()
        ? group.revision() : before.revision();
    if (!confirmation.equals(edit.instructions())) {
      throw new InvalidSetting("instructions", "Confirm the conflicting instructions.");
    }
    return draft.toBuilder().expected(before.revision()).previous(before.markdown()).build();
  }

  private static DreamReviewDbo text(DreamReviewDbo item, DreamEdit edit) {
    if (edit.content() == null) {
      return item;
    }
    if (edit.summary() == null || edit.summary().isBlank() || edit.summary().length() > 256) {
      throw new InvalidSetting("summary", "Enter a summary of 1–256 characters.");
    }
    if (edit.content().isBlank()) {
      throw new InvalidSetting("content", "Enter the text to save.");
    }
    return item.edit(item.category(), edit.summary(), edit.content());
  }

  private static DreamReviewDbo move(DreamReviewDbo item, String category) {
    return item.edit(category, item.finding().summary(), item.finding().content());
  }
}
