package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitMcpInstallation.State.CURRENT;
import static org.tubalabs.canai.integration.git.GitMcpInstallation.State.MISSING;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.McpConfigException;

@Component
final class GitMcpInstallationCli implements GitMcpInstallation {
  private static final String CHANGED = "Testing changed. Check status again before installing.";

  @Override
  public Result inspect(Target target) {
    synchronized (GitTestingCheckout.lock(target.checkout())) {
      return examine(target, Optional.empty());
    }
  }

  @Override
  public Result install(Target target, String expected, Supplier<GitRemote> publication) {
    synchronized (GitTestingCheckout.lock(target.checkout())) {
      return examine(target, Optional.of(new Request(expected, publication)));
    }
  }

  private Result examine(Target target, Optional<Request> request) {
    final GitPublication source = new GitPublication(target.checkout(), target.remote());
    final McpCommit commits = new McpCommit(target.checkout(), target.branch());
    final McpConfigTree tree = new McpConfigTree(target.checkout());
    String revision = "";
    try {
      revision = head(source, target.branch());
      if (request.isPresent() && !revision.equals(request.orElseThrow().expected())) {
        return Result.attention(revision, CHANGED);
      }
      final Optional<String> content = target.edit().apply(tree.read(revision));
      final Optional<String> pending = commits.checkpoint();
      commits.checkRecovery(pending, revision, content);
      if (request.isEmpty()) {
        return new Result(revision, content.isPresent() ? MISSING : CURRENT,
            pending.isPresent() ? recoveryMessage(content) : "");
      }
      if (content.isEmpty()) {
        pending.ifPresent(commits::clear);
        return refresh(target, revision, "Configuration verified.");
      }
      final String candidate = commits.prepare(revision, content.orElseThrow(), pending);
      return publish(target, request.orElseThrow(), candidate, source, commits);
    } catch (final McpConfigException e) {
      return Result.attention(revision, e.getMessage());
    } catch (final GitCheckoutException e) {
      return Result.attention(revision, "Check repository access, the saved branch and the "
          + "local checkout, then check status again.");
    }
  }

  private String head(GitPublication source, String branch) {
    final String ref = "refs/heads/" + branch;
    final String advertised = source.read(Set.of(ref)).get(ref);
    if (advertised == null) {
      throw new McpConfigException("Testing branch missing. Restore it or save another branch.");
    }
    if (!advertised.equals(source.fetch(branch))) {
      throw new McpConfigException(CHANGED);
    }
    return advertised;
  }

  private String recoveryMessage(Optional<String> edit) {
    return edit.isPresent() ? "Installation interrupted. Install again to retry the saved commit."
        : "Publication verified. Refresh the source checkout to finish.";
  }

  private Result publish(Target target, Request request, String candidate, GitPublication source,
      McpCommit commits) {
    try {
      final GitRemote writer = request.publication().get();
      if (!target.remote().url().equals(writer.url())) {
        throw new McpConfigException("Repository changed. Reload Board settings.");
      }
      new GitPublication(target.checkout(), writer)
          .advance(target.branch(), request.expected(), candidate, true);
      final String tip = head(source, target.branch());
      if (target.edit().apply(new McpConfigTree(target.checkout()).read(tip)).isPresent()
          || !run(target.checkout(), "merge-base", "--is-ancestor", candidate, tip).ok()) {
        return Result.attention(tip, CHANGED);
      }
      commits.clear(candidate);
      return refresh(target, tip, "Configuration published and verified.");
    } catch (final GitCheckoutException e) {
      return Result.attention(request.expected(), "Publication unconfirmed. Check status again "
          + "and review write access, branch protection and concurrent updates before retrying.");
    }
  }

  private Result refresh(Target target, String revision, String message) {
    try {
      GitTestingCheckout.update(target.checkout(), target.branch(), revision);
      return new Result(revision, CURRENT, message + " Source checkout up to date.");
    } catch (final GitCheckoutException e) {
      return new Result(revision, CURRENT, message + " Source checkout could not fast-forward. "
          + "Resolve local edits or divergence, then refresh the checkout.");
    }
  }

  private record Request(String expected, Supplier<GitRemote> publication) {
  }
}
