package org.tubalabs.canai.board.knowledge.usage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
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
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;

@Slf4j
public final class KnowledgeStatistics {
  private final UsageFiles files;

  public KnowledgeStatistics(Path board) throws IOException {
    files = new UsageFiles(board);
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
    for (final UUID entry : report.entries()) {
      final EntryVersionDbo text = text(pin.snapshot(), entry);
      files.record(text, new ObservationDbo(entry, text.version(), request.ticketId(),
          request.id(), request.type(), response.flatMap(TicketPromptResponseDbo::usedEngine)
              .orElse(request.requestedEngine()), request.timestamp(),
          response.map(TicketPromptResponseDbo::timestamp), report.result(entry)));
    }
  }

  public void rate(KnowledgeSnapshot snapshot, UUID review, Map<UUID, Integer> ratings)
      throws IOException {
    for (final Map.Entry<UUID, Integer> rating : ratings.entrySet()) {
      files.rate(text(snapshot, rating.getKey()), review, rating.getValue());
    }
  }

  private static EntryVersionDbo text(KnowledgeSnapshot snapshot, UUID entry) {
    final MemoryDbo product = snapshot.products().get(entry);
    return product != null ? EntryVersionDbo.product(product)
        : EntryVersionDbo.lesson(snapshot.lessons().get(entry));
  }

  public List<VersionStatistics> compare(EntryVersionDbo current) throws IOException {
    final List<VersionStatistics> versions = new ArrayList<>();
    versions.add(files.statistics(current));
    for (final EntryVersionDbo previous : files.previous(current)) {
      versions.add(files.statistics(previous));
    }
    return List.copyOf(versions);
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
