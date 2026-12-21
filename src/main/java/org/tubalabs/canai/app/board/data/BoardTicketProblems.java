package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;
import org.tubalabs.canai.problems.ProblemProvider;

@Component
@RequiredArgsConstructor
public class BoardTicketProblems implements ProblemProvider {
  public static final String KNOWLEDGE_UNAVAILABLE = "knowledge/categories";

  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardTicketManager tickets;
  private final Optional<BoardSynchronization> synchronization;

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
        forBoard(board).forEach(problem -> problems.add(scoped(board, problem)));
      } catch (final IOException e) {
        problems.add(new Problem(board.id() + "/tickets", e.getMessage(), ProblemLevel.WARN));
      }
    }
    return List.copyOf(problems);
  }

  public List<Problem> forBoard(BoardBaseDbo board) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final List<Problem> problems = new ArrayList<>(store.problems());
    try {
      if (!memories.disabled(board)) {
        problems.addAll(store.unresolvedMemories(memories.forBoard(board)));
      }
    } catch (final UncheckedIOException e) {
      problems.add(new Problem(KNOWLEDGE_UNAVAILABLE, "Knowledge categories are unavailable.",
          ProblemLevel.WARN));
    }
    synchronization.flatMap(sync -> sync.problem(board)).ifPresent(problems::add);
    return List.copyOf(problems);
  }

  public boolean historyChecked(BoardBaseDbo board) {
    return synchronization.map(sync -> sync.checked(board)).orElse(true);
  }

  private static Problem scoped(BoardBaseDbo board, Problem problem) {
    return new Problem(board.id() + "/" + problem.problemId(),
        board.name() + ": " + problem.name(), problem.level());
  }
}
