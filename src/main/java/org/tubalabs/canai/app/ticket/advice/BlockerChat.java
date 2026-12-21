package org.tubalabs.canai.app.ticket.advice;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.advice.TicketAdviceService.Snapshot;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.advice.AdviceSubject;
import org.tubalabs.canai.board.ticket.advice.BlockerContext;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@Service
@Slf4j
@RequiredArgsConstructor
public class BlockerChat {
  private final BoardTicketManager tickets;
  private final TicketAdviceService advice;
  private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

  public AdviceConversation read(BoardBaseDbo board, AdviceSubject subject) throws IOException {
    final List<BlockerMessageDbo> legacy = previous(board, subject);
    final Snapshot chat = advice.snapshot(board, subject.topic());
    return AdviceConversation.snapshot(legacy, chat.history(), chat.progress());
  }

  public AdviceConversation send(BoardBaseDbo board, AdviceSubject subject, String revision,
      String message) throws IOException {
    final List<BlockerMessageDbo> legacy = previous(board, subject);
    final Snapshot chat = advice.snapshot(board, subject.topic());
    final AdviceConversation current = AdviceConversation.snapshot(legacy, chat.history(),
        chat.progress());
    if (current.live().isPresent() || !current.revision().equals(revision)) {
      throw new ConversationChanged();
    }
    final AdviceRun run;
    try {
      run = advice.begin(board, subject.topic(), chat.history().map(Conversation::revision),
          message);
    } catch (final TicketOptimisticLockingException changed) {
      throw new NoSuchElementException("This blocker changed.", changed);
    } catch (final InvestigationConflict stale) {
      throw new ConversationChanged();
    }
    try {
      final AdviceConversation started = AdviceConversation.snapshot(legacy,
          Optional.of(run.chat()), Optional.of(run.progress()));
      workers.execute(() -> {
        try (run) {
          run.execute(report -> {});
        } catch (final IOException | RuntimeException failure) {
          log.warn("Advice for {} failed ({})", subject, failure.getClass().getSimpleName());
        }
      });
      return started;
    } catch (final RuntimeException | Error failure) {
      run.close();
      throw failure;
    }
  }

  private List<BlockerMessageDbo> previous(BoardBaseDbo board, AdviceSubject subject)
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    if (advice.dependency(board, store, subject.topic()).isPresent()) {
      return List.of();
    }
    return store.readConsistently(subject.ticketId(), () -> {
      new BlockerContext(store, subject).requireCurrent();
      return store.blockerMessages().history(subject);
    });
  }

  @PreDestroy
  void close() {
    workers.shutdownNow();
    workers.close();
  }

  public static final class ConversationChanged extends RuntimeException {
  }
}
