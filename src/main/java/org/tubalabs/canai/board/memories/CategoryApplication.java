package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.categories.CategoryChange.Action;
import org.tubalabs.canai.board.categories.CategoryInventory;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.investigation.CategoryDraft;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.CategoryUsage;

/** Recheck the reviewed catalog and ticket links under the same locks as consolidation. */
public final class CategoryApplication {
  private final TicketGitRepoStorage tickets;
  private final RepositoryMemoryService catalog;
  private final boolean knowledge;

  public CategoryApplication(TicketGitRepoStorage tickets, MemoryService source,
      boolean knowledge) {
    this.tickets = tickets;
    this.catalog = RepositoryMemoryService.forCheckout(source, tickets.checkout());
    this.knowledge = knowledge;
  }

  public CategoryPreview preview(CategoryDraft draft, CategoryChange change) throws IOException {
    return preview(editable(draft), change);
  }

  private String editable(CategoryDraft draft) {
    final CategoryAliases index = catalog.aliases();
    final String reference = draft.reference(index);
    final String name = index.canonical(reference);
    if (!reference.equals(index.reference(name)) || !catalog.listCategories().contains(name)) {
      throw new MemoryReviewConflict("This category was removed. Open a new investigation.");
    }
    return name;
  }

  public void apply(CategoryDraft draft, CategoryChange change, CategoryDecisionDbo choice)
      throws IOException {
    synchronized (catalog) {
      apply(editable(draft), change, choice);
    }
  }

  public CategoryPreview preview(String name, CategoryChange change) throws IOException {
    return preview(CategoryDiscussion.read(tickets, catalog, knowledge), name, change);
  }

  private CategoryPreview preview(CategoryDiscussion context, String name, CategoryChange change)
      throws IOException {
    final CategoryContents contents = knowledge && change.action() == Action.DELETE
        ? new CategoryRemoval(tickets, catalog).review(name) : null;
    return CategoryPreview.from(context, name, change, contents);
  }

  public void apply(String name, CategoryChange change, CategoryDecisionDbo choice)
      throws IOException {
    synchronized (catalog) {
      catalog.requireWritable();
      if (change.action() == Action.MERGE) {
        catalog.attachTickets(tickets);
        catalog.refresh();
        final CategoryInventory inventory = CategoryDiscussion.inventory(catalog, knowledge);
        tickets.reviewCategories(usage -> {
          final CategoryDiscussion context = new CategoryDiscussion(inventory.scan(usage),
              catalog.categoryColors(), catalog.aliases(), knowledge);
          applyReviewed(context, name, change, choice, usage);
        });
        return;
      }
      if (!tickets.checkpoint(() -> {
        catalog.refresh();
        applyReviewed(CategoryDiscussion.read(tickets, catalog, knowledge), name, change, choice,
            List.of());
        return true;
      })) {
        throw new MemoryReviewConflict("The board is busy. Try again.");
      }
    }
  }

  private void applyReviewed(CategoryDiscussion context, String name, CategoryChange change,
      CategoryDecisionDbo choice, List<CategoryUsage> usage) throws IOException {
    final CategoryPreview current = preview(context, name, change);
    if (!current.expected().equals(choice.expected())) {
      throw new MemoryReviewConflict("Category data changed. Close and review again.");
    }
    switch (change.action()) {
      case EDIT -> catalog.saveCategory(name, current.selected().document().revision(),
          current.color(), Optional.ofNullable(change.instructions())
              .orElse(current.selected().instructions()),
          Optional.ofNullable(change.color()).orElse(current.color()));
      case MERGE -> merge(context, name, change, choice, usage);
      case DELETE -> remove(name, choice);
    }
  }

  private void merge(CategoryDiscussion context, String name, CategoryChange change,
      CategoryDecisionDbo choice, List<CategoryUsage> usage) throws IOException {
    final CategoryReview review = context.scan().propose(name, change.other(), change.reason());
    final CategoryInstructionsDbo keep = review.survivor(choice.survivor());
    final CategoryInstructionsDbo retire = keep.equals(review.recommended().document())
        ? review.other().document() : review.recommended().document();
    final String result = review.result(choice.resolution().replace("\r\n", "\n"));
    final String text = review.conflict() || change.instructions() == null
        ? result : change.instructions();
    final String color = context.color(keep.category());
    final CategoryEditDbo edit = new CategoryEditDbo(keep, text, color,
        Optional.ofNullable(change.color()).orElse(color));
    catalog.consolidate(new CategoryMergeDbo(retire, keep, text, edit), usage);
  }

  private void remove(String name, CategoryDecisionDbo choice) throws IOException {
    final CategoryRemoval removal = new CategoryRemoval(tickets, catalog);
    final Optional<String> destination = Optional.of(choice.destination())
        .filter(value -> !value.isBlank());
    if (destination.isPresent() == choice.confirm()) {
      throw new IllegalArgumentException("Move entries or explicitly confirm permanent deletion.");
    }
    removal.remove(name, removal.review(name).revision(), destination);
  }
}
