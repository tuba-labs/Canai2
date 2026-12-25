package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardDisplayRefresh;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.http.BoardOverviewCache.Overview;

@Component
@RequiredArgsConstructor
final class BoardOpens {
  private final BoardActivity activity;
  private final BoardDisplayRefresh display;
  private final BoardOverviewCache overviews;
  private final Map<String, FutureTask<Overview>> pending = new ConcurrentHashMap<>();

  Overview open(BoardBaseDbo board, boolean explicit) throws IOException {
    final FutureTask<Overview> task = pending.computeIfAbsent(board.id(),
        ignored -> new FutureTask<>(() -> refresh(board, explicit)));
    task.run();
    try {
      return task.get();
    } catch (final InterruptedException failure) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while opening the board.", failure);
    } catch (final ExecutionException failure) {
      throw new IOException("Cannot refresh the board.", failure.getCause());
    } finally {
      if (task.isDone()) {
        pending.remove(board.id(), task);
      }
    }
  }

  private Overview refresh(BoardBaseDbo board, boolean explicit) throws IOException {
    final boolean reconnect = explicit || activity.paused(board.id());
    if (reconnect) {
      // Keep passive readers out until both ticket indexes and the overview are ready.
      activity.pause(board.id());
      display.reconnect(board);
    }
    final Overview overview = overviews.open(board);
    if (reconnect && overview.chats().isEmpty()) {
      throw new IOException("Investigations could not be refreshed.");
    }
    activity.opened(board.id());
    return overview;
  }
}
