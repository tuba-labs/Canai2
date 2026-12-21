package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.integration.McpConfigException;
import org.tubalabs.canai.integration.ai.codex.CodexMcpConfig;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMcpInstallation;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Result;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Target;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Service
@RequiredArgsConstructor
public class BoardMcpInstallation {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitMcpInstallation git;
  private final BoardMcpEndpoints endpoints;

  public Status inspect(BoardBaseDbo board) {
    return run(board, Optional.empty());
  }

  public Status install(BoardBaseDbo board, String testing, String deployment, String revision) {
    synchronized (settings.branchLock(board)) {
      return run(board, Optional.of(new Submission(testing, deployment, revision)));
    }
  }

  private Status run(BoardBaseDbo board, Optional<Submission> request) {
    String testing = "";
    String deployment = "";
    try {
      final BoardBranches branches = settings.loadBranches(board);
      testing = branches.testingBranch().orElse("");
      deployment = branches.deploymentBranch().orElse("");
      if (testing.isEmpty() || testing.equalsIgnoreCase(deployment)) {
        throw new McpConfigException("Save a testing branch distinct from deployment.");
      }
      if (request.isPresent()) {
        request.orElseThrow().requireMatch(testing, deployment);
      }
      final CodexMcpConfig config = new CodexMcpConfig(endpoints.forBoard(board));
      final Target target = new Target(boards.checkoutDirectory(board), boards.remote(board),
          testing, config::appendTo);
      if (request.isEmpty()) {
        return new Status(testing, deployment, git.inspect(target));
      }
      final Result result = git.install(target, request.orElseThrow().revision(),
          () -> writer(board, branches));
      return new Status(testing, deployment, result);
    } catch (final McpConfigException e) {
      return new Status(testing, deployment, Result.attention("", e.getMessage()));
    } catch (final GitHubAppException e) {
      return new Status(testing, deployment, Result.attention("",
          "Check GitHub App repository access and contents permissions, then check status again."));
    } catch (final IOException | IllegalArgumentException | GitCheckoutException e) {
      return new Status(testing, deployment, Result.attention("",
          "Check the saved branches and the source checkout, then reload Board settings."));
    }
  }

  private GitRemote writer(BoardBaseDbo board, BoardBranches expected) {
    try {
      if (settings.loadBranches(board).equals(expected)) {
        return boards.publicationRemote(board);
      }
      throw new McpConfigException("Saved branches changed. Reload Board settings.");
    } catch (final IOException e) {
      throw new McpConfigException("Could not verify saved branches. Reload Board settings.", e);
    }
  }

  public record Status(String testing, String deployment, Result result) {
  }

  private record Submission(String testing, String deployment, String revision) {
    void requireMatch(String savedTesting, String savedDeployment) {
      if (!savedTesting.equals(testing) || !savedDeployment.equals(deployment)) {
        throw new McpConfigException("Saved branches changed. Reload Board settings.");
      }
    }
  }
}
