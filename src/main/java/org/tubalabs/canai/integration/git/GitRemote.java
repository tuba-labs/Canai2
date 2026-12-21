package org.tubalabs.canai.integration.git;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;

/** Short-lived access to the registered remote. Never stored in the agent checkout. */
public record GitRemote(String url, Optional<Path> key, Optional<GitHubInstallationToken> token) {
  String run(Path board, List<String> operation, String description) {
    final LocalGitCommand.Result result = LocalGitCommand.run(board, command(operation));
    if (!result.ok()) {
      throw new GitRemoteException(result.output());
    }
    return result.output();
  }

  ProcessBuilder command(List<String> operation) {
    final List<String> args = new ArrayList<>(List.of("-c",
        "core.hooksPath=" + (File.separatorChar == '\\' ? "NUL" : "/dev/null")));
    args.addAll(operation);
    final ProcessBuilder command;
    if (token.isPresent()) {
      command = GitCli.githubProcess(GitHubRepository.fromCloneUrl(url).orElseThrow(),
          token.orElseThrow(), args);
    } else {
      args.addFirst("git");
      command = GitCli.gitProcess(args);
      if (!url.startsWith("https://")) {
        GitCli.configureSsh(command, GitCli.sshCommand(key));
      }
    }
    return command;
  }
}
