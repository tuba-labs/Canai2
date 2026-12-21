package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;

class GitCliTest {
  @Test
  void configuresAnExplicitSshIdentityForTheCheckout(@TempDir Path directory) {
    final Path key = directory.resolve("owner's key");
    final Path checkout = directory.resolve("checkout");
    final String url = "git@example.test:team/board.git";
    final ProcessBuilder command = GitCli.cloneCommand(url, Optional.of(key), checkout);
    final String identity = key.toString().replace(File.separatorChar, '/').replace("'", "'\\''");
    final String ssh = "ssh -o BatchMode=yes -o StrictHostKeyChecking=yes"
        + " -o IdentitiesOnly=yes -i '" + identity + "'";

    assertThat(command.command()).containsExactly("git", "clone", "--progress", "--config",
        "core.sshCommand=" + ssh, "--", url, checkout.toString());
    assertThat(command.environment()).containsEntry("GIT_SSH_COMMAND", ssh)
        .containsEntry("GIT_TERMINAL_PROMPT", "0");
  }

  @Test
  void passesTheInstallationTokenThroughTheProcessEnvironment(@TempDir Path directory) {
    final GitHubRepository repository = new GitHubRepository("team", "board");
    final GitHubInstallationToken token = new GitHubInstallationToken(123, "fixture-app-token");
    final Path checkout = directory.resolve("checkout");
    final ProcessBuilder command = GitCli.cloneCommand(repository, token, checkout);
    final String encoded = Base64.getEncoder().encodeToString(
        ("x-access-token:" + token.token()).getBytes(StandardCharsets.UTF_8));

    assertThat(command.command()).containsSubsequence("clone", "--progress", "--",
        repository.cloneUrl(), checkout.toString())
        .contains("--config-env=http." + repository.cloneUrl()
            + ".extraHeader=CANAI_GIT_AUTHORIZATION")
        .noneMatch(argument -> argument.contains(token.token()) || argument.contains(encoded));
    assertThat(command.environment()).containsEntry("CANAI_GIT_AUTHORIZATION",
        "Authorization: Basic " + encoded);
    assertThat(token.toString()).doesNotContain(token.token());
  }
}
