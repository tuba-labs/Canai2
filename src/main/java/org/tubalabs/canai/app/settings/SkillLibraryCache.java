package org.tubalabs.canai.app.settings;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSkills.Library;
import org.tubalabs.canai.board.BoardBranches;

/** BoardSkills serializes reads and publication under the board's branch lock. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class SkillLibraryCache {
  private final Clock clock;
  private final Map<String, Entry> libraries = new ConcurrentHashMap<>();

  SkillLibraryCache() {
    this(Clock.systemUTC());
  }

  Optional<Library> find(BoardBaseDbo board, BoardBranches branches, int seconds) {
    return Optional.ofNullable(libraries.get(board.id()))
        .filter(entry -> entry.board().equals(board) && entry.library().branches().equals(branches)
            && clock.instant().isBefore(entry.loaded().plusSeconds(seconds)))
        .map(Entry::library);
  }

  void store(BoardBaseDbo board, Library library) {
    libraries.put(board.id(), new Entry(board, library, clock.instant()));
  }

  void invalidate(BoardBaseDbo board) {
    libraries.remove(board.id());
  }

  @EventListener(OwnershipAcquired.class)
  void clear() {
    libraries.clear();
  }

  private record Entry(BoardBaseDbo board, Library library, Instant loaded) {
  }
}
