package org.tubalabs.canai.http.dashboard;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

/** Read the recorded decisions once per round, independently of execution filters. */
@Service
@Slf4j
@RequiredArgsConstructor
class InterviewHistory {
  private final BoardTicketManager tickets;
  private final InvestigationManager investigations;

  Optional<InterviewReport> report(BoardBaseDbo board, long from, long to) {
    final Instant start = Instant.ofEpochMilli(from);
    final Instant end = Instant.ofEpochMilli(to);
    try {
      return Optional.of(report(board, time -> !time.isBefore(start) && time.isBefore(end)));
    } catch (final IOException | TicketStorageException failure) {
      log.warn("Cannot load interview results for {}", board.id(), failure);
      return Optional.empty();
    }
  }

  InterviewReport report(BoardBaseDbo board, Predicate<Instant> period) throws IOException {
    final InterviewResults chat = investigations.interviewResults(board, period);
    final TicketGitRepoStorage view = tickets.display(board);
    final TicketGitRepoStorage store = view.historyLoaded() ? view : tickets.forBoard(board);
    final Stream<TicketMetadata> archived = store.history().archiveMonths().stream()
        .flatMap(month -> store.history().listArchived(month).stream());
    final InterviewResults input = Stream.concat(store.tickets().listActive().stream(), archived)
        .map(TicketMetadata::id).distinct().flatMap(id -> store.input().history(id).stream())
        .filter(round -> round.state() == TicketInputDbo.State.RESUMED)
        .filter(round -> round.resumedAt().map(OffsetDateTime::toInstant)
            .filter(period).isPresent())
        .flatMap(round -> round.results().stream())
        .reduce(InterviewResults.EMPTY, InterviewResults::plus);
    return new InterviewReport(chat, input);
  }
}
