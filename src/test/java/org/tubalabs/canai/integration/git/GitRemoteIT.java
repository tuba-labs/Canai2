package org.tubalabs.canai.integration.git;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("manual-integration")
class GitRemoteIT {
  @Test
  void readsTheExactRemoteHeadEachTime(@TempDir Path repository) throws Exception {
    final GitCheckout git = new GitCli();
    final String url = repository.toString();
    run(repository, "git", "init", "--quiet", "--initial-branch=team/testing");
    final String first = commit(repository);
    assertThat(git.remoteBranchHead(url, Optional.empty(), "team/testing")).contains(first);
    final String second = commit(repository);
    assertThat(second).isNotEqualTo(first);
    assertThat(git.remoteBranchHead(url, Optional.empty(), "team/testing")).contains(second);

    run(repository, "git", "branch", "other/refs/heads/missing");
    run(repository, "git", "tag", "missing");
    assertThat(git.remoteBranchHead(url, Optional.empty(), "missing")).isEmpty();
  }

  private static String commit(Path repository) throws Exception {
    run(repository, "git", "-c", "user.name=Fixture", "-c", "user.email=fixture@example.test",
        "-c", "commit.gpgSign=false", "commit", "--allow-empty", "-m", "Testing snapshot");
    return run(repository, "git", "rev-parse", "HEAD");
  }

  private static String run(Path repository, String... args) throws Exception {
    final Process process = new ProcessBuilder(args).directory(repository.toFile())
        .redirectErrorStream(true).start();
    final String output = new String(process.getInputStream().readAllBytes(), UTF_8);
    assertThat(process.waitFor()).as(output).isZero();
    return output.strip();
  }
}
