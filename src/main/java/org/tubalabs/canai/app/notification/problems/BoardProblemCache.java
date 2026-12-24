package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardIssue.Area;
import org.tubalabs.canai.app.notification.problems.BoardProblemSource.Snapshot;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.problems.Problem;

/** Reads reuse saved results. Ticket inspection runs outside the publication lock. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
public final class BoardProblemCache {
  private final BoardProblemSource source;
  private final ProblemCacheRepository repository;
  private final Clock clock;
  private final Map<BoardBaseDbo, AtomicReference<State>> entries = new ConcurrentHashMap<>();

  @Autowired
  BoardProblemCache(BoardProblemSource source, ProblemCacheRepository repository) {
    this(source, repository, Clock.systemUTC());
  }

  @EventListener(OwnershipAcquired.class)
  void reset() {
    entries.clear();
  }

  private AtomicReference<State> entry(BoardBaseDbo board) {
    return entries.computeIfAbsent(board, key -> new AtomicReference<>(restore(key)));
  }

  private State restore(BoardBaseDbo board) {
    try {
      return new State(repository.load(board), Optional.empty());
    } catch (final IOException | RuntimeException failure) {
      log.warn("Could not restore Problems for {}", board.id());
      return new State(Optional.empty(), Optional.of(clock.instant()));
    }
  }

  public void invalidate(BoardBaseDbo board) throws IOException {
    final AtomicReference<State> slot = entry(board);
    synchronized (slot) {
      publish(board, slot, Optional.empty());
    }
  }

  boolean due(BoardBaseDbo board, int seconds) {
    final AtomicReference<State> slot = entry(board);
    final State current = slot.get();
    final Optional<Instant> since = current.failure().or(() -> current.saved().map(Check::at));
    if (since.isPresent()) {
      return !clock.instant().isBefore(since.get().plusSeconds(seconds));
    }
    // Frequent deployments must neither run a cold scan nor keep postponing the first check.
    synchronized (slot) {
      if (slot.get() == current) {
        try {
          publish(board, slot, Optional.empty());
        } catch (final IOException failure) {
          slot.set(new State(Optional.empty(), Optional.of(clock.instant())));
          log.warn("Could not initialize Problems for {}", board.id(), failure);
        }
      }
    }
    return false;
  }

  void refresh(BoardBaseDbo board) {
    final AtomicReference<State> slot = entry(board);
    final State before = slot.get();
    try {
      final Snapshot result = source.read(board);
      synchronized (slot) {
        if (slot.get() != before) {
          return;
        }
        publish(board, slot, Optional.of(result));
      }
    } catch (final IOException | RuntimeException failure) {
      slot.compareAndSet(before, new State(before.saved(), Optional.of(clock.instant())));
      log.warn("Could not refresh Problems for {}", board.id(), failure);
    }
  }

  private void publish(BoardBaseDbo board, AtomicReference<State> slot, Optional<Snapshot> result)
      throws IOException {
    final Check check = new Check(clock.instant(), result);
    repository.save(board, check);
    slot.set(new State(Optional.of(check), Optional.empty()));
  }

  Optional<Snapshot> snapshot(BoardBaseDbo board) {
    return entry(board).get().saved().flatMap(Check::result);
  }

  public Report report(BoardBaseDbo board) {
    final State state = entry(board).get();
    final Optional<Check> completed = state.saved().filter(check -> check.result().isPresent());
    final Optional<Snapshot> result = completed.flatMap(Check::result);
    return new Report(completed.map(Check::at), result.map(Snapshot::details).orElse(List.of()),
        state.failure().isPresent(), result.filter(check ->
            check.unknown().contains(Area.TICKETS)).isPresent());
  }

  public Optional<List<Summary>> latest(BoardBaseDbo board) {
    return snapshot(board).map(snapshot -> {
      final List<Summary> items = new ArrayList<>();
      for (final BoardIssue issue : snapshot.issues()) {
        items.add(new Summary(issue.area().name(), issue.subject(), issue.description()));
      }
      snapshot.unknown().stream().sorted().forEach(area -> items.add(
          new Summary(area.name(), "Board checks", "Current status unavailable")));
      return List.copyOf(items);
    });
  }

  record Check(Instant at, Optional<Snapshot> result) {
  }

  private record State(Optional<Check> saved, Optional<Instant> failure) {
  }

  public record Report(Optional<Instant> finished, List<Problem> items, boolean failed,
                       boolean unavailable) {
  }

  public record Summary(String area, String subject, String description) {
    public boolean visible(Predicate<TicketId> accessible) {
      return !subject.startsWith("CA-") || accessible.test(new TicketId(subject));
    }
  }
}
