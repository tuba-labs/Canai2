package org.tubalabs.canai.board.knowledge.usage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;

@Slf4j
public final class KnowledgeStatistics {
  private final UsageFiles files;

  public KnowledgeStatistics(Path board) throws IOException {
    files = new UsageFiles(board);
  }

  public void verify() throws IOException {
    files.verify();
  }

  /** Finish interrupted exchanges before Git stages or replaces board history. */
  public static <T> T checkpoint(Path board, IoSupplier<T> operation) throws IOException {
    return new UsageFiles(board).exclusive(operation);
  }

  /** Always acquire ticket ownership before usage ownership when consulting prompt history. */
  public static void migrate(TicketGitRepoStorage tickets) throws IOException {
    final UsageFiles history = new UsageFiles(tickets.checkout());
    if (!tickets.checkpoint(() -> history.exclusive(() -> {
      history.migrate(tickets);
      return true;
    }))) {
      throw new IOException("Board busy during knowledge usage migration.");
    }
  }

  public void observe(KnowledgeVersion pin, Set<UUID> supplied, TicketPromptRequestDbo request,
      Optional<TicketPromptResponseDbo> response) throws IOException {
    if (response.isPresent() && (!request.id().equals(response.get().id())
        || !request.ticketId().equals(response.get().ticketId()))) {
      return;
    }
    if (!request.type().tracksKnowledge()
        || request.contextRevision().filter(pin.revision()::equals).isEmpty()) {
      return;
    }
    final UsageReport report = new UsageReport(supplied, response
        .filter(TicketPromptResponseDbo::successfullyCalled)
        .flatMap(reply -> UsageReport.parse(reply.message(), pin.snapshot())));
    files.exclusive(() -> {
      final Map<UUID, List<ObservationDbo>> categories = new LinkedHashMap<>();
      for (final UUID entry : report.entries()) {
        final UsageCategory category = UsageCategory.resolve(pin, entry);
        files.retain(category.text());
        final ObservationDbo row = new ObservationDbo(entry, category.text().version(),
            request.ticketId(), request.id(), request.type(),
            response.flatMap(TicketPromptResponseDbo::usedEngine)
                .orElse(request.requestedEngine()),
            request.timestamp(), response.map(TicketPromptResponseDbo::timestamp),
            report.result(entry));
        categories.computeIfAbsent(category.owner(), ignored -> new ArrayList<>()).add(row);
      }
      files.record(new ObservationBatchDbo(categories));
      return null;
    });
  }

  public void rate(KnowledgeSnapshot snapshot, UUID review, Map<UUID, Integer> ratings)
      throws IOException {
    files.exclusive(() -> {
      for (final Map.Entry<UUID, Integer> rating : ratings.entrySet()) {
        files.rate(text(snapshot, rating.getKey()), review, rating.getValue());
      }
      return null;
    });
  }

  private static EntryVersionDbo text(KnowledgeSnapshot snapshot, UUID entry) {
    final MemoryDbo product = snapshot.products().get(entry);
    return product != null ? EntryVersionDbo.product(product)
        : EntryVersionDbo.lesson(snapshot.lessons().get(entry));
  }

  public List<VersionStatistics> compare(EntryVersionDbo current) throws IOException {
    return files.exclusive(() -> files.compare(current));
  }

  /** Keep superseded text even if it never reached a prompt or a review. */
  public static void retainChanges(Path board, KnowledgeSnapshot before, KnowledgeSnapshot after) {
    try {
      final UsageFiles history = new UsageFiles(board);
      for (final MemoryDbo item : before.products().values()) {
        final MemoryDbo next = after.products().get(item.entryId());
        if (next != null && (!item.memory().equals(next.memory())
            || !item.memorySummary().equals(next.memorySummary()))) {
          history.retain(EntryVersionDbo.product(item));
        }
      }
      for (final LessonDbo item : before.lessons().values()) {
        final LessonDbo next = after.lessons().get(item.entryId());
        if (next != null && (!item.content().equals(next.content())
            || !item.summary().equals(next.summary()))) {
          history.retain(EntryVersionDbo.lesson(item));
        }
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not retain previous knowledge text", e);
    }
  }
}
