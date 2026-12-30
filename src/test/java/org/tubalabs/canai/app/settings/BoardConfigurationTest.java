package org.tubalabs.canai.app.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.WorkflowVerification;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.appearance.BoardTheme;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.configuration.ConfigurationFiles;
import org.tubalabs.canai.board.configuration.ConfigurationReceiptDbo;
import org.tubalabs.canai.board.configuration.RetiredPrompts;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.template.TemplateSnapshot;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.template.PromptOverrideDbo;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

class BoardConfigurationTest {
  private static final String NAME = "category-check.md";
  private static final String PROMPT = "prompts/" + NAME;
  private static final String BASELINE = "prompts/.baselines/" + NAME;
  @TempDir
  Path home;
  private CanaiRuntimeDirectory runtime;
  private BoardBaseService boards;
  private BoardBaseDbo board;
  private Path data;
  private Path source;

  @BeforeEach
  void prepare() throws IOException {
    runtime = new CanaiRuntimeDirectory(home.toString(), "");
    boards = registrations(runtime);
    board = register(boards, "team", "source");
    data = boards.boardCheckoutDirectory(board);
    source = boards.sourceCheckoutDirectory(board);
  }

  private BoardSettingsManager open() {
    return createSettings(runtime, registrations(runtime), new HarnessRegistry(List.of()));
  }

  @Test
  void verifiesEveryRegistrationAndNamesAnUnreadableBoard() throws IOException {
    final String[] args = {runtime.path().toString()};
    final BoardBaseDbo other = register(boards, "other", "other-source");
    WorkflowVerification.main(args);
    final UUID id = UUID.randomUUID();
    final Path root = boards.sourceCheckoutDirectory(other).resolveSibling("ticket-templates");
    final TemplateSnapshot saved = new TemplateSnapshot(new RepositoryFiles(runtime.path()),
        root.resolve(id.toString()));
    final TicketTemplate expected = new TicketTemplate(TicketTemplateDbo.builder()
        .id(id).revision(UUID.randomUUID()).name("Edit").ticketType(TicketType.IMPLEMENTATION)
        .aiTests(false).skipDesign(true).goals(1).build(), List.of("Check title"), List.of());
    saved.save(expected);
    final String original = Files.readString(saved.header())
        .replace("IMPLEMENTATION", "MICRO_IMPLEMENTATION");
    assertThat(original).contains("MICRO_IMPLEMENTATION");
    Files.writeString(saved.header(), original);
    WorkflowVerification.main(args);
    assertThat(saved.read()).isEqualTo(expected);
    assertThat(Files.readString(saved.header())).isEqualTo(original);
    final Path deleted = root.resolve(UUID.randomUUID().toString());
    Files.createDirectories(deleted.resolve(".tmp"));
    Files.writeString(deleted.resolve(".tmp/.gitignore"), "*");
    WorkflowVerification.main(args);
    Files.writeString(saved.header(), "invalid YAML [");
    assertThatThrownBy(() -> WorkflowVerification.main(args))
        .isInstanceOf(IOException.class).hasMessageContaining(other.id().toString());
    Files.writeString(saved.header(), original);
    WorkflowVerification.main(args);
  }

  @Test
  void retiresOnlyObsoleteFilesAndResumesAfterInterruptedRemoval() throws IOException {
    final String prompt = "prompts/micro-implementation.md";
    final String baseline = "prompts/.baselines/micro-implementation.md";
    final Path current = data.resolve(CanaiDirectory.NAME);
    final Path original = source.resolve(CanaiDirectory.NAME);
    for (final Path root : List.of(current, original, runtime.path())) {
      Files.createDirectories(root.resolve("prompts/.baselines"));
      Files.writeString(root.resolve(prompt), "Retired");
      Files.writeString(root.resolve(baseline), "Old");
      Files.writeString(root.resolve(PROMPT), "Keep exact text");
      Files.writeString(root.resolve(BASELINE), "Keep baseline");
    }
    final ConfigurationFiles files = new ConfigurationFiles(data);
    files.remember(new ConfigurationReceiptDbo(Map.of(prompt, "Retired", baseline, "Old",
        PROMPT, "Keep exact text", BASELINE, "Keep baseline"), true, board.gitPath()));
    Files.delete(current.resolve(prompt));
    for (int i = 0; i < 2; i++) {
      RetiredPrompts.remove(runtime.path());
      open().configuration(board).requireCurrent();
      assertThat(files.complete()).containsOnlyKeys(PROMPT, BASELINE);
      assertThat(files.receipt().orElseThrow().disclosedTo()).isEqualTo(board.gitPath());
      for (final Path root : List.of(current, original, runtime.path())) {
        assertThat(root.resolve(prompt)).doesNotExist();
        assertThat(root.resolve(baseline)).doesNotExist();
        assertThat(root.resolve(PROMPT)).hasContent("Keep exact text");
        assertThat(root.resolve(BASELINE)).hasContent("Keep baseline");
      }
    }
  }

  @Test
  void migratesOnceIncludingReviewStateAndRetainsOriginalsAfterReset() throws IOException {
    Files.delete(data.resolveSibling(".configuration.json"));
    final Path old = source.resolve(CanaiDirectory.NAME);
    Files.createDirectories(old.resolve("prompts/.baselines"));
    Files.writeString(old.resolve(PROMPT), "Old override");
    Files.writeString(old.resolve(BASELINE), "Reviewed default");
    Files.writeString(old.resolve("board-settings.yml"),
        "testingBranch: test\nwriteParallelism: 5\npublishBlog: true\n");
    Files.writeString(source.resolveSibling("appearance.yml"), "theme: HAPPY\niconBase64: ''\n");
    final BoardSettingsManager initial = open();
    final BoardConfiguration config = initial.configuration(board);
    assertThat(config.appearance().theme()).isEqualTo(BoardTheme.HAPPY);
    assertThat(initial.loadBranches(board).testingBranch()).contains("test");
    assertThat(config.inspect(NAME, "New default")).contains(
        new PromptOverrideDbo("Old override", "Reviewed default"));
    assertThat(config.disclosureRequired()).isTrue();
    assertThat(new ConfigurationFiles(data).complete().get("board-settings.yml"))
        .doesNotContain("writeParallelism", "publishBlog");
    config.reset(NAME);
    initial.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("qa")).build());
    final BoardSettingsManager restarted = open();
    assertThat(restarted.loadBranches(board).testingBranch()).contains("qa");
    assertThat(restarted.configuration(board).text(NAME)).isEmpty();
    assertThat(new ConfigurationFiles(data).complete()).doesNotContainKeys(PROMPT, BASELINE);
    assertThat(old.resolve(PROMPT)).hasContent("Old override");
    assertThat(old.resolve(BASELINE)).hasContent("Reviewed default");
    assertThat(Files.readString(old.resolve("board-settings.yml"))).contains("test", "publishBlog");
    assertThat(source.resolveSibling("appearance.yml")).exists();
  }

  @Test
  void quarantinesInitialAndLaterChangesAndRechecksTheReviewedBytes() throws IOException {
    final Path root = data.resolve(CanaiDirectory.NAME);
    Files.createDirectories(root.resolve("prompts/.baselines"));
    Files.writeString(root.resolve(BASELINE), "Base");
    Files.writeString(root.resolve(PROMPT), "Unreviewed");
    final Path settings = root.resolve("board-settings.yml");
    Files.writeString(settings, "automaticDeployment: true\n");
    final BoardSettingsManager manager = open();
    final BoardConfiguration config = manager.configuration(board);
    assertThat(config.review().problem()).contains("Invalid");
    assertThat(config.text(NAME)).isEmpty();
    assertThat(manager.boardOverrides(board).automaticDeployment()).isFalse();
    Files.writeString(settings,
        "testingBranch: test\ncacheSeconds:\n  tickets: 12\n  manualProblems: true\n");
    final String before = config.review().revision();
    assertThat(manager.cacheLifetimes().tickets()).isEqualTo(3600);
    assertThat(manager.loadBranches(board).testingBranch()).isEmpty();
    Files.writeString(root.resolve(PROMPT), "Changed");
    assertThatThrownBy(() -> manager.confirmConfiguration(board, before, true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(config.text(NAME)).isEmpty();
    manager.confirmConfiguration(board, config.review().revision(), true);
    assertThat(config.text(NAME)).contains("Changed");
    assertThat(manager.loadBranches(board).testingBranch()).contains("test");
    assertThat(manager.cacheLifetimes().tickets()).isEqualTo(3600);
    assertThat(manager.manualProblems(board)).isTrue();
    for (final String invalid : List.of("testingBranch: canai-board", "publishBlog: true",
        "reservedWorkers: -1", "reservedWorkers: 51", "reservedWorkers: 1.5",
        "yoloEnabled: true", "stageHooks: unsafe", "cacheSeconds: {unknown: -1}",
        "testingBranch: test\ntestingBranch: main", "suggestedDesignEngine: {harness: unknown}")) {
      Files.writeString(settings, invalid);
      assertThat(config.review().problem()).as(invalid).contains("Invalid");
      assertThatThrownBy(config::requireCurrent).isInstanceOf(IOException.class);
      assertThat(open().loadBranches(board).testingBranch()).contains("test");
    }
    Files.writeString(settings, "testingBranch: other");
    Files.writeString(root.resolve(PROMPT), "${bad}");
    assertThat(config.review().problem()).contains("Invalid");
    assertThatThrownBy(() -> config.reset(NAME)).isInstanceOf(IOException.class);
    assertThat(root.resolve(PROMPT)).hasContent("${bad}");
    assertThat(open().configuration(board).text(NAME)).contains("Changed");
  }

  @Test
  void interruptedEditBlocksEvenAValidLookingMixedPair() throws IOException {
    final BoardConfiguration config = open().configuration(board);
    config.save(NAME, new PromptOverrideDbo("Previous", "Previous base"));
    final Path root = data.resolve(CanaiDirectory.NAME);
    Files.writeString(data.resolveSibling(".configuration-pending.json"), "proposed generation");
    Files.writeString(root.resolve(PROMPT), "Partial");
    final BoardConfiguration reopened = open().configuration(board);
    assertThat(reopened.inspect(NAME, "Base")).contains(
        new PromptOverrideDbo("Previous", "Previous base"));
    assertThatThrownBy(reopened::requireCurrent).hasMessageContaining("interrupted");
    assertThatThrownBy(() -> new ConfigurationFiles(data).complete())
        .hasMessageContaining("interrupted");
    assertThatThrownBy(() -> reopened.reset(NAME)).hasMessageContaining("interrupted");
    assertThat(root.resolve(PROMPT)).hasContent("Partial");
    assertThat(root.resolve(BASELINE)).hasContent("Previous base");
  }
}
