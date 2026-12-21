package org.tubalabs.canai.integration.ai.prompts.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptDefinition;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview.Choice;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

class PromptUpgradeTest {
  private static final PromptType TYPE = PromptType.TICKET_REWRITE;
  private static final String FIRST = "First default\n";
  private static final String NEXT = "Next default\n";
  private static final String MINE = "My instructions\n";
  private final PromptCatalog catalog = mock(PromptCatalog.class);
  @TempDir
  Path root;
  private PromptTemplates app;

  @BeforeEach
  void setUp() {
    when(catalog.types()).thenReturn(List.of(TYPE, PromptType.DESIGN));
    when(catalog.definition(TYPE)).thenReturn(new PromptDefinition(TYPE, ReplyKind.REWRITE));
    when(catalog.definition(PromptType.DESIGN)).thenReturn(
        new PromptDefinition(PromptType.DESIGN, ReplyKind.DESIGN));
    release(TYPE, FIRST);
    release(PromptType.DESIGN, "Design");
    app = openApp();
  }

  @Test
  void offersDependencyInstructionsIndependentlyForBothOverrides() throws IOException {
    final PromptType type = PromptType.INVESTIGATION_TO_TICKETS;
    when(catalog.types()).thenReturn(List.of(type));
    when(catalog.definition(type)).thenReturn(
        new PromptDefinition(type, ReplyKind.INVESTIGATION_TO_TICKETS));
    release(type, "List tasks.");
    final PromptTemplates board = new PromptTemplates(catalog, root, root.resolve("board/prompts"),
        Origin.BOARD, app::get);
    app.save(type, "Custom app");
    board.save(type, "Custom board");
    release(type, "Use dependsOn for direct earlier proposals.");
    assertThat(app.updates()).containsExactly(type);
    assertThat(board.updates()).containsExactly(type);
    board.apply(type, board.review(type).revision(), Choice.USE_BUNDLED, "");
    assertThat(board.get(type).text()).contains("dependsOn");
    assertThat(app.get(type).text()).isEqualTo("Custom app");
    app.apply(type, app.review(type).revision(), Choice.SAVE, "App with dependsOn");
    board.apply(type, board.review(type).revision(), Choice.INHERIT, "");
    assertThat(board.get(type).text()).isEqualTo("App with dependsOn");
  }

  @Test
  void comparesTheReviewedBundleAcrossReleasesAndRemembersKeepingAnOverride() throws IOException {
    app.save(TYPE, MINE);
    app.save(PromptType.DESIGN, "Custom design");
    release(TYPE, FIRST.replace("\n", "\r\n"));
    assertThat(openApp().updates()).isEmpty();
    Files.writeString(root.resolve("prompts/ticket-rewrite.md"), "Edited by hand");
    assertThat(openApp().updates()).isEmpty();

    release(TYPE, NEXT);
    final PromptTemplates restarted = openApp();
    assertThat(restarted.updates()).containsExactly(TYPE);
    final PromptReview review = restarted.review(TYPE);
    assertThat(review.reviewedDefault()).contains(FIRST);
    assertThat(review.bundled()).isEqualTo(NEXT);
    assertThat(restarted.get(TYPE).text()).isEqualTo("Edited by hand");
    restarted.apply(TYPE, review.revision(), Choice.KEEP, "unsaved draft");
    assertThat(openApp().updates()).isEmpty();
    assertThat(restarted.get(TYPE).text()).isEqualTo("Edited by hand");
    release(TYPE, "Third default");
    assertThat(openApp().updates()).containsExactly(TYPE);
    assertThat(openApp().review(TYPE).reviewedDefault()).contains(NEXT);
  }

  @Test
  void validatesRewritesAndCanReturnToFollowingBundledUpdates() throws IOException {
    app.save(TYPE, MINE);
    release(TYPE, NEXT);
    final String revision = app.review(TYPE).revision();
    assertThatThrownBy(() -> app.apply(TYPE, revision, Choice.SAVE, "${invalid}"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(app.review(TYPE).revision()).isEqualTo(revision);
    app.apply(TYPE, revision, Choice.SAVE, "Revised instructions");
    assertThat(app.get(TYPE).text()).isEqualTo("Revised instructions");
    assertThat(openApp().updates()).isEmpty();
    assertThatThrownBy(() -> app.apply(TYPE, revision, Choice.USE_BUNDLED, ""))
        .isInstanceOf(StalePromptReviewException.class);

    app.apply(TYPE, app.review(TYPE).revision(), Choice.USE_BUNDLED, "");
    assertThat(root.resolve("prompts/ticket-rewrite.md")).doesNotExist();
    assertThat(root.resolve("prompts/.baselines/ticket-rewrite.md")).doesNotExist();
    release(TYPE, "Third default");
    assertThat(openApp().updates()).isEmpty();
    assertThat(app.get(TYPE).text()).isEqualTo("Third default");
  }

  @Test
  void reviewsBoardAndAppIndependentlyAndAdoptsExactlyThePreviewedDefault() throws IOException {
    final PromptTemplates board = new PromptTemplates(catalog, root, root.resolve("board/prompts"),
        Origin.BOARD, app::get);
    app.save(TYPE, "App instructions");
    board.save(TYPE, "Board instructions");
    app.save(TYPE, "Edited app instructions");
    assertThat(board.updates()).isEmpty();
    release(TYPE, NEXT);
    final PromptReview review = board.review(TYPE);
    assertThat(board.updates()).containsExactly(TYPE);
    assertThat(review.hasCustomAppDefault()).isTrue();
    board.apply(TYPE, review.revision(), Choice.USE_BUNDLED, "");
    assertThat(board.get(TYPE).text()).isEqualTo(NEXT);
    assertThat(board.updates()).isEmpty();
    assertThat(app.updates()).containsExactly(TYPE);
    assertThat(app.get(TYPE).text()).isEqualTo("Edited app instructions");
    board.apply(TYPE, board.review(TYPE).revision(), Choice.INHERIT, "");
    assertThat(board.get(TYPE).origin()).isEqualTo(Origin.APP);
    release(TYPE, "Third default");
    assertThat(board.updates()).isEmpty();
  }

  @Test
  void reviewsLegacyKnowledgeSelectorsIndependentlyAtBothScopes() throws IOException {
    final PromptType design = PromptType.DESIGN;
    final PromptTemplates board = new PromptTemplates(catalog, root, root.resolve("board/prompts"),
        Origin.BOARD, app::get);
    final String legacy = "Our rules\n${fullTicket.memories.references}\n${memories.facts}";
    app.save(design, legacy);
    board.save(design, "Board\n${memories}");
    release(design, "Use MCP\n${fullTicket}");
    assertThat(app.updates()).containsExactly(design);
    final PromptReview review = board.review(design);
    assertThat(review.reviewedDefault()).contains("Design");
    board.apply(design, review.revision(), Choice.KEEP, "");
    assertThat(board.get(design).text()).isEqualTo("Board\n${memories}");
    assertThat(board.updates()).isEmpty();
    assertThat(app.updates()).containsExactly(design);
    assertThat(app.get(design).text()).isEqualTo(legacy);
    final String revised = "Our rules\n${productKnowledge}\n${lessons}";
    app.apply(design, app.review(design).revision(), Choice.SAVE, revised);
    assertThat(openApp().updates()).isEmpty();
    board.apply(design, board.review(design).revision(), Choice.INHERIT, "");
    assertThat(board.get(design).text()).isEqualTo(revised);
  }

  @Test
  void adoptsLegacyMarkdownWithoutGuessingItsAgeOrChangingItsContents() throws IOException {
    final Path file = Files.createDirectories(root.resolve("prompts")).resolve("ticket-rewrite.md");
    Files.writeString(file, MINE);
    assertThat(app.updates()).isEmpty();
    assertThat(file).hasContent(MINE);
    release(TYPE, NEXT);
    assertThat(openApp().updates()).containsExactly(TYPE);
    Files.writeString(file, NEXT);
    assertThat(app.updates()).isEmpty();
    Files.writeString(file, "Edited again");
    assertThat(app.updates()).isEmpty();
    assertThat(app.review(TYPE).reviewedDefault()).contains(NEXT);
  }

  @Test
  void rejectsChoicesWhenTheBundleOrLocalFileChangedWhileTheEditorWasOpen() throws IOException {
    app.save(TYPE, MINE);
    final String original = app.review(TYPE).revision();
    release(TYPE, NEXT);
    assertThatThrownBy(() -> app.apply(TYPE, original, Choice.KEEP, ""))
        .isInstanceOf(StalePromptReviewException.class);
    final String updated = app.review(TYPE).revision();
    Files.writeString(root.resolve("prompts/ticket-rewrite.md"), "Someone else's edit");
    assertThatThrownBy(() -> app.apply(TYPE, updated, Choice.USE_BUNDLED, ""))
        .isInstanceOf(StalePromptReviewException.class);
    assertThat(app.updates()).containsExactly(TYPE);
    assertThat(app.get(TYPE).text()).isEqualTo("Someone else's edit");
  }

  private PromptTemplates openApp() {
    return new PromptTemplates(catalog, root, root.resolve("prompts"), Origin.APP,
        catalog::bundled);
  }

  private void release(PromptType type, String text) {
    when(catalog.bundled(type)).thenReturn(new PromptTemplate(type, Origin.BUNDLED, text));
  }
}
