package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.JobHistory;
import org.tubalabs.canai.app.jobs.JobHistory.History;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.integration.git.GitBranchSync;
import org.tubalabs.canai.integration.git.GitBranchSync.Heads;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.github.GitHubAppException;

/** Track branch health without reusing revisions. Each worker fetches the current testing head. */
@Component
@RequiredArgsConstructor
public class BoardReadiness {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitBranchSync git;
  private final JobHistory history;
  private final Map<String, Failure> failures = new ConcurrentHashMap<>();
  private final Map<String, BoardBranches> checked = new ConcurrentHashMap<>();

  /** An empty failure cache immediately after restart is not a successful remote check. */
  public boolean checked(BoardBaseDbo board) {
    return configured(board).map(branches -> !missing(branches).isEmpty()
        || branches.equals(checked.get(board.id()))).orElse(true);
  }

  public List<String> problems(BoardBaseDbo board) {
    return configured(board).map(branches -> failure(board, branches)
        .map(Failure::messages).orElseGet(() -> missing(branches)))
        .orElseGet(() -> List.of("Cannot read branch settings. Check the board configuration."));
  }

  public boolean canAttempt(BoardBaseDbo board, Instant now) {
    return configured(board).filter(branches -> missing(branches).isEmpty())
        .filter(branches -> failure(board, branches)
            .filter(problem -> now.isBefore(problem.retryAt())).isEmpty()).isPresent();
  }

  private Optional<BoardBranches> configured(BoardBaseDbo board) {
    try {
      return Optional.of(settings.loadBranches(board));
    } catch (final IOException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  public Optional<Source> refresh(BoardBaseDbo board) {
    final History runs = history.forJob(board, BoardJob.BRANCHES);
    final boolean record = runs.start(Instant.now(), 0);
    try {
      final Optional<Source> result = configured(board).filter(b -> missing(b).isEmpty())
          .flatMap(branches -> refresh(board, branches));
      if (record) {
        runs.finish(Instant.now(), result.isPresent() ? "Successful" : "Warning",
            result.map(Source::commit).orElseGet(() -> String.join(" ", problems(board))));
      }
      return result;
    } catch (final RuntimeException e) {
      if (record) {
        runs.finish(Instant.now(), "Failed", "Branch check failed.");
      }
      throw e;
    }
  }

  private Optional<Source> refresh(BoardBaseDbo board, BoardBranches branches) {
    final String test = branches.testingBranch().orElseThrow();
    final String deploy = branches.deploymentBranch().orElseThrow();
    final List<String> messages = new ArrayList<>();
    try {
      final Heads heads = git.refresh(boards.checkoutDirectory(board), boards.remote(board),
          test, deploy);
      if (heads.testing().isEmpty()) {
        messages.add("Testing branch “" + test + "” was not found on the remote.");
      }
      if (heads.deployment().isEmpty()) {
        messages.add("Deployment branch “" + deploy + "” was not found on the remote.");
      }
      if (messages.isEmpty()) {
        if (configured(board).filter(branches::equals).isEmpty()) {
          return Optional.empty();
        }
        failures.remove(board.id());
        checked.put(board.id(), branches);
        return Optional.of(new Source(branches, heads.testing().orElseThrow()));
      }
    } catch (final GitHubAppException e) {
      messages.add("GitHub App access failed. Check the installation and Contents permissions.");
    } catch (final GitCheckoutException | IOException e) {
      messages.add("Cannot read “" + deploy + "” or fetch “" + test
          + "”. Check the remote, network and repository access.");
    }
    failures.put(board.id(), new Failure(branches, List.copyOf(messages),
        Instant.now().plusSeconds(60)));
    checked.put(board.id(), branches);
    return Optional.empty();
  }

  private Optional<Failure> failure(BoardBaseDbo board, BoardBranches branches) {
    return Optional.ofNullable(failures.get(board.id())).filter(f -> f.branches().equals(branches));
  }

  private static List<String> missing(BoardBranches branches) {
    final List<String> messages = new ArrayList<>();
    if (branches.testingBranch().isEmpty()) {
      messages.add("Choose a testing branch in Board settings.");
    }
    if (branches.deploymentBranch().isEmpty()) {
      messages.add("Choose a deployment branch in Board settings.");
    }
    return List.copyOf(messages);
  }

  public record Source(BoardBranches branches, String commit) {
  }

  private record Failure(BoardBranches branches, List<String> messages, Instant retryAt) {
  }
}
