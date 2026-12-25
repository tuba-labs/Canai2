package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.git.DreamFile;

/** Full reviews page all three inputs without advancing scheduled coverage on partial success. */
final class FullReview {
  private final DreamScope full;
  private final DreamJournal journal;
  private final List<DreamBatchDbo> done = new ArrayList<>();

  FullReview(DreamScope full, DreamJournal journal) throws IOException {
    this.full = full;
    this.journal = journal;
    for (final DreamBatchDbo batch : journal.batches(full.id())) {
      if (!batch.run().equals(full.id()) || batch.index() != done.size() || !more()) {
        throw new IOException("Inconsistent full review checkpoint.");
      }
      validate(batch.reply());
      done.add(batch);
    }
  }

  DreamScope current() {
    return full.toBuilder().files(page(full.files(), 64)).checks(page(full.checks(), 10))
        .archives(page(full.archives(), 16)).build();
  }

  private <T> List<T> page(List<T> items, int size) {
    final int start = Math.min(done.size() * size, items.size());
    return items.subList(start, Math.min(start + size, items.size()));
  }

  boolean more() {
    final int next = done.size() + 1;
    return next * 64 < full.files().size() || next * 10 < full.checks().size()
        || next * 16 < full.archives().size();
  }

  boolean recorded(UUID exchange) {
    return done.stream().anyMatch(batch -> batch.exchange().equals(exchange));
  }

  void save(UUID exchange, Dream reply) throws IOException {
    validate(reply);
    final DreamBatchDbo batch = new DreamBatchDbo(full.id(), done.size(), exchange, reply);
    journal.batch(full.id(), batch);
    done.add(batch);
  }

  private void validate(Dream reply) {
    final DreamScope batch = current();
    batch.allowed(reply.findings());
    if (!Set.copyOf(reply.files()).equals(Set.copyOf(batch.files().stream()
        .map(DreamFile::path).toList())) || !Set.copyOf(reply.tickets())
        .equals(Set.copyOf(batch.tickets())) || !Set.copyOf(reply.checked())
        .equals(Set.copyOf(batch.checks().stream().map(DreamCheckDbo::entry).toList()))) {
      throw new IllegalArgumentException("Incomplete full review batch.");
    }
  }

  List<DreamFinding> prior() {
    return done.stream().flatMap(batch -> batch.reply().findings().stream()).toList();
  }

  Dream combined(Dream reply) {
    validate(reply);
    final List<DreamFinding> findings = new ArrayList<>(prior());
    findings.addAll(reply.findings());
    final Map<UUID, Integer> ratings = new HashMap<>(reply.generality());
    final StringBuilder examined = new StringBuilder();
    for (final DreamBatchDbo batch : done) {
      ratings.putAll(batch.reply().generality());
      examined.append(batch.reply().examined()).append('\n');
    }
    return new Dream(examined + reply.examined(), full.checks().stream()
        .map(DreamCheckDbo::entry).toList(), full.tickets(), findings, ratings,
        full.files().stream().map(DreamFile::path).toList());
  }
}
