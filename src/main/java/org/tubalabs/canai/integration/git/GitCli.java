package org.tubalabs.canai.integration.git;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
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
  public void createBoard(Path source, Path destination, GitRemote remote) {
    new GitBoardCheckout(destination).create(source, remote);
  }

  @Override
  public void verifyBoard(Path directory, String url) {
    new GitBoardCheckout(directory).verify(url);
  }

  @Override
  public void cloneRepository(String url, Optional<Path> sshKey, Path destination) {
    clone(cloneCommand(url, sshKey, destination));
  }

  @Override
  public void cloneRepository(GitHubRepository repository, GitHubInstallationToken token,
      Path destination) {
    clone(cloneCommand(repository, token, destination));
  }

  @Override
  public Optional<String> remoteBranchHead(String url, Optional<Path> sshKey, String branch) {
    return readHead(remoteHeadCommand(url, sshKey, branch), branch);
  }

  @Override
  public Optional<String> remoteBranchHead(GitHubRepository repository,
      GitHubInstallationToken token, String branch) {
    return readHead(githubProcess(repository, token, headArguments(repository.cloneUrl(), branch)),
        branch);
  }

  private static void clone(ProcessBuilder command) {
    try {
      final Process process = command.start();
      try {
        if (exitCode(process, 45) != 0) {
          throw new GitCheckoutException(
              "Git could not clone the repository. Check the URL and the server account's access.");
        }
      } finally {
        stop(process);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not start or communicate with Git.", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GitCheckoutException("Git connection was interrupted.", e);
    }
  }

  private static Optional<String> readHead(ProcessBuilder command, String branch) {
    try {
      final Process process = command.start();
      try (final InputStream output = process.getInputStream()) {
        final int result = exitCode(process, 10);
        if (result == 2) {
          return Optional.empty();
        }
        if (result != 0) {
          throw new GitCheckoutException("Git could not read the remote testing branch.");
        }
        final String suffix = "\trefs/heads/" + branch;
        return new String(output.readAllBytes(), StandardCharsets.UTF_8).lines()
            .filter(line -> line.endsWith(suffix))
            .map(line -> line.substring(0, line.length() - suffix.length())).findFirst();
      } finally {
        stop(process);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not read the remote testing branch.", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GitCheckoutException("Git connection was interrupted.", e);
    }
  }

  private static int exitCode(Process process, int seconds)
      throws IOException, InterruptedException {
    process.getOutputStream().close();
    if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
      throw new GitCheckoutException("Git connection timed out.");
    }
    return process.exitValue();
  }

  private static void stop(Process process) throws InterruptedException {
    if (process.isAlive()) {
      process.descendants().forEach(ProcessHandle::destroyForcibly);
      process.destroyForcibly();
      process.waitFor(5, TimeUnit.SECONDS);
    }
  }

  static ProcessBuilder cloneCommand(String url, Optional<Path> sshKey, Path destination) {
    final List<String> arguments = new ArrayList<>(List.of("git", "clone"));
    final Optional<String> ssh = url.startsWith("https://")
        ? Optional.empty() : Optional.of(sshCommand(sshKey));
    ssh.ifPresent(command -> arguments.addAll(List.of("--config", "core.sshCommand=" + command)));
    arguments.addAll(List.of("--", url, destination.toString()));

    final ProcessBuilder builder = gitProcess(arguments)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD);
    ssh.ifPresent(command -> configureSsh(builder, command));
    return builder;
  }

  static ProcessBuilder cloneCommand(GitHubRepository repository, GitHubInstallationToken token,
      Path destination) {
    return githubProcess(repository, token,
        List.of("clone", "--", repository.cloneUrl(), destination.toString()))
        .redirectOutput(ProcessBuilder.Redirect.DISCARD);
  }

  private static ProcessBuilder remoteHeadCommand(String url, Optional<Path> sshKey,
      String branch) {
    final List<String> arguments = new ArrayList<>(List.of("git"));
    arguments.addAll(headArguments(url, branch));
    final ProcessBuilder builder = gitProcess(arguments);
    if (!url.startsWith("https://")) {
      configureSsh(builder, sshCommand(sshKey));
    }
    return builder;
  }

  private static List<String> headArguments(String url, String branch) {
    if (!GitRefNames.validBranch(branch)) {
      throw new IllegalArgumentException("Expected a Git branch name.");
    }
    return List.of("ls-remote", "--exit-code", "--refs", "--", url, "refs/heads/" + branch);
  }

  static ProcessBuilder githubProcess(GitHubRepository repository,
      GitHubInstallationToken token, List<String> operation) {
    final String url = repository.cloneUrl();
    final String scope = "http." + url + ".";
    final List<String> arguments = new ArrayList<>(List.of("git", "-c", "credential.helper=",
        "-c", "http.extraHeader=", "-c", scope + "followRedirects=false",
        "-c", scope + "sslVerify=true", "--config-env=" + scope + "extraHeader=" + AUTHORIZATION));
    arguments.addAll(operation);
    final ProcessBuilder builder = gitProcess(arguments);
    final String auth = Base64.getEncoder().encodeToString(
        ("x-access-token:" + token.token()).getBytes(StandardCharsets.UTF_8));
    builder.environment().put(AUTHORIZATION, "Authorization: Basic " + auth);
    builder.environment().put("GIT_TRACE_REDACT", "1");
    builder.environment().remove("GIT_SSL_NO_VERIFY");
    return builder;
  }

  static ProcessBuilder gitProcess(List<String> arguments) {
    final ProcessBuilder builder = new ProcessBuilder(arguments)
        .redirectError(ProcessBuilder.Redirect.DISCARD);
    builder.environment().put("GIT_TERMINAL_PROMPT", "0");
    builder.environment().put("GCM_INTERACTIVE", "Never");
    builder.environment().remove("CANAI_GITHUB_APP_PRIVATE_KEY_FILE");
    return builder;
  }

  static void configureSsh(ProcessBuilder builder, String command) {
    builder.environment().put("GIT_SSH_COMMAND", command);
    builder.environment().put("GIT_SSH_VARIANT", "ssh");
  }

  static String sshCommand(Optional<Path> sshKey) {
    final String base = "ssh -o BatchMode=yes -o StrictHostKeyChecking=yes";
    return sshKey.map(key -> base + " -o IdentitiesOnly=yes -i " + quoteIdentity(key))
        .orElse(base);
  }

  private static String quoteIdentity(Path key) {
    final String path = key.toString().replace(File.separatorChar, '/').replace("%", "%%");
    return "'" + path.replace("'", "'\\''") + "'";
  }
}
