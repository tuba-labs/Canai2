package org.tubalabs.canai.board.knowledge;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Create;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Update;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;

/** Resolve stable targets against the invocation, before any writes. */
public final class KnowledgePlan {
  private final KnowledgeBatch batch;
  private final KnowledgeSnapshot snapshot;
  private final Map<UUID, String> revisions;

  KnowledgePlan(KnowledgeBatch batch, KnowledgeSnapshot snapshot) {
    this.batch = batch;
    this.snapshot = snapshot;
    revisions = snapshot.revisions();
    validateTargets(batch.products(), snapshot.products(), MemoryDbo::category);
    validateTargets(batch.lessons(), snapshot.lessons(), LessonDbo::categories);
  }

  public List<Product> products() {
    if (!batch.legacy().isEmpty()) {
      return batch.legacy().stream().map(item -> new Product(item, Optional.empty())).toList();
    }
    return batch.products().stream().map(change ->
        new Product(proposal(change), Optional.of(change.summary()),
            change instanceof Update update ? update.entryId() : null)).toList();
  }

  private MemoryProposal proposal(KnowledgeChange change) {
    return switch (change) {
      case Create create -> new MemoryProposal.Create(allocate("product", create) + ".md",
          create.categories(), create.content());
      case Update update -> {
        final MemoryDbo target = snapshot.products().get(update.entryId());
        final List<String> next = update.assignment(target.category());
        final boolean changed = !next.equals(target.category());
        yield new MemoryProposal.Update(target.memoryId(), changed ? next : List.of(),
            changed ? target.category() : List.of(), update.content());
      }
    };
  }

  public List<LessonDbo> lessons(KnowledgeOrigin origin) {
    return batch.lessons().stream().filter(change -> !(change instanceof Create create)
        || !snapshot.lessons().containsKey(allocate("lesson", create)))
        .map(change -> lesson(change, origin)).toList();
  }

  private LessonDbo lesson(KnowledgeChange change, KnowledgeOrigin origin) {
    return switch (change) {
      case Create create -> new LessonDbo(allocate("lesson", create), create.summary(),
          create.content(), create.categories(), origin);
      case Update update -> {
        final LessonDbo target = snapshot.lessons().get(update.entryId());
        yield new LessonDbo(target.entryId(), update.summary(), update.content(),
            update.assignment(target.categories()), origin);
      }
    };
  }

  private <T> void validateTargets(List<KnowledgeChange> changes, Map<UUID, T> entries,
      Function<T, List<String>> categories) {
    for (final KnowledgeChange change : changes) {
      if (change instanceof Create create) {
        MemoryCategoryName.single(create.categories());
      } else if (change instanceof Update update) {
        final UUID id = update.entryId();
        if (!entries.containsKey(id) || !revisions.get(id).equals(batch.revisions().get(id))) {
          throw new KnowledgeConflict("Missing, wrong-kind or stale knowledge entry " + id);
        }
        MemoryCategoryName.single(update.assignment(categories.apply(entries.get(id))));
      }
    }
  }

  // A retry has a new exchange UUID. Its create must still resolve to the same identity.
  private UUID allocate(String kind, Create create) {
    final String key = kind + ":" + batch.ticketId() + ":" + KnowledgeChange.contentKey(
        create.content());
    return UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
  }

  public record Product(MemoryProposal proposal, Optional<String> summary, UUID entryId) {
    public Product(MemoryProposal proposal, Optional<String> summary) {
      this(proposal, summary, null);
    }

    public Product {
      if (entryId == null) {
        entryId = MemoryDbo.entryId(proposal.filename());
      }
    }
  }
}
