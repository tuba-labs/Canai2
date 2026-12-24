package org.tubalabs.canai.board.knowledge.usage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;

/** Until all destinations pass read-back, the originals themselves are the retry journal. */
@Slf4j
record ObservationMigration(LegacyObservations legacy, CategoryHistory history) {
  void migrate(TicketGitRepoStorage tickets) throws IOException {
    final Map<UUID, List<ObservationDbo>> exchanges = legacy.all().stream()
        .collect(Collectors.groupingBy(ObservationDbo::exchange, LinkedHashMap::new,
            Collectors.toList()));
    final Map<UUID, List<ObservationDbo>> categories = new LinkedHashMap<>();
    for (final List<ObservationDbo> rows : exchanges.values()) {
      final ObservationDbo first = rows.getFirst();
      final KnowledgeVersion pin;
      try {
        final String revision = tickets.prompts().exchange(first.ticket(), first.exchange())
            .map(TicketPromptExchange::request)
            .flatMap(TicketPromptExchange.Request::contextRevision)
            .orElseThrow();
        pin = KnowledgeVersion.read(tickets.checkout(), revision);
      } catch (final IOException | NoSuchElementException | TicketStorageException unavailable) {
        log.warn("Keeping legacy usage for exchange {} until its snapshot is available",
            first.exchange(), unavailable);
        continue;
      }
      for (final ObservationDbo row : rows) {
        final UsageCategory category = UsageCategory.resolve(pin, row.entry());
        if (!row.ticket().equals(first.ticket())
            || !category.text().version().equals(row.version())) {
          throw new IOException("Observation does not match its exchange snapshot " + row.id());
        }
        categories.computeIfAbsent(category.owner(), ignored -> new ArrayList<>()).add(row);
      }
    }
    final ObservationBatchDbo batch = new ObservationBatchDbo(categories);
    history.apply(batch);
    for (final UUID category : categories.keySet()) {
      verify(category, batch.changes(category));
    }
    for (final List<ObservationDbo> rows : categories.values()) {
      for (final ObservationDbo row : rows) {
        legacy.remove(row);
      }
    }
  }

  private void verify(UUID category, Map<ObservationDbo.Id, ObservationDbo> expected)
      throws IOException {
    history.read(category, saved -> {
      final ObservationDbo original = expected.get(saved.id());
      if (saved.equals(original) || original != null && original.completed().isEmpty()
          && saved.completed().isPresent() && saved.sameRequest(original)) {
        expected.remove(saved.id());
      }
    });
    if (!expected.isEmpty()) {
      throw new IOException("Could not verify migrated observation " + expected.keySet()
          .iterator().next());
    }
  }
}
