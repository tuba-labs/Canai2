package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.skills.InvalidSkill;
import org.tubalabs.canai.board.skills.SkillCatalog;
import org.tubalabs.canai.board.skills.SkillDbo;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.GitSkills;
import org.tubalabs.canai.integration.git.GitSkills.Change;
import org.tubalabs.canai.integration.git.GitSkills.Publication;
import org.tubalabs.canai.integration.git.GitSkills.Target;

@Service
@RequiredArgsConstructor
public class BoardSkills {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitSkills git;
  private final SkillLibraryCache cache;

  public void invalidate(BoardBaseDbo board) {
    synchronized (settings.branchLock(board)) {
      cache.invalidate(board);
    }
  }

  public Library open(BoardBaseDbo board, boolean refresh) throws IOException {
    synchronized (settings.branchLock(board)) {
      final BoardBranches branches = settings.loadBranches(board);
      if (!refresh) {
        final Optional<Library> cached = cache.find(board, branches,
            settings.cacheLifetimes(board).skills());
        if (cached.isPresent()) {
          return cached.get();
        }
      }
      cache.invalidate(board);
      final Target target = target(board, branches);
      final Library library = new Library(target.branch(), branches,
          new SkillCatalog(git.read(target)));
      cache.store(board, library);
      return library;
    }
  }

  public Review review(BoardBaseDbo board, String branch, String revision,
      Optional<String> directory, SkillDbo draft) throws IOException {
    final Library library = open(board, true);
    if (!library.branch().equals(branch) || !library.catalog().revision().equals(revision)) {
      throw new SkillConflict();
    }
    final Change change = library.catalog().review(directory, draft);
    return new Review(board.gitPath(), library.branches(), change);
  }

  public Publication save(BoardBaseDbo board, Review review) throws IOException {
    synchronized (settings.branchLock(board)) {
      cache.invalidate(board);
      check(board, review);
      return git.publish(target(board, review.branches()), review.change(),
          () -> writer(board, review));
    }
  }

  public Target testing(BoardBaseDbo board) throws IOException {
    return target(board, settings.loadBranches(board));
  }

  private Target target(BoardBaseDbo board, BoardBranches branches) throws IOException {
    final String branch = branches.testingBranch().orElse("");
    if (branch.isEmpty() || branch.equalsIgnoreCase("canai-board")
        || branch.toLowerCase(Locale.ROOT).startsWith("canai/")) {
      throw new InvalidSkill("In Board settings, choose a testing branch distinct from "
          + "ticket branches.");
    }
    return new Target(boards.sourceCheckoutDirectory(board), boards.remote(board), branch);
  }

  private GitRemote writer(BoardBaseDbo board, Review review) {
    try {
      check(board, review);
      return boards.publicationRemote(board);
    } catch (final IOException e) {
      throw new SkillConflict(e);
    }
  }

  private void check(BoardBaseDbo board, Review review) throws IOException {
    if (!board.gitPath().equals(review.repository())
        || !review.branches().equals(settings.loadBranches(board))
        || boards.find(board.id()).filter(board::equals).isEmpty()) {
      throw new SkillConflict();
    }
  }

  public record Library(String branch, BoardBranches branches, SkillCatalog catalog) {
  }

  public record Review(String repository, BoardBranches branches, Change change) {
  }
}
