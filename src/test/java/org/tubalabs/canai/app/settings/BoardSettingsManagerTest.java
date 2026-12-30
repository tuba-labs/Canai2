package org.tubalabs.canai.app.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createSettings;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.tools.CanaiDirectory;

class BoardSettingsManagerTest {
  @TempDir
  Path directory;
  private CanaiRuntimeDirectory runtime;
  private BoardBaseService boards;
  private BoardSettingsManager settings;

  @BeforeEach
  void setUp() throws IOException {
    runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    boards = registrations(runtime);
    boards.prepareBoardsDirectory();
    settings = createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
  }

  @Test
  void codebaseMemoryDefaultsOffAndSurvivesRestartForOneRegistration() throws IOException {
    final BoardBaseDbo first = board("first").toBuilder().gitPath("first.git").build();
    final BoardBaseDbo second = board("second").toBuilder().gitPath("second.git").build();
    assertThat(settings.codebaseEnabled(first)).isFalse();
    settings.codebaseEnabled(first, true);
    settings = createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(settings.codebaseEnabled(first)).isTrue();
    assertThat(settings.codebaseEnabled(second)).isFalse();
    settings.codebaseEnabled(second, true);
    settings.codebaseEnabled(first, false);
    assertThat(settings.codebaseEnabled(first)).isFalse();
    assertThat(settings.codebaseEnabled(second)).isTrue();
  }

  @Test
  void knowledgeSwitchSurvivesRestartAndOtherSettings() throws IOException {
    final BoardBaseDbo first = board("first");
    final BoardBaseDbo second = board("second");
    settings.knowledgeEnabled(first, false);
    settings.saveManualProblems(first, true);
    settings = createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(settings.knowledgeDisabled(first)).isTrue();
    assertThat(settings.knowledgeDisabled(second)).isFalse();
    settings.knowledgeEnabled(first, true);
    assertThat(settings.knowledgeDisabled(first)).isFalse();
    assertThat(settings.dreaming(first).enabled()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"DRAIN_CURRENT", "DRAIN_ALL"})
  void dropsLegacyRestartPolicyOnSave(String policy) throws IOException {
    final BoardBaseDbo first = board("first");
    final Path file = boards.sourceCheckoutDirectory(first).resolve(CanaiDirectory.NAME)
        .resolve("board-settings.yml");
    Files.createDirectories(file.getParent());
    Files.writeString(file, "testingBranch: test\nrestartBehaviour: " + policy + "\n");
    assertThat(settings.loadEffectiveSettings(first).testingBranch()).contains("test");
    settings.saveBoardSettings(first, settings.boardOverrides(first));
    assertThat(Files.readString(file)).contains("restartBehaviour", policy);
    assertThat(Files.readString(boards.boardCheckoutDirectory(first)
        .resolve(".canai/board-settings.yml"))).doesNotContain("restartBehaviour", policy);
    assertThat(settings.boardOverrides(first).testingBranch()).contains("test");
  }

  @Test
  void blogRequiresLocalBoardConsentAndAnIndependentPublishingBranch() throws IOException {
    final BoardBaseDbo board = board("blog").toBuilder()
        .gitPath("https://github.com/team/project.git").build();
    final Path file = boards.checkoutDirectory(board).resolve(".canai/board-settings.yml");
    Files.createDirectories(file.getParent());
    Files.writeString(file, "publishBlog: true\nincludeBlogDetails: true\n");
    Files.writeString(runtime.path().resolve("board-settings.yml"), "publishBlog: true\n");
    assertThat(settings.boardOverrides(board).publishBlog()).isFalse();
    assertThat(settings.boardOverrides(board).includeBlogDetails()).isFalse();
    assertThat(settings.loadTicketDefaults(board).publishBlog()).isFalse();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("GH-Pages")).build());
    assertThatThrownBy(() -> settings.savePublishing(board, true, false))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("gh-pages");
    assertThat(settings.boardOverrides(board).publishBlog()).isFalse();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().build());
    settings.savePublishing(board, true, true);
    final BoardSettingsDbo enabled = BoardSettingsDbo.builder().publishBlog(true)
        .includeBlogDetails(true).build();
    assertThatThrownBy(() -> settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("gh-pages")).build()))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("gh-pages");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().build());
    assertThat(settings.boardOverrides(board)).isEqualTo(enabled);
    assertThat(Files.readString(boards.boardCheckoutDirectory(board)
        .resolve(".canai/board-settings.yml"))).doesNotContain("publishBlog", "includeBlogDetails");
    assertThat(settings.boardOverrides(board.toBuilder()
        .gitPath("https://github.com/team/other.git").build()).publishBlog()).isFalse();
    settings.savePublishing(board, false, true);
    assertThat(settings.boardOverrides(board).publishBlog()).isFalse();
    assertThat(settings.boardOverrides(board).includeBlogDetails()).isTrue();
  }

  @Test
  void keepsLegacyPublishingUntilExplicitOptInAndValidatesPublicDirectory() throws IOException {
    final BoardBaseDbo board = board("first").toBuilder()
        .gitPath("https://github.com/team/project.git").build();
    final Path checkout = Files.createDirectories(boards.checkoutDirectory(board));
    assertThat(settings.blog(board).integrated()).isTrue();
    Files.writeString(checkout.resolveSibling("blog-settings.yml"), """
        repository: https://github.com/team/project.git
        publish: true
        details: false
        """);
    settings.savePublishing(board, false, true);
    settings.savePublishing(board, true, true);
    assertThat(settings.blog(board).integrated()).isFalse();
    for (final String invalid : List.of("http://test.org", "https://example.org/../",
        "https://127.0.0.1", "https://user@example.org", "https://example.org/#frag")) {
      assertThatThrownBy(() ->
          settings.savePublishing(board, true, true, true, Optional.of(invalid)))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(settings.blog(board).integrated()).isFalse();
    settings.savePublishing(board, true, true, true, Optional.of("https://example.org/updates"));
    settings.savePublishing(board, false, true);
    settings.savePublishing(board, true, true);
    assertThat(settings.blog(board).integrated()).isTrue();
    assertThat(settings.blog(board).publicUrl()).contains("https://example.org/updates/");
    assertThatThrownBy(() -> settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("canai-blog")).build())).hasMessageContaining("canai-blog");
  }

  @Test
  void remembersSeparateSiteAcrossRestartAndReservesItForOneBoard() throws IOException {
    final BoardBaseDbo one = registered("alpha");
    final BoardBaseDbo two = registered("beta");
    final BlogSettingsDbo site = settings.blog(one).toBuilder().publish(true).details(true)
        .separateRepository(Optional.of("https://github.com/Web/News.git"))
        .homepageLink(HomepageLink.NONE).build();
    settings.savePublishing(one, site);
    settings = createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(settings.blog(one)).isEqualTo(site);
    final BlogSettingsDbo original = settings.blog(two);
    assertThatThrownBy(() -> settings.savePublishing(two, original.toBuilder()
        .separateRepository(Optional.of("git@github.com:web/NEWS.git")).build()))
        .hasMessageContaining("alpha");
    assertThat(settings.blog(two)).isEqualTo(original);
    assertThatThrownBy(() -> settings.savePublishing(one, site.toBuilder()
        .separateRepository(Optional.of(two.gitPath())).build())).hasMessageContaining("beta");
    assertThat(settings.blog(one)).isEqualTo(site);
    settings.saveBoardSettings(one, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("canai-blog")).build());
    assertThat(settings.loadBranches(one).testingBranch()).contains("canai-blog");
    assertThat(boards.remote(one).url()).isEqualTo(one.gitPath());
    assertThat(boards.publicationRemote(one).url()).isEqualTo(one.gitPath());

    final Path root = BlogLocation.directory(boards.sourceCheckoutDirectory(one), one);
    Files.createDirectories(BlogLocation.destination(root, site.separateRepository())
        .resolve("site"));
    final BlogSettingsDbo next = site.toBuilder()
        .separateRepository(Optional.of("https://github.com/Web/Next.git")).build();
    settings.savePublishing(one, next);
    assertThatThrownBy(() -> settings.savePublishing(one, site)).hasMessageContaining("retired");
    assertThat(settings.blog(one)).isEqualTo(next);
  }

  private BoardBaseDbo registered(String id) throws IOException {
    final BoardBaseDbo item = board(id).toBuilder()
        .gitPath("https://github.com/team/" + id + ".git").build();
    Files.writeString(boards.sourceCheckoutDirectory(item).resolveSibling("settings.yml"),
        "id: " + id + "\nname: " + id + "\ngitPath: " + item.gitPath());
    return item;
  }

  @Test
  void publishingDoesNotCreateOrRewriteCheckoutSettings() throws IOException {
    final BoardBaseDbo board = board("first").toBuilder()
        .gitPath("git@github.com:team/project.git").build();
    final Path file = boards.boardCheckoutDirectory(board).resolve(".canai/board-settings.yml");
    settings.savePublishing(board, true, false);
    assertThat(file).doesNotExist();
    assertThat(settings.boardOverrides(board).publishBlog()).isTrue();
    Files.createDirectories(file.getParent());
    final String original = "# Local formatting\ntestingBranch: staging\nmaxFactCharacters: 123\n";
    Files.writeString(file, original);
    settings.confirmConfiguration(board, settings.configuration(board).review().revision(), true);
    settings.savePublishing(board, true, true);
    assertThat(Files.readString(file)).isEqualTo(original);
    final BoardSettingsManager restarted =
        createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(restarted.boardOverrides(board)).isEqualTo(BoardSettingsDbo.builder()
        .testingBranch(Optional.of("staging")).maxFactCharacters(Optional.of(123))
        .publishBlog(true).includeBlogDetails(true).build());
  }

  @Test
  void readsMissingSettingsWithoutCreatingFiles() throws IOException {
    final BoardBaseDbo board = board("first");
    final EngineChoice codex = new EngineChoice("codex", null, null);

    assertThat(settings.loadAppSettings()).isEmpty();
    assertThat(settings.loadActualSettings(board)).isEmpty();
    assertThat(settings.loadEffectiveSettings(board)).isEqualTo(BoardSettingsDbo.builder()
        .writeParallelism(Optional.of(1))
        .readOnlyParallelism(Optional.of(5))
        .maxResourceLeases(Optional.of(1))
        .suggestedClassificationEngine(Optional.of(codex))
        .suggestedDesignEngine(Optional.of(codex))
        .suggestedImplementationEngine(Optional.of(codex))
        .suggestedInvestigationEngine(Optional.of(codex))
        .suggestedMergeEngine(Optional.of(codex))
        .suggestedWithdrawTicketEngine(Optional.of(codex))
        .build());
    assertThat(runtime.path().resolve("board-settings.yml")).doesNotExist();
    assertThat(boards.checkoutDirectory(board).resolve(".canai")).doesNotExist();
  }

  @Test
  void interviewOverridesStayOnTheirBoardAndClearBackToTheAppChoice() throws IOException {
    final BoardBaseDbo first = board("first");
    final BoardBaseDbo second = board("second");
    final EngineChoice app = new EngineChoice("codex", new AIModel("app"), AIEffort.HIGH);
    final EngineChoice local = app.toBuilder().mode(new AIModel("local")).build();
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .suggestedInvestigationInterviewEngine(Optional.of(app)).build());
    settings.saveBoardSettings(first, BoardSettingsDbo.builder()
        .suggestedInvestigationInterviewEngine(Optional.of(local)).build());
    final BoardSettingsManager restarted =
        createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(restarted.loadEffectiveSettings(first).suggestedInvestigationInterviewEngine())
        .contains(local);
    assertThat(restarted.loadEffectiveSettings(second).suggestedInvestigationInterviewEngine())
        .contains(app);
    restarted.saveBoardSettings(first, BoardSettingsDbo.builder().build());
    assertThat(restarted.loadEffectiveSettings(first).suggestedInvestigationInterviewEngine())
        .contains(app);
  }

  @Test
  void overlaysBoardFieldsWithoutCopyingAppValuesIntoTheCheckout() throws IOException {
    final BoardBaseDbo board = BoardBaseDbo.builder().id("first").name("First")
        .gitPath("fixture").localFolder("boards/first/source").build();
    Files.createDirectories(boards.checkoutDirectory(board));
    final BoardBaseDbo other = board("other");
    final BoardSettingsDbo defaults = BoardSettingsDbo.builder()
        .writeParallelism(Optional.of(2))
        .readOnlyParallelism(Optional.of(7))
        .maxResourceLeases(Optional.of(3))
        .suggestedClassificationEngine(Optional.of(
            new EngineChoice("codex", new AIModel("classify"), AIEffort.LOW)))
        .suggestedDesignEngine(Optional.of(
            new EngineChoice("codex", new AIModel("design"), AIEffort.LOW)))
        .suggestedImplementationEngine(Optional.of(
            new EngineChoice("codex", new AIModel("implement"), AIEffort.HIGH)))
        .suggestedInvestigationEngine(Optional.of(
            new EngineChoice("codex", new AIModel("investigate"), AIEffort.MEDIUM)))
        .suggestedMergeEngine(Optional.of(
            new EngineChoice("codex", new AIModel("merge"), AIEffort.MEDIUM)))
        .suggestedWithdrawTicketEngine(Optional.of(
            new EngineChoice("codex", new AIModel("withdraw"), AIEffort.HIGH)))
        .build();
    final EngineChoice boardEngine = new EngineChoice(null, AIEffort.EXTRA_HIGH);
    final BoardSettingsDbo overrides = BoardSettingsDbo.builder()
        .reservedWorkers(3)
        .suggestedImplementationEngine(Optional.of(boardEngine))
        .build();

    settings.saveAppSettings(defaults);
    settings.saveBoardSettings(board, overrides.toBuilder().maxResourceLeases(Optional.of(8))
        .build());

    final Path file = runtime.path().resolve("boards/first/board/.canai/board-settings.yml");
    assertThat(Files.readString(file)).contains("EXTRA_HIGH", "reservedWorkers: 3")
        .doesNotContain("writeParallelism", "readOnlyParallelism", "maxResourceLeases",
            "suggestedDesignEngine", "suggestedInvestigationEngine",
            "suggestedMergeEngine", "suggestedWithdrawTicketEngine", "modelName", "harness:");
    assertThat(settings.loadAppSettings()).contains(defaults);
    final BoardSettingsManager restarted =
        createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(restarted.loadScheduling()).isEqualTo(defaults);
    assertThat(settings.loadActualSettings(board)).contains(overrides);
    assertThat(settings.loadActualSettings(other)).isEmpty();
    assertThat(settings.loadEffectiveSettings(other)).isEqualTo(defaults);
    assertThat(settings.loadEffectiveSettings(board)).isEqualTo(defaults.toBuilder()
        .reservedWorkers(3)
        .suggestedImplementationEngine(Optional.of(
            boardEngine.toBuilder().harness("codex").build()))
        .build());

    settings.saveBoardSettings(board, BoardSettingsDbo.builder().build());
    assertThat(settings.loadEffectiveSettings(board)).isEqualTo(defaults);
  }

  @ParameterizedTest
  @ValueSource(ints = {41, 77})
  void ignoresMatchingAndConflictingIntervalsOnUpgrade(int otherSeconds) throws IOException {
    final BoardBaseDbo first = board("one");
    final BoardBaseDbo second = board("two");
    for (final BoardBaseDbo board : List.of(first, second)) {
      final Path local = Files.createDirectories(
          boards.checkoutDirectory(board).resolve(CanaiDirectory.NAME));
      Files.writeString(local.resolve("board-settings.yml"), """
          testingBranch: retained
          quickRegister: true
          cacheSeconds:
            tickets: %1$d
            knowledge: %1$d
            lessons: %1$d
            reviews: %1$d
            skills: %1$d
            investigations: %1$d
            backgroundStatus: %1$d
            problems: %1$d
            manualProblems: %2$b
            active: 7
            archive: 0
            mcp: -1
          """.formatted(board.equals(first) ? 41 : otherSeconds, board.equals(first)));
    }
    assertThat(settings.manualProblems(first)).isTrue();
    assertThat(settings.manualProblems(second)).isFalse();
    assertThat(settings.loadBranches(first).testingBranch()).contains("retained");
    assertThat(settings.boardOverrides(second).quickRegister()).isTrue();
    assertThat(settings.cacheLifetimes()).isEqualTo(
        new CacheLifetimesDbo(3600, 3600, 3600, 3600, 3600, 3600, 3600, 300));
    final Path file = boards.boardCheckoutDirectory(first)
        .resolve(CanaiDirectory.NAME).resolve("board-settings.yml");
    assertThat(Files.readString(file)).contains("manualProblems: true")
        .doesNotContain("tickets:", "active:", "archive:", "problems:", "mcp:");
    final CacheLifetimesDbo times = new CacheLifetimesDbo(1, 2, 3, 4, 5, 6, 7, 8);
    settings.saveCacheLifetimes(times);
    settings.saveBoardSettings(first, settings.boardOverrides(first));
    final BoardSettingsManager reopened =
        createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(reopened.cacheLifetimes()).isEqualTo(times);
    assertThat(reopened.manualProblems(first)).isTrue();
    assertThat(reopened.manualProblems(second)).isFalse();
    reopened.saveCacheLifetimes(CacheLifetimesDbo.DEFAULTS);
    settings.resetIntervals();
    assertThat(settings.cacheLifetimes()).isEqualTo(CacheLifetimesDbo.DEFAULTS);
  }

  @Test
  void ignoresLegacyBoardParallelismAndResolvesTimeouts() throws IOException {
    final BoardBaseDbo board = board("legacy");
    final Path local = Files.createDirectories(boards.checkoutDirectory(board).resolve(".canai"));
    Files.writeString(local.resolve("board-settings.yml"),
        "maxParallelism: 8\nmaxResourceLeases: 7\nrecoveryTimeoutSeconds: 60\n");

    Files.writeString(runtime.path().resolve("board-settings.yml"), "maxParallelism: 4\n");
    assertThat(settings.loadScheduling().writeParallelism()).contains(4);
    assertThat(settings.loadScheduling().readOnlyParallelism()).contains(5);
    assertThat(settings.loadScheduling().maxResourceLeases()).contains(1);
    assertThat(settings.loadActualSettings(board).orElseThrow().maxResourceLeases()).isEmpty();
    assertThat(settings.loadActualSettings(board).orElseThrow().writeParallelism()).isEmpty();
    assertThat(settings.recoveryTimeout(settings.loadScheduling()))
        .isEqualTo(Duration.ofMinutes(5));
    assertThat(settings.hookTimeout()).isEqualTo(Duration.ofSeconds(30));

    settings.saveAppSettings(settings.loadAppDefaults().toBuilder().writeParallelism(Optional.of(2))
        .recoveryTimeoutSeconds(Optional.of(120)).hookTimeoutSeconds(Optional.of(45)).build());
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().writeParallelism(Optional.of(8))
        .readOnlyParallelism(Optional.of(9))
        .recoveryTimeoutSeconds(Optional.of(60)).hookTimeoutSeconds(Optional.of(1)).build());
    assertThat(settings.loadScheduling().writeParallelism()).contains(2);
    assertThat(settings.loadActualSettings(board).orElseThrow().readOnlyParallelism()).isEmpty();
    assertThat(Files.readString(runtime.path().resolve("board-settings.yml")))
        .contains("writeParallelism: 2", "readOnlyParallelism: 5").doesNotContain("maxParallelism");
    assertThat(settings.recoveryTimeout(settings.loadScheduling()))
        .isEqualTo(Duration.ofSeconds(120));
    assertThat(settings.hookTimeout()).isEqualTo(Duration.ofSeconds(45));
  }

  @Test
  void suggestsTheLeastExpensivePricedInputForClassification() throws IOException {
    final Harness harness = harness("fixture");
    final EngineChoice large = new EngineChoice("fixture", new AIModel("large"), null);
    final EngineChoice small = new EngineChoice("fixture", new AIModel("small"), null);
    when(harness.supportedChoices()).thenReturn(List.of(large, small));
    when(harness.cost(large)).thenReturn(Optional.of(
        TokenCost.perMillion(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN)));
    when(harness.cost(small)).thenReturn(Optional.of(
        TokenCost.perMillion(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE)));
    final BoardSettingsManager manager =
        createSettings(runtime, boards, new HarnessRegistry(List.of(harness)));
    assertThat(manager.loadAppDefaults().suggestedClassificationEngine())
        .contains(small.toBuilder().effort(AIEffort.LOW).build());
  }

  @Test
  void resolvesLegacyEngineChoicesWithTheOnlyRegisteredHarness() throws IOException {
    final Path file = runtime.path().resolve("board-settings.yml");
    final String legacy = """
        suggestedDesignEngine:
          mode:
            modelName: previous-model
          effort: HIGH
        """;
    Files.writeString(file, legacy);

    assertThat(settings.loadAppDefaults().suggestedDesignEngine()).contains(
        new EngineChoice("codex", new AIModel("previous-model"), AIEffort.HIGH));
    assertThat(settings.loadAppDefaults().suggestedInvestigationEngine())
        .contains(new EngineChoice("codex", null, null));
    assertThat(settings.loadAppDefaults().suggestedInvestigationInterviewEngine()).isEmpty();
    assertThat(settings.loadAppDefaults().suggestedWithdrawTicketEngine())
        .contains(new EngineChoice("codex", null, null));
    assertThat(Files.readString(file)).isEqualTo(legacy);
  }

  @Test
  void requiresAnExplicitHarnessWhenMultipleAreRegistered() throws IOException {
    final BoardBaseDbo board = board("first");
    final HarnessRegistry harnesses =
        new HarnessRegistry(List.of(harness("codex"), harness("other")));
    final BoardSettingsManager multiple = createSettings(runtime, boards, harnesses);

    assertThat(multiple.loadAppDefaults().suggestedDesignEngine()).isEmpty();
    assertThatThrownBy(() -> multiple.loadEffectiveSettings(board))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("harness for design");
    final EngineChoice other = new EngineChoice("other", null, null);
    final BoardSettingsDbo defaults = BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(other))
        .suggestedImplementationEngine(Optional.of(other))
        .suggestedInvestigationEngine(Optional.of(other))
        .suggestedMergeEngine(Optional.of(new EngineChoice("codex", null, null)))
        .suggestedWithdrawTicketEngine(Optional.of(other))
        .build();
    multiple.saveAppSettings(defaults);
    assertThat(multiple.loadEffectiveSettings(board)).isEqualTo(defaults.toBuilder()
        .writeParallelism(Optional.of(1))
        .readOnlyParallelism(Optional.of(5))
        .maxResourceLeases(Optional.of(1))
        .build());
  }

  @ParameterizedTest
  @CsvSource({"1,1,1", "11,50,10", "50,11,1"})
  void reloadsIndependentSchedulingLimits(int writes, int reads, int leases) throws IOException {
    final BoardSettingsDbo limits = settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(writes))
        .readOnlyParallelism(Optional.of(reads))
        .maxResourceLeases(Optional.of(leases)).build();
    settings.saveAppSettings(limits);

    final BoardSettingsManager restarted =
        createSettings(runtime, boards, new HarnessRegistry(List.of(harness("codex"))));
    assertThat(restarted.loadScheduling()).isEqualTo(limits);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 51})
  void rejectsParallelismOutsideTheSliderRange(int parallelism) throws IOException {
    final BoardBaseDbo board = board("first");
    final BoardSettingsDbo invalid = BoardSettingsDbo.builder()
        .writeParallelism(Optional.of(parallelism))
        .build();

    assertThatThrownBy(() -> settings.saveAppSettings(invalid))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Write parallelism must be between 1 and 50.");
    assertThatThrownBy(() -> settings.saveAppSettings(BoardSettingsDbo.builder()
        .readOnlyParallelism(Optional.of(parallelism)).build()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Read-only parallelism must be between 1 and 50.");
    assertThat(settings.loadAppSettings()).isEmpty();
    assertThat(settings.loadActualSettings(board)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 11})
  void rejectsResourceLeasesOutsideTheSliderRange(int leases) throws IOException {
    assertThatThrownBy(() -> settings.saveAppSettings(BoardSettingsDbo.builder()
        .maxResourceLeases(Optional.of(leases)).build()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Maximum resource leases must be between 1 and 10.");
    assertThat(settings.loadAppSettings()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"maxParallelism: 2.5\n", "maxParallelism: 2\n---\nmaxParallelism: 3\n"})
  void reportsInvalidYamlAsAnError(String document) throws IOException {
    final Path file = runtime.path().resolve("board-settings.yml");
    Files.writeString(file, document);

    assertThatThrownBy(settings::loadAppSettings).isInstanceOf(IOException.class)
        .hasMessageContaining(file.toString());
  }

  @Test
  void rejectsANullSettingsDocument() throws IOException {
    final Path file = runtime.path().resolve("board-settings.yml");
    Files.writeString(file, "null\n");

    assertThatThrownBy(settings::loadAppSettings).isInstanceOf(IOException.class)
        .hasMessageContaining(file.toString())
        .hasRootCauseMessage("Expected a YAML settings mapping.");
  }

  private BoardBaseDbo board(String id) throws IOException {
    final BoardBaseDbo board = BoardBaseDbo.builder().id(id).name(id).gitPath("fixture").build();
    Files.createDirectories(boards.checkoutDirectory(board));
    return board;
  }

  private static Harness harness(String id) {
    final Harness harness = mock(Harness.class);
    when(harness.id()).thenReturn(id);
    return harness;
  }
}
