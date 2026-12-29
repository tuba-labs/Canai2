package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createHookSettings;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;
import org.tubalabs.canai.integration.git.GitDeployment;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("manual-integration")
class BoardDeploymentIT {
  @Test
  void buildsPinnedTestingOnceForTenExternalMerges(@TempDir Path root) throws Exception {
    final Path publisher = Files.createDirectory(root.resolve("external"));
    git(publisher, "init", "-b", "test");
    git(publisher, "commit", "--allow-empty", "-m", "Initial");
    final String first = git(publisher, "rev-parse", "HEAD");
    final Path source = Files.createDirectory(root.resolve("source"));
    git(source, "init", "-b", "dev");
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", publisher.toString(), null);
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    when(boards.remote(board)).thenReturn(
        new GitRemote(publisher.toString(), Optional.empty(), Optional.empty()));
    final BoardHookSettings hooks = createHookSettings(boards);
    final DeploymentSettingsDbo plan =
        new DeploymentSettingsDbo(Mode.INTERVAL, 1, "02:02", 60, "git rev-parse HEAD");
    hooks.save(board, new BoardHookSettingsDbo(Map.of(), plan));
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    when(settings.loadBranches(board)).thenReturn(
        new BoardBranches(Optional.of("test")));
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final DeploymentLogs logs = new DeploymentLogs(runtime, yaml);
    final ManualTestHookSuccesses successes = new ManualTestHookSuccesses(boards, yaml, e -> {});
    try (final AnnotationConfigApplicationContext context =
             new AnnotationConfigApplicationContext(GitDeployment.class.getPackageName())) {
      final OperationalAlerts alerts = mock(OperationalAlerts.class);
      final BoardDeployment deploy = new BoardDeployment(boards, hooks, settings,
          context.getBean(GitMerges.class), context.getBean(GitDeployment.class), successes,
          new DeploymentCommand(alerts), logs);
      deploy.run(board, plan, Clock.systemUTC(), DeploymentTrigger.CRON);
      deploy.run(board, plan, Clock.systemUTC(), DeploymentTrigger.CRON);
      assertThat(successes.deployment(board, "test").orElseThrow().revision().commit())
          .isEqualTo(first);
      for (int i = 0; i < 10; i++) {
        final String side = git(publisher, "commit-tree", "HEAD^{tree}", "-p", "HEAD",
            "-m", "External change " + i);
        git(publisher, "merge", "--no-ff", "-m", "Merge change " + i, side);
      }
      final String latest = git(publisher, "rev-parse", "HEAD");
      assertThat(git(publisher, "rev-list", "--count", "--merges", "HEAD")).isEqualTo("10");
      deploy.run(board, plan, Clock.systemUTC(), DeploymentTrigger.CRON);
      deploy.run(board, plan, Clock.systemUTC(), DeploymentTrigger.CRON);
      assertThat(logs.latestFailure(board)).isEmpty();
      assertThat(successes.deployment(board, "test").orElseThrow().revision().commit())
          .isEqualTo(latest);
      assertThat(git(source, "branch", "--show-current")).isEqualTo("dev");
      try (final Stream<Path> outputs = Files.list(runtime.runs().resolve("demo/deployments"))) {
        final List<String> builds = new ArrayList<>();
        for (final Path output : outputs.toList()) {
          builds.add(Files.readAllLines(output).getLast());
        }
        assertThat(builds).containsExactlyInAnyOrder(first, latest);
      }
      final DeploymentSettingsDbo manual = plan.toBuilder().mode(Mode.OFF).build();
      hooks.save(board, new BoardHookSettingsDbo(Map.of(), manual));
      final Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:15:42.123Z"), ZoneOffset.UTC);
      final BoardDeployment.Result result =
          deploy.run(board, manual, clock, DeploymentTrigger.MANUAL).orElseThrow();
      assertThat(result.successful()).isTrue();
      assertThat(result.message()).isEqualTo(
          "Deployed test (" + latest.substring(0, 10) + ".) at 2026-12-01 10:15:42 UTC");
      try (final Stream<Path> outputs = Files.list(runtime.runs().resolve("demo/deployments"))) {
        assertThat(outputs.toList()).hasSize(3);
      }
      verify(alerts, times(3)).deploymentStarted(board);
      final DeploymentSettingsDbo merged = manual.toBuilder().onMerge(true).build();
      hooks.save(board, new BoardHookSettingsDbo(Map.of(), merged));
      final String side = git(publisher, "commit-tree", "HEAD^{tree}", "-p", "HEAD", "-m", "Next");
      git(publisher, "merge", "--no-ff", "-m", "Next merge", side);
      final String tip = git(publisher, "rev-parse", "HEAD");
      deploy.run(board, merged, Clock.systemUTC(), DeploymentTrigger.merged("test", tip));
      verify(alerts, times(4)).deploymentStarted(board);
      assertThat(successes.deployment(board, "test").orElseThrow().revision().commit())
          .isEqualTo(tip);
    }
  }

  private static String git(Path directory, String... args)
      throws IOException, InterruptedException {
    final List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=Fixture",
        "-c", "user.email=test@example.invalid", "-c", "core.hooksPath="
        + (File.separatorChar == '\\' ? "NUL" : "/dev/null")));
    command.addAll(List.of(args));
    final Process process = new ProcessBuilder(command).directory(directory.toFile())
        .redirectErrorStream(true).start();
    final String result =
        new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertThat(process.waitFor()).as(result).isZero();
    return result.strip();
  }
}
