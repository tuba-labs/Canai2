package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationMessage;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation;

class InvestigationPromptTest extends BoardPromptFixture {
  private final UUID thread = UUID.randomUUID();
  private InvestigationStore chats;
  private UUID id;

  @BeforeEach
  void start() throws IOException {
    chats = new InvestigationStore(checkout);
    id = chats.create("Questions").id();
    memories.createCategory("UI");
    memories.saveCategoryInstructions("UI", "First guidance.", "");
  }

  @Test
  void disabledKnowledgeRetiresOldGuidanceAndPreservesCategoryInstructions() throws IOException {
    memories.createProduct("Policy", List.of("UI"), "Product sentinel");
    assertThat(ask(Status.COMPLETED, "UI")).contains("Product sentinel");
    settings = settings.toBuilder().knowledgeDisabled(true).build();
    assertThat(ask(Status.COMPLETED, "UI")).contains("First guidance.", "Knowledge is disabled")
        .doesNotContain("Product sentinel", "get_product_knowledge", "get_lesson", "saveRequest");
    settings = settings.toBuilder().knowledgeDisabled(false).build();
    assertThat(ask(Status.COMPLETED, "UI")).contains("Product sentinel");
  }

  @Test
  void uncertainChangesCannotBeReusedOrLeftActive() throws IOException {
    assertThat(ask(Status.COMPLETED)).doesNotContain("guidance", "allCategories");
    assertThat(ask(Status.FAILED, "UI")).contains("First guidance.");
    assertThat(ask(Status.COMPLETED)).contains("Discard all earlier category guidance");
    assertThat(ask(Status.COMPLETED, "UI")).contains("First guidance.");
    assertThat(ask(Status.STOPPED)).contains("Discard all earlier category guidance");
    assertThat(ask(Status.COMPLETED, "UI")).contains("First guidance.");
    assertThat(ask(Status.COMPLETED, "UI")).doesNotContain("First guidance.");
  }

  @Test
  void retriesReloadTheSameCategoriesWithCurrentInstructions() throws IOException {
    ask(Status.COMPLETED, "UI");
    ask(Status.FAILED, "UI");
    final String previous = memories.categoryInstructions(List.of("UI")).getFirst().revision();
    memories.saveCategoryInstructions("UI", "Updated guidance.", previous);
    final TurnDbo retry = chats.retry(chats.read(id));
    assertThat(render(retry, Status.COMPLETED)).contains("Updated guidance.")
        .doesNotContain("First guidance.");
    assertThat(chats.read(id).categories()).containsExactly("UI");
    assertThat(ask(Status.COMPLETED, "UI")).doesNotContain("Updated guidance.");
  }

  private String ask(Status status, String... categories) throws IOException {
    final InvestigationMessage question = new InvestigationMessage(Kind.CHAT, "Question",
        List.of(), Optional.empty(), Optional.of(List.of(categories)));
    return render(chats.begin(chats.read(id), question), status);
  }

  private String render(TurnDbo turn, Status status) throws IOException {
    final Conversation chat = chats.read(id);
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), "Question");
    final InvestigationPrompt prompt = InvestigationPrompt.render(prompts, input, chat, true);
    final String text = prompt.rendered().text();
    chats.exchanges().prepare(turn, input.branch(), input.commit(), ENGINE, text,
        prompt.guidance());
    final Optional<UUID> session = status == Status.COMPLETED
        ? Optional.of(thread) : Optional.empty();
    if (session.isPresent()) {
      chats.exchanges().record(turn, new HarnessResult("{\"answer\":\"OK\"}", Optional.of(ENGINE),
          Optional.empty(), session));
    }
    chats.exchanges().finish(turn, status, session, Optional.empty());
    return text;
  }
}
