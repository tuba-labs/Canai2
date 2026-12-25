package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitRefNames.BOARD;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.configuration.RetiredPrompts;
import org.tubalabs.canai.tools.CanaiDirectory;

/** Make private checkpoints first. Never reset or force-push a shared data branch. */
@Component
final class GitBoardHistory implements BoardHistory {
  private static final String BRANCH = "refs/heads/" + BOARD;
  private static final String TRACKING = "refs/remotes/origin/" + BOARD;

  @Override
  public String checkpoint(Path data, String url) throws IOException {
    new GitBoardCheckout(data).verify(url);
    final BoardTree tree = new BoardTree(data);
    tree.check(false);
    new GitTicketLogs(data).checkpoint();
    tree.commit("Record completed board changes");
    return run(data, "rev-parse", "HEAD").require("Read board checkpoint");
  }

  @Override
  public Optional<String> synchronize(Path data, GitRemote remote, String head) {
    final String advertised = remote.run(data, List.of("ls-remote", "--refs", "--", remote.url(),
        BRANCH), "Read remote canai-board");
    final Optional<String> last = GitTicketCli.ref(data, TRACKING);
    if (advertised.isEmpty() && last.isPresent()) {
      throw new GitCheckoutException("Remote canai-board disappeared. Review before republishing.");
    }
    if (!advertised.isEmpty()) {
      final String[] parts = advertised.split("\\t");
      if (parts.length != 2 || !BRANCH.equals(parts[1]) || !MergeRefs.validCommit(parts[0])) {
        throw new GitCheckoutException("Unexpected canai-board reference.");
      }
      final String tip = parts[0];
      if (!tip.equals(head)) {
        if (last.filter(tip::equals).isEmpty()) {
          remote.run(data, List.of("fetch", "--no-recurse-submodules", "--no-tags",
              "--no-write-fetch-head", "--", remote.url(), BRANCH), "Fetch board history");
          if (last.isPresent() && !ancestor(data, last.orElseThrow(), tip)) {
            throw conflict();
          }
        }
        if (ancestor(data, head, tip)) {
          new BoardTree(data).validate(tip);
          return Optional.of(tip);
        }
        if (!ancestor(data, tip, head)) {
          throw conflict();
        }
      }
    }
    if (!advertised.equals(head + "\t" + BRANCH)) {
      remote.run(data, List.of("push", "--no-follow-tags", "--recurse-submodules=no", "--",
          remote.url(), head + ":" + BRANCH), "Publish canai-board");
      if (!remote.run(data, List.of("ls-remote", "--refs", "--", remote.url(), BRANCH),
          "Confirm board publication").equals(head + "\t" + BRANCH)) {
        throw conflict();
      }
    }
    run(data, "update-ref", TRACKING, head).require("Remember published board head");
    return Optional.empty();
  }

  @Override
  public void advance(Path data, String previous, String incoming) throws IOException {
    final BoardTree tree = new BoardTree(data);
    tree.check(true);
    if (!GitTicketCli.ref(data, "HEAD").filter(previous::equals).isPresent()
        || !BRANCH.equals(run(data, "symbolic-ref", "HEAD").require("Check board branch"))
        || !run(data, "status", "--porcelain").require("Inspect board changes").isEmpty()) {
      throw new GitCheckoutException("Board changed while fetching. Retrying after checkpoint.");
    }
    tree.validate(incoming);
    run(data, "-c", "core.autocrlf=false", "merge", "--ff-only", "--no-overwrite-ignore", incoming)
        .require("Advance board history");
    RetiredPrompts.remove(data.resolve(CanaiDirectory.NAME));
    run(data, "update-ref", TRACKING, incoming).require("Remember received board head");
  }

  private static boolean ancestor(Path data, String old, String current) {
    final LocalGitCommand.Result check = run(data, "merge-base", "--is-ancestor", old, current);
    if (check.exit() == 1) {
      return false;
    }
    check.require("Compare board history");
    return true;
  }

  private static GitCheckoutException conflict() {
    return new GitCheckoutException("Board histories diverged. Back up both tips, fetch "
        + "canai-board and merge manually in the board checkout. Review settings and prompt "
        + "pairs before retrying. Never force push.");
  }
}
