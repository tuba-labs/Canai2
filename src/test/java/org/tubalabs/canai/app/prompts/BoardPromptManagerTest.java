package org.tubalabs.canai.app.prompts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsFixture;
import org.tubalabs.canai.board.prompts.BoardPromptService;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptDefinition;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

class BoardPromptManagerTest {
  private static final PromptType TYPE = PromptType.CATEGORY_CHECK;
  @TempDir
  Path home;
  private final PromptCatalog catalog = new PromptCatalog(
      List.of(new PromptDefinition(TYPE, ReplyKind.CATEGORY)));

  BoardPromptManagerTest() throws IOException {
  }

  @Test
  void boardsInheritAppEditsAndResetToLiveDefaults() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final AppPromptService app = new AppPromptService(runtime, catalog);
    assertThat(app.get(TYPE).origin()).isEqualTo(Origin.BUNDLED);
    app.save(TYPE, "app one ${categoryText}");
    final BoardBaseService boards = registrations(runtime);
    final BoardBaseDbo first = register(boards, "first", "source");
    final BoardBaseDbo second = register(boards, "second", "source");
    final BoardTicketManager tickets = mock(BoardTicketManager.class);
    final BoardPromptManager manager = new BoardPromptManager(app, tickets,
        new BoardMemoryManager(boards), BoardSettingsFixture.createSettings(runtime, boards,
            new HarnessRegistry(List.of())), catalog,
        new PromptContracts(),
        new HarnessRegistry(List.of()));
    final BoardPromptService one = manager.forBoard(first);
    final BoardPromptService two = manager.forBoard(second);
    assertThat(one.templates().get(TYPE).origin()).isEqualTo(Origin.APP);
    final PromptInput.Category input = new PromptInput.Category("Layout");
    one.templates().save(TYPE, "first board ${categoryText}");
    app.save(TYPE, "app two ${categoryText}");
    assertThat(manager.forBoard(first).render(TYPE, input).text()).endsWith("first board Layout");
    assertThat(two.render(TYPE, input).text()).endsWith("app two Layout");
    assertThat(one.templates().get(TYPE).origin()).isEqualTo(Origin.BOARD);
    assertThatThrownBy(() -> one.templates().save(TYPE, "invalid ${ticket.id}"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(one.templates().get(TYPE).text()).isEqualTo("first board ${categoryText}");
    one.templates().reset(TYPE);
    assertThat(one.render(TYPE, input).validateReply("{\"existingCategory\":null}"))
        .isEqualTo(new PromptReply.Category(Optional.empty()));
    assertThat(one.templates().get(TYPE).text()).isEqualTo("app two ${categoryText}");
    app.reset(TYPE);
    assertThat(two.templates().get(TYPE).origin()).isEqualTo(Origin.BUNDLED);
    verifyNoInteractions(tickets);
  }

  @Test
  void identifiesInvalidExternalEditsAndCanReplaceThem() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final AppPromptService app = new AppPromptService(runtime, catalog);
    app.save(TYPE, "before");
    final Path path = runtime.path().resolve("prompts/category-check.md");
    Files.writeString(path, "${bad}");
    assertThatThrownBy(() -> app.get(TYPE)).isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("APP prompt CATEGORY_CHECK");
    Files.write(path, new byte[]{-1});
    assertThatThrownBy(() -> app.get(TYPE)).isInstanceOf(IOException.class)
        .hasMessageContaining("APP prompt CATEGORY_CHECK");
    app.save(TYPE, "after");
    assertThat(new AppPromptService(runtime, catalog).get(TYPE).text()).isEqualTo("after");
  }
}
