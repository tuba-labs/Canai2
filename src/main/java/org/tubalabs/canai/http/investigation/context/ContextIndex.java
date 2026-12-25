package org.tubalabs.canai.http.investigation.context;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.knowledge.KnowledgeFilter;

/** Prepare once at draft load. No query or filter operation can request additional records. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ContextIndex {
  private final BoardTicketManager tickets;
  private final BoardMemoryManager memories;
  private final InvestigationManager investigations;
  private final BoardSettingsManager settings;
  private final ContextCapture capture;

  public record Snapshot(List<ContextRow> rows, boolean partial, boolean ticketsUnavailable) {
  }

  public Snapshot prepare(BoardBaseDbo board) throws IOException {
    final List<ContextRow> rows = new ArrayList<>();
    final Optional<TicketGitRepoStorage> display = tickets.cachedDisplay(board);
    boolean partial = display.map(view -> addTickets(view, rows)).orElse(true);
    final MemoryService catalog = memories.forBoard(board);
    catalog.categoryInstructions(catalog.listCategories()).forEach(item ->
        rows.add(ContextRow.category(item)));
    if (!memories.disabled(board)) {
      catalog.getMemories().forEach(item -> rows.add(ContextRow.knowledge("product",
          item.entryId(), KnowledgeFilter.fields(item))));
      memories.lessonsForBoard(board).display().forEach(item ->
          rows.add(ContextRow.knowledge("lesson", item.entryId(), KnowledgeFilter.fields(item))));
    }
    if (capture.supportsReferences(board)) {
      try {
        final InvestigationStore store = investigations.ordinary(board);
        final int lifetime = settings.cacheLifetimes(board).investigations();
        for (final Card card : store.list(lifetime, Instant.now())) {
          try {
            rows.add(ContextRow.investigation(card.item(), store.searchableMessages(card)));
          } catch (final IOException | NoSuchElementException missing) {
            partial = true;
          }
        }
      } catch (final IOException unavailable) {
        log.warn("Could not prepare investigation context for {}", board.id(), unavailable);
        partial = true;
      }
    }
    return new Snapshot(List.copyOf(rows), partial, display.isEmpty());
  }

  private boolean addTickets(TicketGitRepoStorage display, List<ContextRow> rows) {
    boolean partial = display.displayIncomplete();
    for (final TicketId id : display.cachedIds()) {
      if (!display.isYolo(id)) {
        try {
          rows.add(ContextRow.ticket(display, id));
        } catch (final TicketDataException | NoSuchElementException missing) {
          partial = true;
        }
      }
    }
    return partial;
  }
}
