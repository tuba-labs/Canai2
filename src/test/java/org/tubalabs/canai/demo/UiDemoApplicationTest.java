package org.tubalabs.canai.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.tubalabs.canai.CanaiApplication;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Round;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@SpringBootTest(classes = {CanaiApplication.class, UiDemoConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UiDemoApplicationTest {
  @TempDir
  static Path runtime;

  @DynamicPropertySource
  static void useDemoRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @Test
  void startsWithAnAnsweredInterviewAndItsPendingFollowUp(@Autowired BoardBaseService boards,
      @Autowired BoardTicketManager tickets) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(boards.list().getFirst());
    final TicketMetadata ticket = store.tickets().listActive().stream()
        .filter(item -> item.title().equals("Interview · Follow-up question"))
        .findFirst().orElseThrow();
    final List<Round> rounds = store.input().transcript(ticket.id());
    assertThat(rounds).extracting(round -> round.header().state())
        .containsExactly(State.RESUMED, State.AWAITING_ANSWERS);
    assertThat(rounds.getFirst().questions().getFirst().answer())
        .contains("Save the priority and category filters.");
    assertThat(store.input().current(ticket.id())).contains(rounds.getLast().header());
  }
}
