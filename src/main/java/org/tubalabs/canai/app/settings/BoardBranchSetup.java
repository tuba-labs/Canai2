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

@Service
@RequiredArgsConstructor
public final class BoardBranchSetup {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitBranchSetup git;

  public Map<String, String> heads(BoardBaseDbo board) throws IOException {
    return git.heads(boards.sourceCheckoutDirectory(board), boards.remote(board));
  }

  public BranchPlan review(BoardBaseDbo board, String testing, String deployment, String source)
      throws IOException {
    final BoardSettingsDbo current = settings.boardOverrides(board);
    final BranchPlan plan = BranchPlan.review(current.branches(), heads(board), testing,
        deployment, source);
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
      plan.verify(heads(board));
      if (!plan.missing().isEmpty()) {
        git.create(boards.sourceCheckoutDirectory(board), boards.publicationRemote(board),
            plan.source(), plan.commit(), plan.missing());
        final Map<String, String> confirmed = heads(board);
        if (!confirmed.containsKey(plan.testing()) || !confirmed.containsKey(plan.deployment())) {
          throw new IllegalArgumentException("Could not confirm both branches. Check the remote.");
        }
      }
      if (!updated.branches().equals(current.branches())) {
        settings.saveBoardSettings(board, updated);
      }
    }
  }

  private BoardSettingsDbo validate(BoardBaseDbo board, BoardSettingsDbo current,
      BranchPlan plan) {
    final BoardSettingsDbo updated = current.toBuilder()
        .testingBranch(Optional.of(plan.testing())).deploymentBranch(Optional.of(plan.deployment()))
        .build();
    return settings.validateOverrides(board, updated);
  }
}
