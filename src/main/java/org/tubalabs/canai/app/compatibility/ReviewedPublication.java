package org.tubalabs.canai.app.compatibility;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSkills;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.GitSkills.Target;

@Service
@RequiredArgsConstructor
public class ReviewedPublication {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;
  private final BoardSkills skills;
  private final GitDocuments git;
  private final InstructionReview reviews;

  public String publish(BoardBaseDbo board, MigrationPlan plan) throws IOException {
    final Result review = plan.review();
    synchronized (settings.branchLock(board)) {
      final Target target = check(board, review);
      if (!git.tree(target).revision().equals(review.source().revision())
          || settings.loadTicketDefaults(board).suggestedDesignEngine()
              .filter(review.inputs().engine()::equals).isEmpty()) {
        throw stale();
      }
      final MemoryService products = memories.forBoard(board);
      synchronized (products) {
        products.refreshProducts();
        if (!products.current().snapshot().products().equals(review.inputs().entries())) {
          throw stale();
        }
        preserve(products, plan);
        final String commit = git.publish(target, review.source(), plan.changes(),
            () -> writer(board, review));
        reviews.invalidate(board);
        return commit;
      }
    }
  }

  private void preserve(MemoryService products, MigrationPlan plan) throws IOException {
    final Map<UUID, MemoryDbo> before = plan.review().inputs().entries();
    for (final MemoryDbo entry : plan.approved().values()) {
      final MemoryDbo previous = before.get(entry.entryId());
      if (!entry.equals(previous)) {
        products.saveReviewed(entry, previous == null ? "" : previous.revision());
      }
    }
    if (!plan.approved().isEmpty()) {
      products.refreshProducts();
      final Map<UUID, MemoryDbo> saved = products.current().snapshot().products();
      for (final MemoryDbo entry : plan.approved().values()) {
        final MemoryDbo current = saved.get(entry.entryId());
        if (current == null || !entry.memory().equals(current.memory())
            || !entry.memorySummary().equals(current.memorySummary())
            || !entry.category().equals(current.category())) {
          throw new IllegalStateException("Cannot confirm replacement Knowledge.");
        }
      }
    }
  }

  private Target check(BoardBaseDbo board, Result review) throws IOException {
    memories.requireEnabled(board);
    final Target target = skills.testing(board);
    if (!board.equals(review.inputs().board()) || !target.branch().equals(review.inputs().branch())
        || boards.find(board.id()).filter(board::equals).isEmpty()) {
      throw stale();
    }
    return target;
  }

  private GitRemote writer(BoardBaseDbo board, Result review) {
    try {
      check(board, review);
      return boards.publicationRemote(board);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static IllegalStateException stale() {
    return new IllegalStateException("Repository or Knowledge changed. Run a new review.");
  }
}
