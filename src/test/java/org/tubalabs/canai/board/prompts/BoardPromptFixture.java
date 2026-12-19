package org.tubalabs.canai.board.prompts;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;
import org.tubalabs.canai.tools.CanaiDirectory;

abstract class BoardPromptFixture extends TicketRepositoryFixture {
  static PromptCatalog catalog;
  static PromptContracts contracts;
  MemoryService memories;
  Harness harness;
  BoardPromptService prompts;
  PromptTemplates appTemplates;
  BoardSettingsDbo settings = BoardSettingsDbo.builder()
      .testingBranch(Optional.of("integration/ui")).deploymentBranch(Optional.of("release/ui"))
      .build();

  @BeforeAll
  static void definitions() {
    try (final AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext(
        "org.tubalabs.canai.integration.ai.prompts")) {
      catalog = spring.getBean(PromptCatalog.class);
      contracts = spring.getBean(PromptContracts.class);
    }
  }

  @BeforeEach
  void openPrompts() throws IOException {
    memories = MemoryService.open(checkout);
    harness = mock(Harness.class);
    when(harness.id()).thenReturn(ENGINE.harness());
    when(harness.supportedChoices()).thenReturn(List.of(ENGINE));
    appTemplates = new PromptTemplates(catalog, checkout, checkout.resolve("prompts"),
        Origin.APP, catalog::bundled);
    prompts = service(CLOCK);
  }

  BoardPromptService service(Clock clock) {
    final PromptTemplates templates = new PromptTemplates(catalog, checkout,
        checkout.resolve(CanaiDirectory.NAME).resolve("prompts"), Origin.BOARD, appTemplates::get);
    return new BoardPromptService(templates, catalog, contracts,
        new HarnessRegistry(List.of(harness)), () -> store, () -> memories,
        () -> settings, clock,
        () -> KnowledgeVersion.capture(checkout, KnowledgeSnapshot.of(memories, List.of()),
            memories.listCategories(), java.util.Map.of()));
  }
}
