package org.tubalabs.canai.app.codebase;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.context.RepositoryContexts;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartPendingException;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
class CodebaseSchedule {
  private final RestartAdmission admission;
  private final BoardBaseService boards;
  private final CodebaseMemory memory;
  private final RepositoryContexts contexts;
  private final AtomicBoolean running = new AtomicBoolean();

  @Scheduled(fixedDelay = 30000, initialDelay = 5000)
  void poll() throws IOException {
    final Optional<Permit> scan = admission.background();
    if (scan.isEmpty()) {
      return;
    }
    try (final Permit ignored = scan.orElseThrow()) {
      if (!running.compareAndSet(false, true)) {
        return;
      }
      try {
        final List<BoardBaseDbo> registered = boards.list();
        Thread.startVirtualThread(() -> {
          try {
            for (final BoardBaseDbo board : registered) {
              try (final Permit task = admission.interruptibleBackground()) {
                memory.refresh(board);
                contexts.refresh(board);
                if (Thread.currentThread().isInterrupted()) {
                  return;
                }
              } catch (final RestartPendingException preparing) {
                return;
              }
            }
          } finally {
            running.set(false);
          }
        });
      } catch (final IOException | RuntimeException | Error failure) {
        running.set(false);
        throw failure;
      }
    }
  }
}
