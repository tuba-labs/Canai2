package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** Dream decisions share the publication lock and revision checks with ticket reviews. */
public final class DreamCatalog {
  private final RepositoryMemoryService products;
  private final LessonService lessons;

  public DreamCatalog(MemoryService products, LessonService lessons) {
    this.products = (RepositoryMemoryService) products;
    this.lessons = lessons;
  }

  public boolean apply(DreamFinding change, UUID decision, String expected, String retained,
      boolean recovering, Approval approval) throws IOException {
    return apply(change, decision, expected, retained, recovering, false, approval);
  }

  public boolean apply(DreamFinding change, UUID decision, String expected, String retained,
      boolean recovering, boolean discovery, Approval approval) throws IOException {
    synchronized (products) {
      products.refreshProducts();
      products.refreshCategories();
      if (discovery) {
        if (change.action() != DreamFinding.Action.CREATE) {
          throw new IllegalStateException("Discovery can only add findings.");
        }
        if (change.kind() == Kind.CATEGORY) {
          return category(change.category(), recovering, approval);
        }
        if (!products.listCategories().contains(change.category())) {
          if (recovering) {
            return false;
          }
          throw new CategoryRequiredException();
        }
        if (change.kind() == Kind.INSTRUCTIONS) {
          return instructions(change, expected, recovering, approval);
        }
      } else if (change.kind() == Kind.CATEGORY || change.kind() == Kind.INSTRUCTIONS) {
        throw new IllegalStateException("Only discovery may propose category changes.");
      }
      final UUID id = change.target().orElse(decision);
      final KnowledgeSnapshot current = products.cache().snapshot();
      final Optional<String> revision = revision(current, change.kind(), id);
      if (recovering && published(change, id, decision, current)) {
        return true;
      }
      if (!revision.orElse("").equals(expected)
          || change.keep().isPresent() && !revision(current, change.kind(),
              change.keep().orElseThrow()).equals(Optional.of(retained))
          || duplicate(current, id, change) || conflicts(id, change)) {
        return false;
      }
      approval.record();
      if (change.kind() == Kind.PRODUCT) {
        product(change, id);
      } else if (change.removal()) {
        lessons.delete(id);
      } else {
        lessons.saveReviewed(id, decision, change.summary(), change.content(), change.category());
      }
      return true;
    }
  }

  private boolean category(String name, boolean recovering, Approval approval) throws IOException {
    if (!products.aliases().canonical(name).equals(name)
        || MemoryCategoryName.keys(products.listCategories())
            .contains(MemoryCategoryName.key(name))) {
      return recovering && products.listCategories().contains(name);
    }
    approval.record();
    products.createCategory(name);
    return true;
  }

  private boolean instructions(DreamFinding change, String expected, boolean recovering,
      Approval approval) throws IOException {
    final String name = change.category();
    final CategoryInstructionsDbo current = products.categoryInstructions(List.of(name)).getFirst();
    if (!current.revision().equals(expected)) {
      return recovering && current.markdown().equals(change.content());
    }
    approval.record();
    products.saveCategoryInstructions(name, change.content(), expected);
    return true;
  }

  private boolean conflicts(UUID id, DreamFinding change) {
    return change.kind() == Kind.PRODUCT && products.cache().reviews().pending().stream()
        .anyMatch(review -> review.entryId().equals(id)
            || review.proposal().content().equals(change.content()));
  }

  public static boolean duplicate(KnowledgeSnapshot snapshot, UUID id, DreamFinding change) {
    if (change.content().isEmpty() || change.kind() == Kind.CATEGORY
        || change.kind() == Kind.INSTRUCTIONS) {
      return false;
    }
    if (change.kind() == Kind.LESSON) {
      return snapshot.lessons().values().stream().anyMatch(entry -> !entry.entryId().equals(id)
          && entry.content().strip().equals(change.content().strip()));
    }
    return snapshot.products().values().stream().anyMatch(entry -> !entry.entryId().equals(id)
        && entry.memory().strip().equals(change.content().strip()));
  }

  private boolean published(DreamFinding change, UUID id, UUID decision,
      KnowledgeSnapshot current) {
    if (change.removal()) {
      return change.kind() == Kind.PRODUCT ? products.find(id).isEmpty()
          : !products.cache().lessons().visible().containsKey(id);
    }
    if (change.kind() == Kind.LESSON) {
      return revision(current, Kind.LESSON, id).equals(Optional.of(decision.toString()));
    }
    return products.find(id).filter(entry -> entry.memory().equals(change.content())
        && entry.category().equals(List.of(change.category()))
        && entry.memorySummary().equals(change.summary())).isPresent();
  }

  private static Optional<String> revision(KnowledgeSnapshot current, Kind kind, UUID id) {
    return kind == Kind.PRODUCT
        ? Optional.ofNullable(current.products().get(id)).map(MemoryDbo::revision)
        : Optional.ofNullable(current.lessons().get(id)).map(LessonDbo::revision)
            .map(UUID::toString);
  }

  private void product(DreamFinding change, UUID id) {
    final Optional<MemoryDbo> before = products.find(id);
    if (change.removal()) {
      products.deleteMemory(before.orElseThrow());
      return;
    }
    final String key = before.map(MemoryDbo::memoryId).orElse(id + ".md");
    final MemoryDbo next = MemoryDbo.draft(key, List.of(change.category()), change.content())
        .toBuilder().entryId(id).memorySummary(change.summary())
        .title(before.map(MemoryDbo::title).orElse(change.summary())).build();
    products.saveReviewed(next, before.map(MemoryDbo::revision).orElse(""));
  }

  @FunctionalInterface
  public interface Approval {
    void record() throws IOException;
  }
}
