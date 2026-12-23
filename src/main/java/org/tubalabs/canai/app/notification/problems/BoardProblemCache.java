package org.tubalabs.canai.app.notification.problems;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardProblemSource.Snapshot;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.board.ticket.TicketId;

/** Publish only completed summaries. Raw issue identities belong to the alert pass alone. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class BoardProblemCache {
  private final BoardProblemSource source;
  private final Clock clock;
  private final Map<BoardBaseDbo, Check> completed = new ConcurrentHashMap<>();

  @Autowired
  BoardProblemCache(BoardProblemSource source) {
    this(source, Clock.systemUTC());
  }

  @EventListener(OwnershipAcquired.class)
  void reset() {
    completed.clear();
  }

  boolean due(BoardBaseDbo board, int seconds) {
    final Check check = completed.get(board);
    return check == null || !clock.instant().isBefore(check.finished().plusSeconds(seconds));
  }

  Snapshot refresh(BoardBaseDbo board) {
    final Snapshot snapshot;
    try {
      snapshot = source.read(board);
    } catch (final RuntimeException failure) {
      completed.put(board, new Check(clock.instant(), List.of(
          new Summary("STORAGE", "Board checks", "Current status unavailable"))));
      throw failure;
    }
    final List<Summary> items = new ArrayList<>();
    for (final BoardIssue issue : snapshot.issues()) {
      items.add(new Summary(issue.area().name(), issue.subject(), issue.description()));
    }
    snapshot.unknown().forEach(area -> items.add(
        new Summary(area.name(), "Board checks", "Current status unavailable")));
    completed.put(board, new Check(clock.instant(), List.copyOf(items)));
    return snapshot;
  }

  public Optional<List<Summary>> latest(BoardBaseDbo board) {
    return Optional.ofNullable(completed.get(board)).map(Check::items);
  }

  private record Check(Instant finished, List<Summary> items) {
  }

  public record Summary(String area, String subject, String description) {
    public boolean visible(Predicate<TicketId> accessible) {
      return !subject.startsWith("CA-") || accessible.test(new TicketId(subject));
    }
  }
}
