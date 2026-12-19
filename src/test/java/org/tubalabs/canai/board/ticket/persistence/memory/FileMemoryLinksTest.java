package org.tubalabs.canai.board.ticket.persistence.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.ConnectedMemoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class FileMemoryLinksTest extends TicketRepositoryFixture {
  @Test
  void membershipsSurviveCatalogEditsAndAreIndependentOfHistoricalContext() throws IOException {
    final MemoryService catalog = MemoryService.open(checkout);
    final MemoryDbo memory = new MemoryDbo("setup.md", true, List.of("Build"), "", "Original fact");
    catalog.saveMemory(memory);
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final ConnectedMemoryDbo link = store.memories().connect(id, memory.memoryId(), "System");
    final TicketMemoryCategoryDbo category = store.categories().add(id, "Build", "Petter");
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ENGINE, memory.memory(), Optional.empty());
    assertThatThrownBy(() -> store.memories().connect(id, "setup.md", "Codex"))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> store.categories().add(id, "Build", "System"))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> store.memories().disconnect(id, "../setup.md"))
        .isInstanceOf(IllegalArgumentException.class);
    catalog.saveMemory(memory.toBuilder().memory("Revised fact").build());
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    catalog.deleteMemory(memory);
    open();
    assertThat(store.memories().list(id)).containsExactly(link);
    assertThat(store.categories().find(id, "Build")).contains(category);
    assertThat(store.unresolvedMemories(catalog)).hasSize(2);
    assertThat(store.unresolvedMemories(catalog)).anySatisfy(problem -> {
      assertThat(problem.problemId()).isEqualTo(id + "/memory/" + link.id());
      assertThat(problem.name()).contains("missing Product knowledge entry", "setup.md");
    });
    assertThat(store.tickets().find(id)).contains(ticket);
    assertThat(store.prompts().find(id, request.id())).contains(request);
    store.categories().remove(id, "Build");
    store.memories().disconnect(id, "setup.md");
    assertThat(store.categories().list(id)).isEmpty();
    assertThat(store.memories().find(id, "setup.md")).isEmpty();
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
  }
}
