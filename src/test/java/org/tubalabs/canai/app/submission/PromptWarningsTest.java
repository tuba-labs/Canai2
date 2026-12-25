package org.tubalabs.canai.app.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ContextSettingsDbo;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.RepositoryFork;
import org.tubalabs.canai.tools.RepositoryYaml;

class PromptWarningsTest {
  private final EngineChoice engine = new EngineChoice("fixture", null, null);
  private final BoardBaseDbo board = new BoardBaseDbo("demo", "Example", "repo", null);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final HarnessRun run = mock(HarnessRun.class);

  @Test
  void legacyBudgetRemainsExplicit() throws IOException {
    final ContextSettingsDbo settings = RepositoryYaml.builder().build().readValue(
        "repository: repo\ndetail: FILES\ntokens: 64000\n", ContextSettingsDbo.class);
    assertThat(settings.tokens()).isEqualTo(64000);
    assertThat(settings.warningBytes()).isEqualTo(96000);
  }

  @Test
  void distinguishesSeparateDeliveryAndLabelsOnlyCatalogNames() {
    final MemoryDbo fact = new MemoryDbo("test", true, List.of("Search"), "Title", "Private");
    final KnowledgeSnapshot knowledge = new KnowledgeSnapshot(
        Map.of(fact.entryId(), fact), Map.of());
    final RepositoryBaseline baseline = new RepositoryBaseline(UUID.randomUUID(), "p", "d", "m");
    final String text = "productKnowledge:\n  - id: \"" + fact.entryId()
        + "\"\n    content: \"Private secret=xyz\"\n";
    final HarnessRequest request = new HarnessRequest(engine, text, Path.of("a"), Path.of("b"))
        .toBuilder().repositoryFork(Optional.of(new RepositoryFork(baseline, "ø"))).build();
    assertThat(SubmissionSize.measure(request, 0).total()).isEqualTo(text.length());
    assertThat(SubmissionSize.measure(request, -1).repository()).contains("unavailable");
    request.counters().instructionBytes(10);
    final SubmissionSize sent = SubmissionSize.measure(request, 35);
    assertThat(sent.total()).isEqualTo(text.length() + 47);
    final PromptWarningDbo warning = sent.warning("Conversation", "Design", 50, text, knowledge,
        List.of());
    assertThat(warning.summary()).contains("Search", "Repository map 35", "Revision update 2")
        .doesNotContain("Private", "secret", "xyz");
  }

  @Test
  void exactThresholdAndIgnoreAreIsolatedAcrossConversationsAndTickets(@TempDir Path root)
      throws IOException {
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo",
        ContextSettingsDbo.Detail.FILES, 50, 4));
    final PromptWarnings warnings = new PromptWarnings(
        new CanaiRuntimeDirectory("", root.toString()), settings, mock(BoardMemoryManager.class));
    final Attempt attempt = Attempt.interactive(board.id(), UUID.randomUUID(), engine,
        "Investigation", List.of());
    final HarnessRequest exact = new HarnessRequest(engine, "øø", root, root);
    warnings.submitted(board, attempt, exact, run);
    assertThat(warnings.list(board)).isEmpty();
    final HarnessRequest large = exact.toBuilder().prompt("øø!").conversation(UUID.randomUUID())
        .build();
    warnings.submitted(board, attempt, large, run);
    assertThat(warnings.list(board)).singleElement().satisfies(warning ->
        assertThat(warning.total()).isEqualTo(5));
    warnings.ignore(board, warnings.list(board).getFirst());
    warnings.submitted(board, attempt.toBuilder().id(UUID.randomUUID()).build(), large, run);
    assertThat(warnings.list(board)).isEmpty();
    warnings.submitted(board, attempt, large.toBuilder().conversation(UUID.randomUUID()).build(),
        run);
    assertThat(warnings.list(board)).hasSize(1);
    warnings.ignore(board, warnings.list(board).getFirst());
    for (final String id : List.of("CA-261225-ABC234", "CA-261225-ABC234", "CA-261225-ABC235")) {
      warnings.submitted(board, attempt.toBuilder().ticket(Optional.of(new TicketId(id))).build(),
          large, run);
      if (id.endsWith("4") && !warnings.list(board).isEmpty()) {
        warnings.ignore(board, warnings.list(board).getFirst());
      }
    }
    assertThat(warnings.list(board)).extracting(PromptWarningDbo::subject)
        .containsExactly("CA-261225-ABC235");
  }
}
