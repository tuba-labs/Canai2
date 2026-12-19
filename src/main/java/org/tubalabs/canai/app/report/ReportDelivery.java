package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Coalesce closely spaced edits into one push while retaining every result in the article. */
@Service
@RequiredArgsConstructor
class ReportDelivery {
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final ReportAssembler assembler;
  private final ReportPublisher publisher;
  private final ApplicationEventPublisher events;
  private final Map<String, UUID> delivered = new ConcurrentHashMap<>();

  void deliver(BoardBaseDbo board) throws IOException {
    if (!settings.boardOverrides(board).publishBlog()) {
      return;
    }
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final UUID revision = store.testingRevision();
    if (revision.equals(delivered.get(board.id()))) {
      return;
    }
    final ReportJournal journal = new ReportJournal(store.checkout(), board);
    final List<PublicationDbo> catalog = new ArrayList<>(journal.published());
    recover(board, journal, catalog);
    for (final TicketId ticket : journal.tickets()) {
      final Optional<PublicationDbo> previous = catalog.stream()
          .filter(item -> item.ticket().equals(ticket)).findFirst();
      final List<Path> entries = journal.entries(ticket);
      if (entries.size() <= previous.map(PublicationDbo::revision).orElse(0)) {
        continue;
      }
      final BoardSettingsDbo current = settings.boardOverrides(board);
      if (!current.publishBlog()) {
        return;
      }
      final ReportEntryDbo entry = journal.entry(ticket, entries.getLast());
      final PublicationDbo next = new PublicationDbo(ticket, entry.revision(), entry.title(),
          entry.status(), previous.map(PublicationDbo::published)
              .orElseGet(() -> OffsetDateTime.now(ZoneOffset.UTC)),
          previous.map(PublicationDbo::details).orElse(current.includeBlogDetails()));
      final ReportSnapshot snapshot = store.readSnapshot(ticket,
          () -> assembler.assemble(store, journal, entries, next, catalog));
      journal.attempting(next);
      confirm(board, journal, catalog, next, entry, publisher.publish(board, snapshot));
    }
    delivered.put(board.id(), revision);
  }

  private void recover(BoardBaseDbo board, ReportJournal journal, List<PublicationDbo> catalog)
      throws IOException {
    final Optional<PublicationDbo> attempt = journal.attempt();
    if (attempt.isEmpty()) {
      return;
    }
    final PublicationDbo row = attempt.orElseThrow();
    if (!catalog.contains(row)) {
      final Optional<URI> url = publisher.recover(board, row.ticket(), row.revision());
      if (url.isPresent()) {
        final Path path = journal.entries(row.ticket()).get(row.revision() - 1);
        confirm(board, journal, catalog, row, journal.entry(row.ticket(), path), url.get());
        return;
      }
    }
    journal.clearAttempt();
  }

  private void confirm(BoardBaseDbo board, ReportJournal journal, List<PublicationDbo> catalog,
      PublicationDbo next, ReportEntryDbo entry, URI url) throws IOException {
    // Mark delivered before invoking listeners so a broken listener cannot replay an event.
    journal.confirm(next);
    journal.clearAttempt();
    final boolean updated = catalog.removeIf(row -> row.ticket().equals(next.ticket()));
    catalog.add(next);
    events.publishEvent(new ReportPublished(updated ? Type.REPUBLISHED : Type.PUBLISHED,
        board.id(), next.ticket(), url, entry.revision(), entry.iteration(), entry.status(),
        entry.at()));
  }
}
