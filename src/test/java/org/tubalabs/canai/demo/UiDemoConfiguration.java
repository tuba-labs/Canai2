package org.tubalabs.canai.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.git.GitBranchSetup;
import org.tubalabs.canai.integration.git.GitBranchSync;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitInvestigation;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.path.PathToolManager;
import org.tubalabs.canai.tools.ProgressReporter;

/** Loaded explicitly by the demo launcher. */
class UiDemoConfiguration {
  @Bean
  @Primary
  DemoDocuments demoDocuments() {
    return new DemoDocuments();
  }

  @Bean
  @Primary
  HarnessRegistry uiDemoHarness() {
    return new HarnessRegistry(List.of(new UiDemoHarness()));
  }

  @Bean
  @Primary
  PathToolManager uiDemoTools() {
    return new PathToolManager(List.of());
  }

  @Bean
  @Primary
  GitCheckout uiDemoCheckout() {
    return new FixtureCheckout();
  }

  @Bean
  @Primary
  GitInvestigation demoInvestigation() {
    return (path, remote, testing, timer) -> "a5b462c0123456789abcdef0123456789abcdef0";
  }

  @Bean
  @Primary
  GitBranchSetup demoSetup() {
    return new UiDemoBranches();
  }

  @Bean
  @Primary
  GitBranchSync demoBranches() {
    return (path, remote, testing, deployment) -> {
      if (remote.url().endsWith("/private.git")) {
        throw new GitCheckoutException("Demo access denied.");
      }
      final Optional<String> head = Optional.of("a5b462c0123456789abcdef0123456789abcdef0");
      return new GitBranchSync.Heads(head.filter(id -> testing.equals("test")),
          head.filter(id -> deployment.equals("deploy")));
    };
  }

  @Bean
  ApplicationRunner uiDemoBoard(BoardBaseService boards, BoardTicketManager tickets,
      BoardMemoryManager memories, BoardPromptManager prompts, BoardSettingsManager settings,
      CanaiRuntimeDirectory runtime, WebServerApplicationContext web, BoardReadiness readiness) {
    return args -> {
      final BoardBaseDbo board = boards.connect("UI Demo", "https://example.invalid/ui-demo.git");
      settings.saveBoardSettings(board, BoardSettingsDbo.builder()
          .suggestedDesignEngine(Optional.of(UiDemoHarness.ENGINE))
          .testingBranch(Optional.of("test")).deploymentBranch(Optional.of("preview")).build());
      readiness.refresh(board);
      final BoardBaseDbo denied = boards.connect("UI Demo - Access denied",
          "https://example.invalid/private.git");
      settings.saveBoardSettings(denied, BoardSettingsDbo.builder()
          .testingBranch(Optional.of("test")).deploymentBranch(Optional.of("deploy")).build());
      readiness.refresh(denied);
      boards.connect("UI Demo - Setup", "https://example.invalid/setup.git");
      UiDemoMemories.seed(memories.forBoard(board));
      final UiDemoTickets fixtures = new UiDemoTickets(tickets.forBoard(board));
      final UiDemoTickets.Seeded seeded = fixtures.seed(prompts.forBoard(board));
      UiDemoMemories.review(memories.suggestionsForBoard(board), prompts.forBoard(board),
          seeded.manual());
      UiDemoMemories.lessons(memories.lessonsForBoard(board), seeded.archived());
      final String boardUrl = "http://127.0.0.1:" + web.getWebServer().getPort()
          + "/r/" + board.id() + "/";
      System.out.println("UI demo board " + boardUrl);
      System.out.println("Missing branch " + boardUrl + "problems#branches");
      System.out.println("Use test and deploy to clear the demo branch warning.");
      System.out.println("Archived ticket " + boardUrl + "tickets/" + seeded.archived().value());
      System.out.println("Invalid workflow reply " + boardUrl + "tickets/" + seeded.invalidReply());
      System.out.println("Invalid merge reply " + boardUrl + "tickets/" + seeded.invalidMerge());
      System.out.println("Demo files " + runtime.path());
    };
  }

  private static final class FixtureCheckout implements GitCheckout {
    @Override
    public void createBoard(Path source, Path destination,
        org.tubalabs.canai.integration.git.GitRemote remote, ProgressReporter progress) {
      cloneRepository(remote.url(), Optional.empty(), destination, progress);
    }

    @Override
    public void verifyBoard(Path directory, String url) {
      // The demo uses local fixture directories.
    }

    @Override
    public void cloneRepository(String url, Optional<Path> sshKey, Path destination,
        ProgressReporter progress) {
      try {
        Files.createDirectory(destination);
      } catch (final IOException e) {
        throw new GitCheckoutException("Could not create the demo checkout.", e);
      }
    }

    @Override
    public void cloneRepository(GitHubRepository repository, GitHubInstallationToken token,
        Path destination, ProgressReporter progress) {
      cloneRepository(repository.cloneUrl(), Optional.empty(), destination, progress);
    }

    @Override
    public Optional<String> remoteBranchHead(String url, Optional<Path> sshKey, String branch) {
      return branch.equals("test")
          ? Optional.of("a5b462c0123456789abcdef0123456789abcdef0") : Optional.empty();
    }

    @Override
    public Optional<String> remoteBranchHead(GitHubRepository repository,
        GitHubInstallationToken token, String branch) {
      return remoteBranchHead(repository.cloneUrl(), Optional.empty(), branch);
    }
  }
}
