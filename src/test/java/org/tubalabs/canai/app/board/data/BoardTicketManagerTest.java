package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.integration.ai.EngineChoice;

class BoardTicketManagerTest {
  @TempDir
  Path home;

  @Test
  void cacheMissDoesNotResolveACheckoutOrOpenBoardServices() {
    final BoardBaseService boards = mock(BoardBaseService.class);
    final BoardMemoryManager memories = mock(BoardMemoryManager.class);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final BoardTicketManager manager = new BoardTicketManager(boards, memories,
        instant -> new TicketId("CA-261128-ABC234"), settings, new TicketDocuments(),
        mock(ModelPricingService.class), mock(OperationalAlerts.class), ignored -> {});
    final BoardBaseDbo board = new BoardBaseDbo("cold", "Cold", "source", "key");
    assertThat(manager.cachedDisplay(board)).isEmpty();
    assertThat(manager.opened()).isEmpty();
    verifyNoInteractions(boards, memories, settings);
  }

  @Test
  void scopesRepositoriesLocksAndProblemsToTheirRegisteredSourceCheckout() throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo one = register(boards, "one", "source");
    final BoardBaseDbo two = register(boards, "two", "source");
    final TicketId id = new TicketId("CA-261128-ABC234");
    final BoardMemoryManager memories = new BoardMemoryManager(boards);
    final BoardTicketManager manager = new BoardTicketManager(boards, memories,
        instant -> id, mock(BoardSettingsManager.class), new TicketDocuments(),
        mock(ModelPricingService.class), mock(OperationalAlerts.class), ignored -> {});
    final BoardTicketProblems problems = new BoardTicketProblems(boards, memories, manager,
        Optional.empty());
    final TicketGitRepoStorage first = manager.forBoard(one);
    assertThat(manager.forBoard(one)).isSameAs(first);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo original = first.tickets()
        .createTicket(new TicketDraft("First", "", TicketPriority.LOW, false, engine, engine));
    final TicketDbo independent = manager.forBoard(two).tickets()
        .createTicket(new TicketDraft("Second", "", TicketPriority.MEDIUM, false, engine, engine));
    first.memories().connect(id, "deleted.md", "System");
    assertThat(first.tickets().find(id)).contains(original);
    assertThat(manager.forBoard(two).tickets().find(id)).contains(independent);
    assertThat(problems.problems()).singleElement().satisfies(problem -> {
      assertThat(problem.problemId()).startsWith("one/");
      assertThat(problem.name()).contains("deleted.md");
    });
    final Path catalog = Files.createDirectories(boards.boardCheckoutDirectory(one)
        .resolve(".canai/memories"));
    Files.writeString(catalog.resolve("deleted.md"), "Build\nRestored from Git");
    manager.refresh(one);
    assertThat(problems.problems()).isEmpty();
  }
}
