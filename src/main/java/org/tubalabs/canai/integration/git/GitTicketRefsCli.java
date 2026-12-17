package org.tubalabs.canai.integration.git;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.tubalabs.canai.integration.git.GitRefNames.TICKET_BASES;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
final class GitTicketRefsCli implements GitTicketRefs {
  private static final String HEADS = "refs/heads/";

  @Override
  public Optional<Match> find(Path board, Path workspace, Supplier<GitRemote> remote,
      Predicate<String> ownsBranch, Set<String> sharedBranches) {
    return match(localRefs(board), Origin.BOARD, ownsBranch, sharedBranches)
        .or(() -> Files.notExists(workspace, NOFOLLOW_LINKS) ? Optional.empty()
            : match(localRefs(workspace), Origin.WORKSPACE, ownsBranch, sharedBranches))
        .or(() -> match(remoteRefs(board, remote.get()), Origin.REMOTE, ownsBranch, sharedBranches));
  }

  private static String localRefs(Path directory) {
    return LocalGitCommand.run(directory, "--git-dir=.git", "for-each-ref",
        "--format=%(objectname)%09%(refname)", HEADS, TICKET_BASES)
        .require("Read local ticket refs");
  }

  private static String remoteRefs(Path directory, GitRemote remote) {
    return remote.run(directory, List.of("ls-remote", "--heads", "--refs", "--", remote.url()),
        "Read remote ticket heads");
  }

  private static Optional<Match> match(String refs, Origin origin, Predicate<String> ownsBranch,
      Set<String> sharedBranches) {
    for (final String line : refs.lines().toList()) {
      final String[] fields = line.split("\t", -1);
      if (fields.length != 2 || !MergeRefs.validCommit(fields[0])) {
        throw new GitCheckoutException("Could not read the ticket refs returned by Git.");
      }
      final String ref = fields[1];
      if (ref.startsWith(HEADS)) {
        final String branch = ref.substring(HEADS.length());
        if (ownsBranch.test(branch) && !sharedBranches.contains(branch)) {
          return Optional.of(new Match(branch, origin));
        }
      } else if (origin != Origin.REMOTE && ref.startsWith(TICKET_BASES)) {
        final String branch = ref.substring(TICKET_BASES.length());
        if (ownsBranch.test(branch)) {
          return Optional.of(new Match(branch, Origin.RESERVATION));
        }
      } else {
        throw new GitCheckoutException("Git returned an unexpected ref: " + ref);
      }
    }
    return Optional.empty();
  }
}
