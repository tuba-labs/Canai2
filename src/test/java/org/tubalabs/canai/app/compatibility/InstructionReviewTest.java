package org.tubalabs.canai.app.compatibility;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.compatibility.Assessment.Kind;
import org.tubalabs.canai.app.compatibility.Assessment.Section;
import org.tubalabs.canai.app.prompts.TextOnlyDesign;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartPendingException;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSkills;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitDocuments.Snapshot;
import org.tubalabs.canai.integration.git.GitSkills.Target;

@Tag("automated-integration")
class InstructionReviewTest {
  private final BoardBaseDbo board = new BoardBaseDbo("shop", "Shop", "git", null);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardMemoryManager memories = mock(BoardMemoryManager.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final BoardSkills skills = mock(BoardSkills.class);
  private final TextOnlyDesign agent = mock(TextOnlyDesign.class);
  private final GitDocuments git = mock(GitDocuments.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final InstructionReview review = new InstructionReview(skills, settings, memories,
      git, agent, admission);
  private final ReviewedPublication publisher = new ReviewedPublication(boards, settings,
      memories, skills, git, review);
  private MemoryService products;

  @BeforeEach
  void setup(@TempDir Path home) throws IOException {
    products = MemoryService.products(home);
    when(memories.forBoard(board)).thenReturn(products);
    when(boards.find(board.id())).thenReturn(Optional.of(board));
    when(settings.branchLock(board)).thenReturn(this);
    when(skills.testing(board)).thenReturn(new Target(home, null, "test"));
    when(settings.loadTicketDefaults(board)).thenReturn(BoardSettingsDbo.builder().build());
  }

  @Test
  void scheduledReviewCannotLaunchAfterRestartBeginsDuringGitRead() {
    when(git.read(any())).thenAnswer(invocation -> {
      admission.beginPreparation();
      return new Snapshot("1", Map.of("Shop.md", "Example"), Map.of());
    });
    assertThatThrownBy(() -> review.inspect(board, false))
        .isInstanceOf(RestartPendingException.class);
    assertThat(review.latest(board)).isNull();
    verifyNoInteractions(agent);
  }

  @Test
  void manualReviewCanFinishDuringRestart() throws IOException {
    when(git.read(any())).thenReturn(new Snapshot("1", Map.of("AGENTS.md", "Example"), Map.of()));
    when(agent.reviewInstructions(any(), any())).thenAnswer(invocation -> {
      admission.beginPreparation();
      assertThat(Thread.interrupted()).isFalse();
      return json(false, List.of());
    });
    assertThat(review.inspect(board, true).complete()).isTrue();
  }

  @Test
  void onlyRelevantChangesConsumeAllowance() throws IOException {
    final String rule = "Maintain product requirements in CanAI Knowledge.";
    final Map<String, String> mention = Map.of("AGENTS.md", "See CanAI Knowledge.");
    final Map<String, String> clear = Map.of("AGENTS.md", rule);
    final Map<String, String> docs = Map.of("AGENTS.md", rule, "Shop.md", "Example");
    when(git.read(any())).thenReturn(new Snapshot("0", Map.of(), Map.of()),
        new Snapshot("1", mention, Map.of()), new Snapshot("2", mention, Map.of()),
        new Snapshot("3", clear, Map.of()), new Snapshot("4", docs, Map.of()));
    when(agent.reviewInstructions(any(), any())).thenReturn(json(false, List.of()),
        json(true, List.of(new Section("AGENTS.md", rule, Kind.INSTRUCTION, "Clear", "", "", ""))));
    assertThat(review.inspect(board, false).assessment().warning()).isTrue();
    assertThat(review.inspect(board, false).assessment().warning()).isTrue();
    assertThat(review.inspect(board, false).reused()).isTrue();
    assertThat(review.inspect(board, false).assessment().warning()).isFalse();
    assertThat(review.inspect(board, false).reused()).isFalse();
    assertThat(review.inspect(board, false).reused()).isTrue();
    products.createProduct("Payment", List.of("Shop"), "Pay once.");
    assertThat(review.inspect(board, false).reused()).isFalse();
    assertThat(review.inspect(board, true).reused()).isFalse();
    verify(agent, times(5)).reviewInstructions(any(), any());
    verify(git, never()).publish(any(), any(), any(), any());
  }

  @Test
  void separatesMixedSectionsAndSavesBeforeDeleting() throws IOException {
    final MemoryDbo existing = products.createProduct("Returns", List.of("Shop"), "Refunds.");
    final String id = existing.entryId().toString();
    final Map<String, String> files = Map.of("Shop.md", "Pay once.\nUse SQL.\nMaybe.\nNo refunds.",
        "Returns.md", "Allow returns.", "AGENTS.md", "Maintain [returns](Returns.md)");
    final Snapshot source = new Snapshot("one", files, Map.of());
    when(git.read(any())).thenReturn(source);
    when(agent.reviewInstructions(any(), any())).thenReturn(json(false, List.of(
        new Section("Shop.md", "Pay once.", Kind.PRODUCT, "", "", "Payment", "Shop"),
        new Section("Shop.md", "Use SQL.", Kind.TECHNICAL, "", "", "", ""),
        new Section("Shop.md", "Maybe.", Kind.AMBIGUOUS, "", "", "", ""),
        new Section("Shop.md", "No refunds.", Kind.CONFLICT, "", id, "", ""),
        new Section("Returns.md", "Allow returns.", Kind.EQUIVALENT, "", id, "", ""))));
    final InstructionReview.Result result = review.inspect(board, false);
    assertThat(MigrationPlan.preview(result, Set.of()).changes()).containsOnlyKeys("AGENTS.md");
    assertThatThrownBy(() -> MigrationPlan.preview(result, Set.of(1)))
        .isInstanceOf(IllegalArgumentException.class);
    final MigrationPlan plan = MigrationPlan.preview(result, Set.of(0, 4));
    assertThat(plan.changes().get("Shop.md")).contains("Use SQL.", "Maybe.", "No refunds.")
        .doesNotContain("Pay once.");
    assertThat(plan.changes().get("AGENTS.md")).contains("AGENTS.md#product-requirements");
    assertThat(plan.changes()).containsEntry("Returns.md", "");
    assertThat(products.getMemories()).hasSize(1);
    when(git.publish(any(), any(), any(), any())).thenAnswer(call -> {
      assertThat(products.getMemories()).extracting(MemoryDbo::memory)
          .containsExactlyInAnyOrder("Refunds.", "Pay once.");
      return "published";
    });
    assertThat(publisher.publish(board, plan)).isEqualTo("published");
    assertThatThrownBy(() -> publisher.publish(board, plan))
        .isInstanceOf(IllegalStateException.class);
    when(git.read(any())).thenReturn(new Snapshot("two", files, Map.of()));
    assertThatThrownBy(() -> publisher.publish(board, plan))
        .isInstanceOf(IllegalStateException.class);
    verify(git).publish(any(), any(), any(), any());
  }

  @Test
  void failedPreservationStopsBeforeAnyPublication() throws IOException {
    final Snapshot source = new Snapshot("one", Map.of("Shop.md", "Pay once."), Map.of());
    when(git.read(any())).thenReturn(source);
    when(agent.reviewInstructions(any(), any())).thenReturn(json(false, List.of(
        new Section("Shop.md", "Pay once.", Kind.PRODUCT, "", "", "Payment", "Shop"))));
    final MigrationPlan plan = MigrationPlan.preview(review.inspect(board, false), Set.of(0));
    final MemoryService unavailable = mock(MemoryService.class);
    when(unavailable.current()).thenReturn(products.current());
    when(memories.forBoard(board)).thenReturn(unavailable);
    assertThatThrownBy(() -> publisher.publish(board, plan))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("replacement");
    verify(git, never()).publish(any(), any(), any(), any());
  }

  private String json(boolean directs, List<Section> sections) throws IOException {
    return new ObjectMapper().writeValueAsString(new Assessment(directs, "Review", sections));
  }
}
