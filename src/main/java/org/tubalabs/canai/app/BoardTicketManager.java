package org.tubalabs.canai.app;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;
import org.tubalabs.canai.problems.ProblemProvider;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class BoardTicketManager implements ProblemProvider {
  private final BoardBaseStore boards;
  private final BoardMemoryManager memories;
  private final TicketIdGenerator ids;
  private final BoardSettingsManager settings;
  private final TicketDocuments documents;
  private final Map<Path, TicketGitRepoStorage> stores = new HashMap<>();

  public synchronized TicketGitRepoStorage forBoard(BoardBaseDbo board) throws IOException {
    final Path checkout = boards.checkoutDirectory(board);
    final TicketGitRepoStorage existing = stores.get(checkout);
    if (existing != null) {
      return existing;
    }
    final TicketGitRepoStorage opened = new TicketGitRepoStorage(checkout, ids, Clock.systemUTC(),
        () -> settings.loadTicketDefaults(board), documents);
    stores.put(checkout, opened);
    return opened;
  }

  @Override
  public List<Problem> problems() {
    final List<Problem> problems = new ArrayList<>();
    final List<BoardBaseDbo> registered;
    try {
      registered = boards.list();
    } catch (final IOException e) {
      return List.of(new Problem("ticket-boards", e.getMessage(), ProblemLevel.WARN));
    }
    for (final BoardBaseDbo board : registered) {
      try {
        final TicketGitRepoStorage store = forBoard(board);
        store.problems().forEach(problem -> problems.add(scoped(board, problem)));
        store.unresolvedMemories(memories.forBoard(board))
            .forEach(problem -> problems.add(scoped(board, problem)));
      } catch (final IOException e) {
        problems.add(new Problem(board.id() + "/tickets", e.getMessage(), ProblemLevel.WARN));
      }
    }
    return List.copyOf(problems);
  }

  /** Call after Git has changed the source checkout used by this board. */
  public void refresh(BoardBaseDbo board) throws IOException {
    forBoard(board).refresh();
    memories.forBoard(board).refresh();
  }

  private static Problem scoped(BoardBaseDbo board, Problem problem) {
    return new Problem(board.id() + "/" + problem.problemId(),
        board.name() + ": " + problem.name(), problem.level());
  }
}
