package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.mcp.McpUsage;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;

class AgentBoardTest {
  @Test
  void managedPublicationChecksRegistrationAndWaitsForTheNextOwnerAtHandover() {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final UUID exchange = UUID.randomUUID();
    final RestartAdmission admission = new RestartAdmission();
    final TestingOperations testing = mock(TestingOperations.class);
    final AgentBoard listener = new AgentBoard(admission, id -> Optional.of(board),
        mock(BoardTicketTools.class), mock(KnowledgeTools.class), mock(McpUsage.class), testing);
    final Optional<String> source = Optional.of("a".repeat(40));
    final Optional<String> target = Optional.of("b".repeat(40));
    final List<String> files = List.of("style.css");
    final String request = AgentJson.encode(
        new TestingTools.Call(board, exchange, source, target, files));
    final String receipt = "PUBLISHED " + "c".repeat(40);
    when(testing.invoke(board, exchange, source, target, files)).thenReturn(Optional.of(receipt));
    assertThat(listener.integrate(request)).isEqualTo(receipt);
    final BoardBaseDbo changed = board.toBuilder().gitPath("other").build();
    assertThat(listener.integrate(AgentJson.encode(
        new TestingTools.Call(changed, exchange, source, target, files))))
        .isEqualTo("NOT_AUTHORIZED");
    admission.beginPreparation();
    admission.request();
    assertThat(listener.integrate(request)).isEmpty();
    verify(testing).invoke(board, exchange, source, target, files);
    verifyNoMoreInteractions(testing);
  }
}
