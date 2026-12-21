package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;

/** Serialize destination changes with push recovery, independently per board. */
@Service
@RequiredArgsConstructor
public class BlogPublishing {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final ReportDelivery delivery;
  private final Map<String, Object> locks = new ConcurrentHashMap<>();
  private final Map<BoardBaseDbo, String> status = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void reset() {
    status.clear();
  }

  public String status(BoardBaseDbo board) {
    return status.getOrDefault(board, "Waiting for the next publishing check.");
  }

  public void save(BoardBaseDbo board, boolean publish, boolean details, boolean integrate,
      Optional<String> url) throws IOException {
    synchronized (lock(board)) {
      if (integrate && !settings.blog(board).integrated()
          && new ReportJournal(boards.sourceCheckoutDirectory(board), board)
              .attempt().isPresent()) {
        throw new IllegalArgumentException("Finish the pending standalone publication before "
            + "switching. Enable standalone publishing and check delivery first.");
      }
      settings.savePublishing(board, publish, details, integrate, url);
      delivery.reset(board);
      status.remove(board);
    }
  }

  void deliver(BoardBaseDbo board) throws IOException {
    synchronized (lock(board)) {
      try {
        final ReportDelivery.Result result = delivery.deliver(board);
        if (result == ReportDelivery.Result.UNCHANGED) {
          return;
        }
        if (result == ReportDelivery.Result.BUILD_ACCEPTED) {
          status.put(board, "Development log published to canai-blog. GitHub accepted the "
              + "build request. Check Actions or your custom build for deployment status.");
        } else if (settings.blog(board).integrated()) {
          status.put(board, "Development log checked. No new website build requested.");
        } else {
          status.put(board, "Standalone publishing check complete. Check Pages for deployment.");
        }
      } catch (final WebsiteBuildException failure) {
        status.put(board, failure.getMessage());
        throw failure;
      } catch (final IOException | RuntimeException failure) {
        status.put(board, "Blog delivery failed. Check Contents write access, branch protection, "
            + "and any conflicting branch or local history. Retrying in one minute.");
        throw failure;
      }
    }
  }

  private Object lock(BoardBaseDbo board) {
    return locks.computeIfAbsent(board.id(), ignored -> new Object());
  }
}
