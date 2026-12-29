package org.tubalabs.canai.board.memories;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Remove;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Write;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;

/** An individual decision on an immutable proposal. Only chat can propose writes here. */
@Builder(toBuilder = true)
public record EntryProposal(String filename, Optional<UUID> chatExchange,
                            Optional<AuditEntry> original, KnowledgeChange change,
                            boolean confirmed) implements MemoryProposal {
  public EntryProposal {
    if (change instanceof KnowledgeChange.Create != original.isEmpty()
        || change instanceof Write && chatExchange.isEmpty()
        || change instanceof Remove removal && !removal.entryId().equals(original.get().id())
        || change instanceof KnowledgeChange.Update update
            && !update.entryId().equals(original.get().id())) {
      throw new KnowledgeConflict("Inconsistent knowledge review target.");
    }
  }

  public String revision() {
    return original.map(AuditEntry::revision).orElse("");
  }

  public boolean productReplacement() {
    return change instanceof KnowledgeChange.Update && original.orElseThrow().product();
  }

  public String operation() {
    return switch (change) {
      case Remove ignored -> "remove";
      case KnowledgeChange.Update ignored -> "replace";
      case KnowledgeChange.Create ignored -> "create";
    };
  }

  @Override
  public String content() {
    return change instanceof Write write ? write.content() : original.orElseThrow().body();
  }

  public String summary() {
    return change instanceof Write write ? write.summary() : original.orElseThrow().summary();
  }

  public String category() {
    return switch (change) {
      case KnowledgeChange.Create create -> MemoryCategoryName.single(create.categories());
      case KnowledgeChange.Update update -> update.category();
      case Remove ignored -> original.orElseThrow().category();
    };
  }

  KnowledgeRequest request(Kind kind, Optional<String> body) {
    return new KnowledgeRequest(kind, summary(), category(), body.orElseGet(this::content));
  }

  public static EntryProposal resolve(KnowledgeSnapshot snapshot, Map<UUID, AuditEntry> entries,
      Optional<UUID> exchange, UUID id, Kind kind, KnowledgeChange change,
      Map<UUID, String> revisions) {
    final AuditEntry original = entries.get(id);
    if (change instanceof KnowledgeChange.Create ? original != null
        : original == null || original.product() != (kind == Kind.PRODUCT)
        || !original.revision().equals(revisions.get(id))) {
      throw new KnowledgeConflict("Missing, stale or wrong-kind knowledge entry " + id);
    }
    final String filename = snapshot.products().containsKey(id)
        ? snapshot.products().get(id).memoryId() : id + ".md";
    final EntryProposal proposal = new EntryProposal(filename, exchange,
        Optional.ofNullable(original), change, false);
    if (change instanceof Write) {
      proposal.request(kind, Optional.empty());
    }
    return proposal;
  }

  public boolean conflicts(MemorySuggestionDbo pending) {
    return original.filter(item -> item.id().equals(pending.entryId())
        || item.product() && filename.equals(pending.proposal().filename())).isPresent();
  }
}
