package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.categories.CategoryChange.Action;
import org.tubalabs.canai.board.categories.CategoryInventory;
import org.tubalabs.canai.board.categories.CategoryScan;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Read catalog data together, then release its monitor before reading ticket links. */
public record CategoryDiscussion(CategoryScan scan, Map<String, CardTint> colors,
                                 CategoryAliases aliases, boolean knowledge) {
  public static CategoryDiscussion read(TicketGitRepoStorage tickets, MemoryService source,
      boolean knowledge) throws IOException {
    final RepositoryMemoryService catalog =
        RepositoryMemoryService.forCheckout(source, tickets.checkout());
    final CategoryInventory inventory;
    final Map<String, CardTint> colors;
    final CategoryAliases aliases;
    synchronized (catalog) {
      catalog.requireWritable();
      inventory = inventory(catalog, knowledge);
      colors = catalog.categoryColors();
      aliases = catalog.aliases();
    }
    return new CategoryDiscussion(inventory.scan(tickets), colors, aliases, knowledge);
  }

  static CategoryInventory inventory(RepositoryMemoryService catalog, boolean knowledge) {
    return CategoryInventory.discussion(catalog,
        knowledge ? catalog.cache().lessons().list() : List.of(), knowledge);
  }

  public String color(String name) {
    return Optional.ofNullable(colors.get(MemoryCategoryName.key(name)))
        .map(CardTint::rgb).orElse("");
  }

  public void validate(String name, CategoryChange change) {
    scan.require(name);
    if (!knowledge && change.action() != Action.EDIT) {
      throw new IllegalArgumentException("Enable Knowledge to merge or delete categories.");
    }
    if (change.action() == Action.MERGE) {
      scan.require(change.other());
      if (name.equals(change.other()) || !(name.equals(change.survivor())
          || change.other().equals(change.survivor()))) {
        throw new IllegalArgumentException("Choose two categories and one surviving name.");
      }
    }
  }
}
