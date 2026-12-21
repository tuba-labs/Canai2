package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.tubalabs.canai.integration.git.GitMcpInstallation.State.ATTENTION;
import static org.tubalabs.canai.integration.git.GitMcpInstallation.State.CURRENT;
import static org.tubalabs.canai.integration.git.GitMcpInstallation.State.MISSING;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.McpEndpoint;
import org.tubalabs.canai.integration.ai.codex.CodexMcpConfig;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Result;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Target;

@Tag("manual-integration")
class GitMcpInstallationIT {
  private static final String CHECKPOINT = "refs/canai/mcp/test";
  private static final String FILE = ".codex/config.toml";
  private final GitMcpInstallation installation = new GitMcpInstallationCli();
  private final CodexMcpConfig config = new CodexMcpConfig(
      new McpEndpoint(URI.create("http://127.0.0.1:8081"), "team"));
  @TempDir
  Path root;
  private Path checkout;
  private Path server;
  private String parent;
  private Target target;
  private GitRemote remote;

  @BeforeEach
  void createRemote() throws IOException {
    server = Files.createDirectory(root.resolve("server.git"));
    checkout = Files.createDirectory(root.resolve("source"));
    git(server, "init", "--bare");
    git(checkout, "init", "-b", "test");
    git(checkout, "config", "user.name", "Tester");
    git(checkout, "config", "user.email", "tester@example.invalid");
    git(checkout, "config", "core.autocrlf", "false");
    Files.writeString(checkout.resolve("source.txt"), "original\n");
    git(checkout, "add", ".");
    git(checkout, "commit", "-m", "Initial");
    git(checkout, "push", server.toString(), "test", "test:refs/heads/deploy",
        "test:refs/heads/canai-board", "test:refs/heads/canai/ticket");
    parent = git(server, "rev-parse", "test");
    remote = new GitRemote(server.toString(), Optional.empty(), Optional.empty());
    target = new Target(checkout, remote, "test", config::appendTo);
  }

  @Test
  void publishesOnlyConfigAndLeavesTicketWorkspaceAndOtherRefsAlone() {
    final Path ticket = root.resolve("ticket");
    git(root, "clone", "--branch", "canai/ticket", server.toString(), ticket.toString());
    final Result status = installation.inspect(target);
    assertThat(status.state()).isEqualTo(MISSING);
    assertThat(status.revision()).isEqualTo(parent);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(parent);
    final Result installed = installation.install(target, parent, () -> remote);
    assertThat(installed.state()).as(installed.message()).isEqualTo(CURRENT);
    final String head = git(server, "rev-parse", "test");
    assertThat(installed.revision()).isEqualTo(head);
    assertThat(git(server, "show", "-s", "--format=%P", head)).isEqualTo(parent);
    assertThat(git(server, "diff", "--name-only", parent, head)).isEqualTo(FILE);
    assertThat(git(server, "ls-tree", head, FILE)).startsWith("100644 blob ");
    assertThat(LocalGitCommand.exact(server, "show", "test:" + FILE))
        .isEqualTo(config.appendTo("").orElseThrow());
    assertThat(git(checkout, "rev-parse", "HEAD")).isEqualTo(head);
    assertThat(git(ticket, "rev-parse", "HEAD")).isEqualTo(parent);
    for (final String branch : List.of("deploy", "canai-board", "canai/ticket")) {
      assertThat(git(server, "rev-parse", branch)).isEqualTo(parent);
    }
    assertThat(git(server, "tag", "--list")).isEmpty();
    assertThat(installation.inspect(target).state()).isEqualTo(CURRENT);
    assertThat(installation.install(target, head, this::noWrite).state()).isEqualTo(CURRENT);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(head);
    assertThat(git(checkout, "for-each-ref", CHECKPOINT)).isEmpty();
  }

  @Test
  void preservesExactConfigAndDirtyIndexThenRefreshesWithoutAnotherCommit() throws IOException {
    final String source = "\r\n# Test æ  \r\n[mcp_servers.other]\r\ncommand = 'tool'  ";
    Files.createDirectory(checkout.resolve(".codex"));
    Files.writeString(checkout.resolve(FILE), source);
    git(checkout, "add", "-f", FILE);
    final String base = advance("Other server");
    Files.writeString(checkout.resolve("source.txt"), "staged");
    git(checkout, "add", "source.txt");
    Files.writeString(checkout.resolve("source.txt"), "local");
    final Result result = installation.install(target, base, () -> remote);
    assertThat(result.message()).contains("could not fast-forward");
    assertThat(result.state()).isEqualTo(CURRENT);
    assertThat(LocalGitCommand.exact(server, "show", "test:" + FILE))
        .isEqualTo(config.appendTo(source).orElseThrow());
    assertThat(git(checkout, "rev-parse", "HEAD")).isEqualTo(base);
    assertThat(git(checkout, "show", ":source.txt")).isEqualTo("staged");
    assertThat(Files.readString(checkout.resolve("source.txt"))).isEqualTo("local");
    git(checkout, "restore", "--staged", "--worktree", "source.txt");
    final Result refresh = installation.install(target, result.revision(), this::noWrite);
    assertThat(refresh.state()).isEqualTo(CURRENT);
    assertThat(git(checkout, "rev-parse", "HEAD")).isEqualTo(result.revision());
    assertThat(git(server, "rev-parse", "test")).isEqualTo(result.revision());
  }

  @Test
  void rejectsMissingAndStaleTargetsIncludingConcurrentAdvance() {
    final Target missing = new Target(checkout, remote, "missing", config::appendTo);
    assertThat(installation.install(missing, parent, this::noWrite).message()).contains("missing");
    final String newer = advance("New base");
    assertThat(installation.install(target, parent, this::noWrite).message()).contains("changed");
    final GitRemote writer = spy(remote);
    doAnswer(call -> {
      final List<String> args = call.getArgument(1);
      assertThat(args).contains("--atomic", "--no-follow-tags",
          "--force-with-lease=refs/heads/test:" + newer);
      advance("Concurrent work");
      return call.callRealMethod();
    }).when(writer).run(any(), anyList(), eq("Publish verified changes"));
    final Result moved = installation.install(target, newer, () -> writer);
    assertThat(moved.state()).isEqualTo(ATTENTION);
    assertThat(git(server, "show", "-s", "--format=%s", "test")).isEqualTo("Concurrent work");
    assertThat(installation.inspect(target).message()).contains(CHECKPOINT);
    assertThat(git(server, "branch", "--list", "missing")).isEmpty();
  }

  @Test
  void retriesDeniedPushWithOriginalCheckpointOnlyOnExplicitSubmission() {
    git(server, "config", "receive.hideRefs", "refs/heads/test");
    final Result denied = installation.install(target, parent, () -> remote);
    assertThat(denied.state()).isEqualTo(ATTENTION);
    assertThat(denied.message()).contains("write access").doesNotContain(server.toString());
    git(server, "config", "--unset", "receive.hideRefs");
    final String candidate = git(checkout, "rev-parse", CHECKPOINT);
    assertThat(installation.inspect(target).state()).isEqualTo(MISSING);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(parent);
    assertThat(installation.install(target, parent, () -> remote).revision()).isEqualTo(candidate);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(candidate);
  }

  @Test
  void recoversInterruptedPushAndAcceptedDescendantWithoutRepublishing() {
    final Result interrupted = installation.install(target, parent, () -> {
      throw new GitCheckoutException("Simulated stop before push");
    });
    assertThat(interrupted.state()).isEqualTo(ATTENTION);
    final String candidate = git(checkout, "rev-parse", CHECKPOINT);
    git(checkout, "push", server.toString(), candidate + ":refs/heads/test");
    assertThat(installation.inspect(target).state()).isEqualTo(CURRENT);
    git(checkout, "switch", "-c", "other", candidate);
    final String latest = advance("Another ticket");
    git(checkout, "switch", "test");
    final Result recovered = installation.install(target, latest, this::noWrite);
    assertThat(recovered.state()).isEqualTo(CURRENT);
    assertThat(git(checkout, "for-each-ref", CHECKPOINT)).isEmpty();
    assertThat(git(server, "rev-parse", "test")).isEqualTo(latest);
    assertThat(git(checkout, "rev-parse", "HEAD")).isEqualTo(latest);
  }

  @Test
  void refusesLinksInEitherPathComponentAndInvalidUtf8() throws IOException {
    final String blob = git(checkout, "rev-parse", "HEAD:source.txt");
    for (final String path : List.of(".codex", FILE, ".CODEX")) {
      git(checkout, "update-index", "--add", "--cacheinfo", "120000", blob, path);
      final String head = advance("Unsafe path");
      assertThat(installation.install(target, head, this::noWrite).state()).isEqualTo(ATTENTION);
      git(checkout, "update-index", "--force-remove", path);
    }
    Files.createDirectories(checkout.resolve(".codex"));
    Files.write(checkout.resolve(FILE), new byte[]{(byte) 0xff});
    git(checkout, "add", "-f", FILE);
    final String head = advance("Bad encoding");
    assertThat(installation.install(target, head, this::noWrite).message()).contains("UTF-8");
  }

  private String advance(String message) {
    git(checkout, "commit", "--allow-empty", "-m", message);
    git(checkout, "push", server.toString(), "HEAD:refs/heads/test");
    return git(checkout, "rev-parse", "HEAD");
  }

  private GitRemote noWrite() {
    throw new AssertionError("Unexpected publication access");
  }

  private static String git(Path directory, String... args) {
    return LocalGitCommand.run(directory, args).require("Fixture");
  }
}
