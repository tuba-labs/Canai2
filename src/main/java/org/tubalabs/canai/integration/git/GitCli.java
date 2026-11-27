package org.tubalabs.canai.integration.git;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Component
final class GitCli implements GitCheckout {
  private static final String AUTHORIZATION = "CANAI_GIT_AUTHORIZATION";

  @Override
  public void cloneRepository(String url, Optional<Path> sshKey, Path destination) {
    clone(cloneCommand(url, sshKey, destination));
  }

  @Override
  public void cloneRepository(GitHubRepository repository, GitHubInstallationToken token,
      Path destination) {
    clone(cloneCommand(repository, token, destination));
  }

  private static void clone(ProcessBuilder command) {
    try {
      final Process process = command.start();
      try {
        process.getOutputStream().close();
        if (!process.waitFor(45, TimeUnit.SECONDS)) {
          throw new GitCheckoutException("Git connection timed out.");
        }
        if (process.exitValue() != 0) {
          throw new GitCheckoutException(
              "Git could not clone the repository. Check the URL and the server account's access.");
        }
      } finally {
        if (process.isAlive()) {
          process.descendants().forEach(ProcessHandle::destroyForcibly);
          process.destroyForcibly();
          process.waitFor(5, TimeUnit.SECONDS);
        }
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not start or communicate with Git.", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GitCheckoutException("Git connection was interrupted.", e);
    }
  }

  static ProcessBuilder cloneCommand(String url, Optional<Path> sshKey, Path destination) {
    final List<String> arguments = new ArrayList<>(List.of("git", "clone"));
    final Optional<String> ssh = url.startsWith("https://")
        ? Optional.empty() : Optional.of(sshCommand(sshKey));
    ssh.ifPresent(command -> arguments.addAll(List.of("--config", "core.sshCommand=" + command)));
    arguments.addAll(List.of("--", url, destination.toString()));

    final ProcessBuilder builder = cloneProcess(arguments);
    ssh.ifPresent(command -> {
      builder.environment().put("GIT_SSH_COMMAND", command);
      builder.environment().put("GIT_SSH_VARIANT", "ssh");
    });
    return builder;
  }

  static ProcessBuilder cloneCommand(GitHubRepository repository, GitHubInstallationToken token,
      Path destination) {
    final String url = repository.cloneUrl();
    final String scope = "http." + url + ".";
    final ProcessBuilder builder = cloneProcess(List.of("git", "-c", "credential.helper=",
        "-c", "http.extraHeader=", "-c", scope + "followRedirects=false",
        "-c", scope + "sslVerify=true", "--config-env=" + scope + "extraHeader=" + AUTHORIZATION,
        "clone", "--", url, destination.toString()));
    final String auth = Base64.getEncoder().encodeToString(
        ("x-access-token:" + token.token()).getBytes(StandardCharsets.UTF_8));
    builder.environment().put(AUTHORIZATION, "Authorization: Basic " + auth);
    builder.environment().put("GIT_TRACE_REDACT", "1");
    builder.environment().remove("GIT_SSL_NO_VERIFY");
    return builder;
  }

  private static ProcessBuilder cloneProcess(List<String> arguments) {
    final ProcessBuilder builder = new ProcessBuilder(arguments)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD);
    builder.environment().put("GIT_TERMINAL_PROMPT", "0");
    builder.environment().put("GCM_INTERACTIVE", "Never");
    builder.environment().remove("CANAI_GITHUB_APP_PRIVATE_KEY_FILE");
    return builder;
  }

  private static String sshCommand(Optional<Path> sshKey) {
    final String base = "ssh -o BatchMode=yes -o StrictHostKeyChecking=yes";
    return sshKey.map(key -> base + " -o IdentitiesOnly=yes -i " + quoteIdentity(key))
        .orElse(base);
  }

  private static String quoteIdentity(Path key) {
    final String path = key.toString().replace(File.separatorChar, '/').replace("%", "%%");
    return "'" + path.replace("'", "'\\''") + "'";
  }
}
