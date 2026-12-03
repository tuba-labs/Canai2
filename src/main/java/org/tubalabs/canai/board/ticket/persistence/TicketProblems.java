package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;
import org.tubalabs.canai.problems.ProblemProvider;

final class TicketProblems implements ProblemProvider {
  private final Path root;
  private final Map<Path, Problem> observed = new ConcurrentHashMap<>();

  TicketProblems(Path root) {
    this.root = root;
  }

  <T> T read(Path path, IoSupplier<T> operation) {
    try {
      return operation.get();
    } catch (final IllegalArgumentException | IOException e) {
      throw invalid(path, e.getMessage(), e);
    }
  }

  <T> Optional<T> inspect(Path path, IoSupplier<T> operation) {
    try {
      return Optional.of(read(path, operation));
    } catch (final TicketDataException e) {
      return Optional.empty();
    }
  }

  TicketDataException invalid(Path path, String reason, Throwable cause) {
    final String id = root.relativize(path).toString().replace('\\', '/');
    final String message = "Ticket storage " + id + ": " + reason;
    observed.put(path, new Problem(id, message, ProblemLevel.WARN));
    return new TicketDataException(message, cause);
  }

  void clear() {
    observed.clear();
  }

  @Override
  public List<Problem> problems() {
    return observed.values().stream().sorted(Comparator.comparing(Problem::problemId)).toList();
  }
}
