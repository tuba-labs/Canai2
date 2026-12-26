package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.git.GitBranchSetup;
import org.tubalabs.canai.integration.git.GitBranchSetup.Listing;

@Service
@RequiredArgsConstructor
public final class BoardBranchSetup {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitBranchSetup git;

  public Listing list(BoardBaseDbo board) throws IOException {
    return git.list(boards.sourceCheckoutDirectory(board), boards.remote(board));
  }

  public BranchPlan reviewInitialization(BoardBaseDbo board) throws IOException {
    final BoardSettingsDbo current = settings.boardOverrides(board);
    final BranchPlan plan = BranchPlan.initial(current.branches());
    validate(board, current, plan);
    if (!list(board).emptyRemote()) {
      throw new IllegalArgumentException("The repository has changed. Review the branches again.");
    }
    return plan;
  }

  public BranchPlan review(BoardBaseDbo board, String testing, String source)
      throws IOException {
    final BoardSettingsDbo current = settings.boardOverrides(board);
    final BranchPlan plan = BranchPlan.review(current.branches(), list(board).heads(),
        testing, source);
    validate(board, current, plan);
    return plan;
  }

  public void save(BoardBaseDbo board, BranchPlan plan) throws IOException {
    synchronized (settings.branchLock(board)) {
      final BoardSettingsDbo current = settings.boardOverrides(board);
      if (!current.branches().equals(plan.previous())) {
        throw new IllegalArgumentException("Board branches changed. Review the saved selections.");
      }
      final BoardSettingsDbo updated = validate(board, current, plan);
      if (plan.initialize()) {
        git.initialize(boards.sourceCheckoutDirectory(board), boards.publicationRemote(board));
      } else {
        configure(board, plan);
      }
      if (!updated.branches().equals(current.branches())) {
        settings.saveBoardSettings(board, updated);
      }
    }
  }

  private void configure(BoardBaseDbo board, BranchPlan plan) throws IOException {
    plan.verify(list(board).heads());
    if (!plan.missing().isEmpty()) {
      git.create(boards.sourceCheckoutDirectory(board), boards.publicationRemote(board),
          plan.source(), plan.commit(), plan.missing());
      final Map<String, String> confirmed = list(board).heads();
      if (!confirmed.containsKey(plan.testing())) {
        throw new IllegalArgumentException("Could not confirm the testing branch. Check the remote.");
      }
    }
  }

  private BoardSettingsDbo validate(BoardBaseDbo board, BoardSettingsDbo current,
      BranchPlan plan) {
    final BoardSettingsDbo updated = current.toBuilder()
        .testingBranch(Optional.of(plan.testing()))
        .build();
    return settings.validateOverrides(board, updated);
  }
}
