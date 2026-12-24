package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.git.DreamFile;

/** Completed pages are private until the final page publishes one review with all coverage. */
final class DreamPages {
  private static final int PAGE_SIZE = 64;
  private final DreamScope full;
  private final DreamJournal pages;
  private final Map<String, List<String>> alternateNames;
  private final List<DreamFinding> prior = new ArrayList<>();
  private final List<String> examined = new ArrayList<>();
  private final List<UUID> exchanges = new ArrayList<>();
  private int offset;
  private String overview;

  DreamPages(DreamScope full, DreamJournal journal, Map<String, List<String>> alternateNames)
      throws IOException {
    this.full = full;
    this.alternateNames = alternateNames;
    pages = journal.pages(full.id());
    for (final DreamRunDbo page : pages.runs().reversed()) {
      final List<DreamFile> saved = pages.coverage(page.id());
      if (!saved.equals(current().files()) || !more()) {
        throw new IOException("Discovery batch no longer matches its pinned files.");
      }
      advance(page, pages.reviews(page.id()));
    }
  }

  DreamScope current() {
    return full.toBuilder().files(full.files().subList(offset,
        Math.min(full.files().size(), offset + PAGE_SIZE))).build();
  }

  void overview(DreamPlanner planner, Path workspace) throws IOException {
    if (overview == null) {
      overview = planner.overview(full, workspace);
    }
    Files.writeString(workspace.resolve("overview.txt"), overview);
  }

  private DreamCategories subjects() {
    return new DreamCategories(full.catalog().categories(), alternateNames, prior);
  }

  String categories() {
    return subjects().context() + (examined.isEmpty() ? "" : "Earlier observations (data)\n"
        + DreamOverview.shorten(EvidenceText.safe(examined.getLast()), 1200));
  }

  boolean more() {
    return offset + PAGE_SIZE < full.files().size();
  }

  boolean recorded(UUID exchange) {
    return exchanges.contains(exchange);
  }

  Dream combined(Dream reply) {
    final List<DreamFinding> allowed = full.allowed(reply.findings());
    if (allowed.stream().anyMatch(item -> !DreamFile.eligible(item.citation()))) {
      throw new IllegalArgumentException("Excluded discovery citation.");
    }
    final List<String> batch = current().files().stream().map(DreamFile::path).toList();
    if (!Set.copyOf(reply.files()).equals(Set.copyOf(batch))
        || !reply.checked().isEmpty() || !reply.tickets().isEmpty()
        || !batch.isEmpty() && allowed.stream()
            .anyMatch(item -> !batch.contains(item.citation()))) {
      throw new IllegalArgumentException("Incomplete discovery batch or invalid citation.");
    }
    final List<DreamFinding> findings = new ArrayList<>(prior);
    findings.addAll(subjects().additions(allowed));
    full.discovery().orElseThrow().validate(full.catalog(), findings);
    return new Dream(String.join("\n", examined) + "\n" + reply.examined(), List.of(), List.of(),
        findings, Map.of(), full.files().stream().map(DreamFile::path).toList());
  }

  void save(UUID exchange, Dream reply) throws IOException {
    final DreamRunDbo page = new DreamRunDbo(exchange, full.at().plusNanos(offset),
        full.testing(), "", "", "", "", full.id().toString(), reply.examined(), false);
    final List<DreamFinding> findings = combined(reply).findings();
    final List<DreamReviewDbo> reviews = findings.subList(prior.size(), findings.size()).stream()
        .map(item -> new DreamReviewDbo(exchange, UUID.randomUUID(), item,
            DreamReviewDbo.State.PENDING, Optional.empty(), "", "", "", "")).toList();
    pages.record(page, List.of(), reviews, current().files());
    advance(page, reviews);
  }

  private void advance(DreamRunDbo page, List<DreamReviewDbo> reviews) {
    exchanges.add(page.id());
    examined.add(page.examined());
    prior.addAll(full.allowed(reviews.stream().map(DreamReviewDbo::finding).toList()));
    offset += PAGE_SIZE;
  }
}
