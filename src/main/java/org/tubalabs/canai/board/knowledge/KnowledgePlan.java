package org.tubalabs.canai.board.knowledge;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Create;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Remove;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Update;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Write;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.memories.EntryProposal;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;

/** Resolve AI rewrites against the current catalog. Prompt revisions record historical context. */
public final class KnowledgePlan {
  private final KnowledgeBatch batch;
  private final KnowledgeSnapshot snapshot;
  private final List<EntryProposal> removals = new ArrayList<>();
  private final Set<UUID> targets = new HashSet<>();

  KnowledgePlan(KnowledgeBatch batch, KnowledgeSnapshot snapshot) {
    this.batch = batch;
    this.snapshot = snapshot;
    validateTargets(Kind.PRODUCT, batch.products(), snapshot.products(), MemoryDbo::category);
    validateTargets(Kind.LESSON, batch.lessons(), snapshot.lessons(), LessonDbo::categories);
  }

  public List<Product> products() {
    if (!batch.legacy().isEmpty()) {
      return batch.legacy().stream().map(item -> new Product(item, Optional.empty())).toList();
    }
    return batch.products().stream().filter(Write.class::isInstance).map(Write.class::cast)
        .map(change -> new Product(proposal(change), Optional.of(change.summary()),
            change instanceof Update update ? update.entryId() : null)).toList();
  }

  private MemoryProposal proposal(Write change) {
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
    return batch.lessons().stream().filter(Write.class::isInstance).map(Write.class::cast)
        .filter(change -> !(change instanceof Create create)
            || !snapshot.lessons().containsKey(allocate("lesson", create)))
        .map(change -> lesson(change, origin)).toList();
  }

  private LessonDbo lesson(Write change, KnowledgeOrigin origin) {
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

  public List<EntryProposal> removals() {
    return List.copyOf(removals);
  }

  public Set<UUID> targets() {
    return Set.copyOf(targets);
  }

  private <T> void validateTargets(Kind kind, List<KnowledgeChange> changes,
      Map<UUID, T> entries, Function<T, List<String>> categories) {
    for (final KnowledgeChange change : changes) {
      final UUID id = switch (change) {
        case Create create -> kind == Kind.PRODUCT
            ? MemoryDbo.entryId(allocate("product", create) + ".md") : allocate("lesson", create);
        case Update update -> update.entryId();
        case Remove removal -> removal.entryId();
      };
      if (!targets.add(id)) {
        throw new KnowledgeConflict("Duplicate knowledge target " + id);
      }
      if (change instanceof Remove) {
        removals.add(EntryProposal.resolve(snapshot, AuditEntry.entries(snapshot), Optional.empty(),
            id, kind, change, batch.revisions()));
      } else if (change instanceof Create create) {
        MemoryCategoryName.single(create.categories());
      } else if (change instanceof Update update) {
        final T target = entries.get(update.entryId());
        if (target == null) {
          throw new KnowledgeConflict("Missing or wrong-kind knowledge entry " + update.entryId());
        }
        MemoryCategoryName.single(update.assignment(categories.apply(target)));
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
