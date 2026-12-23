package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.CategoryUsage;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;

/** Reuse category removal's entry moves, with a single journal covering ticket links too. */
record CategoryTransfer(MemoryFiles files, MemoryCache cache, CategoryMergeDbo plan) {
  void apply(TicketGitRepoStorage tickets, List<CategoryUsage> usage, IoSupplier<Boolean> prepare)
      throws IOException {
    final String source = plan.retired().category();
    final String destination = plan.survivor().category();
    final CategoryContents remaining = CategoryContents.from(cache, source);
    if (remaining.ambiguous()) {
      throw new MemoryReviewConflict("Assign each entry to one category before merging.");
    }
    final Set<String> keys = validate(remaining, destination);
    if (!tickets.mergeCategories(usage, keys, destination, prepare)) {
      throw new MemoryReviewConflict("An affected ticket is busy. Try again.");
    }
    final CategoryMergeFiles journal = files.instructions().merges();
    journal.updateSurvivor(plan);
    files.removals().apply(cache, remaining, Optional.of(destination), keys);
    journal.complete();
  }

  private Set<String> validate(CategoryContents remaining, String destination) throws IOException {
    final String key = MemoryCategoryName.key(destination);
    final String after = cache.instructions().getOrDefault(key,
        new CategoryInstructionsDbo(destination, "")).markdown();
    if (!cache.categories().contains(destination)
        || !(after.equals(plan.survivor().markdown()) || after.equals(plan.resolved()))
        || (!remaining.instructions().isEmpty()
            && !remaining.instructions().equals(plan.retired().markdown()))
        || (plan.retiredColor() != null && remaining.color() != null
            && !remaining.color().rgb().equals(plan.retiredColor()))) {
      throw new IOException("Conflicting edits during category merge. Inspect the journal.");
    }
    if (plan.version() == null) {
      return CategoryContents.keys(cache.aliases(), remaining.name());
    }
    final CategoryRemovalDbo removal = new CategoryRemovalDbo(remaining.name(),
        Optional.of(destination), plan.version(), plan.retired().revision(),
        CardTint.fromRgb(plan.retiredColor()));
    return files.removals().validate(cache, remaining, removal);
  }
}
