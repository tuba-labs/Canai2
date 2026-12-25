package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.RunSubmission;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class TicketLaunchTest {
  @Test
  void resolvesTicketPolicyWithoutSendingTheTicketOrRegistration() {
    final BoardBaseDbo board = new BoardBaseDbo("one", "Private name", "private-repo", null);
    final Harness harness = mock(Harness.class);
    when(harness.supportsBoardMcp()).thenReturn(true);
    final EngineChoice choice = new EngineChoice("codex", null, null);
    final TicketPromptRequestDbo prompt = new TicketPromptRequestDbo(
        new TicketId("CA-261220-ABC234"), UUID.randomUUID(), PromptType.IMPLEMENTATION,
        "As written", choice,
        OffsetDateTime.parse("2026-12-25T00:00Z"), Optional.empty());
    final HarnessRequest request = new HarnessRequest(choice, prompt.message(),
        Path.of("work"), Path.of("output"), Access.WORKSPACE_WRITE)
        .toBuilder().operation(Operation.IMPLEMENTATION).build();
    final Duration timeout = Duration.ofMinutes(2);
    final TicketPromptRequestDbo fragment = prompt.toBuilder().type(PromptType.GIT).build();
    assertThatThrownBy(() -> TicketLaunch.prepare(board, fragment, harness, request, timeout))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fragment");
    final RunSubmission run = TicketLaunch.prepare(board, prompt, harness, request, timeout);
    assertThat(run.steering()).isTrue();
    assertThat(run.mcp().orElseThrow().leases()).isTrue();
    assertThat(run.mcp().orElseThrow().testing()).isFalse();
    final String wire = AgentJson.encode(run);
    assertThat(wire).doesNotContain("correctionOf", "timestamp", "Private name", "private-repo");
    assertThat(AgentJson.decode("{\"future\":true," + wire.substring(1), RunSubmission.class))
        .isEqualTo(run);

    final TicketPromptRequestDbo correction = prompt.toBuilder()
        .correctionOf(Optional.of(UUID.randomUUID())).build();
    final HarnessRequest text = request.toBuilder().access(Access.READ_ONLY)
        .operation(Operation.TEXT_ONLY).build();
    final RunSubmission repair = TicketLaunch.prepare(board, correction, harness, text, timeout);
    assertThat(repair.mcp()).isEmpty();
    assertThat(repair.steering()).isFalse();
    assertThat(AgentJson.encode(repair)).doesNotContain("correctionOf",
        correction.correctionOf().orElseThrow().toString());
  }
}
