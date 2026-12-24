package org.tubalabs.canai.app.ticket.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.tools.IdGenerator;

class FailureAdviceTest extends AdviceFixture {
  private final FileSystem boardFiles = InMemoryBoards.boardFiles();

  @Override
  @BeforeEach
  protected void open() throws IOException {
    // Keep local session receipts and game sources on the native checkout.
    store = new TicketGitRepoStorage(Files.createDirectory(boardFiles.getPath("/board")),
        new IdGenerator(), CLOCK, () -> DEFAULTS);
  }

  @AfterEach
  void closeBoard() throws IOException {
    boardFiles.close();
  }

  @Test
  void includesLaterCanaiEvidenceAndRecoveryInAnUnrelatedGameRepository() throws IOException {
    final TicketDbo ticket = running();
    final TicketPromptRequestDbo request = exchange(ticket, original.toString());
    final TicketDiagnosticDbo diagnostic = TicketDiagnosticDbo.builder().ticketId(ticket.id())
        .id(request.id()).stage(ticket.ticketSubState().orElseThrow()).origin(Origin.GIT)
        .code("TARGET_CHANGED").operation("Check target before push")
        .expected("Testing still at pinned revision").observed("Competing update")
        .completed("Result verified and checkpointed.").uncertainty("No push attempted.")
        .sourceRevision(Optional.of(BASE)).targetRevision(Optional.of("a".repeat(40)))
        .resultRevision(Optional.of("d".repeat(40))).expectedRevision(Optional.of("a".repeat(40)))
        .observedRevision(Optional.of("b".repeat(40))).build();
    store.recordWorkFailure(new TicketWorkFailureDbo(ticket.id(), request.id(),
        "Testing advanced. token=hidden", Kind.VERIFICATION), Optional.of(diagnostic));
    final AdviceTopic topic = new AdviceTopic(ticket.id(), request.id(), Optional.empty());
    final TicketMetadata before = store.metadata(ticket.id());
    final Conversation first = ask(topic);
    assertThat(sent.getFirst().prompt()).contains("Canai verifies the merge",
        "after the agent returned", "TARGET_CHANGED", "Check target before push",
        "testing branch changed", "Result verified and checkpointed.", "No push attempted.",
        "Retry", "another merge against the latest testing branch", "implementation is preserved",
        BASE, "a".repeat(40), "b".repeat(40), "d".repeat(40), ticket.id().value())
        .doesNotContain("Private worker", "hidden", "Rework");
    assertThat(sent.getFirst().thread()).contains(new HarnessThread(original, true));
    assertThat(store.currentRetry(ticket.id())).isEmpty();
    assertThat(store.metadata(ticket.id())).isEqualTo(before);
    assertThat(store.prompts().history(ticket.id())).hasSize(1);
    assertThat(store.prompts().diagnostic(ticket.id(), request.id())).contains(diagnostic);
    assertThat(source.resolve("game.js")).hasContent("movePlayer();");

    store.retryExecution(ticket.id(), before.version(), request.id());
    final UUID retry = UUID.randomUUID();
    final TicketPromptRequestDbo next = exchange(store.tickets().find(ticket.id()).orElseThrow(),
        retry.toString());
    store.recordWorkFailure(new TicketWorkFailureDbo(ticket.id(), next.id(),
        "Missing game assets", Kind.AGENT));
    final AdviceTopic newer = new AdviceTopic(ticket.id(), next.id(), Optional.empty());
    assertThat(advice.history(board, newer)).isEmpty();
    assertThat(advice.history(board, topic)).contains(first);
    assertThatThrownBy(() -> advice.ask(board, topic, Optional.of(first.revision()), "Stale?",
        updates::add)).isInstanceOf(TicketOptimisticLockingException.class);
    ask(newer);
    assertThat(sent).hasSize(2);
    assertThat(sent.getLast().thread()).contains(new HarnessThread(retry, true));
    assertThat(sent.getLast().prompt()).contains("Missing game assets")
        .doesNotContain("TARGET_CHANGED", "Private worker");
  }

  @Test
  void describesValidationAndUsesOnlyTheCurrentCleanupFailureAfterCancellation()
      throws IOException {
    final TicketDbo ticket = running();
    final TicketPromptRequestDbo request = exchange(ticket, original.toString());
    final long version = store.metadata(ticket.id()).version();
    store.prompts().recordInvalidReply(new TicketInvalidReplyDbo(ticket.id(), request.id(),
        version, "Missing outcome."));
    final AdviceTopic first = new AdviceTopic(ticket.id(), request.id(), Optional.empty());
    ask(first);
    assertThat(sent.getFirst().thread()).contains(new HarnessThread(original, true));
    assertThat(sent.getFirst().prompt()).contains("Missing outcome.", "after the agent returned",
        "Move to history", "Retry", "Cancel ticket").doesNotContain("Private worker");
    store.cancellations().request(ticket.id(), version, request.id(), "Tester");
    final TicketCancellationDbo job = store.cancellations().current(ticket.id()).orElseThrow();
    final TicketPromptRequestDbo cleanup = store.cancellations().claim(job, ENGINE,
        new RenderedPrompt(PromptType.CANCEL, "Private cleanup",
            contracts.forRequest(ReplyKind.CANCEL, List.of(), List.of()))).orElseThrow();
    store.promptResponses().record(new TicketPromptResponseDbo(ticket.id(), cleanup.id(), false,
        "Harness unavailable", cleanup.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()));
    store.cancellations().fail(cleanup, State.FAILED, "No cleanup engine. password=hidden");
    final TicketMetadata before = store.metadata(ticket.id());
    assertThatThrownBy(() -> ask(first)).isInstanceOf(TicketOptimisticLockingException.class);
    ask(new AdviceTopic(ticket.id(), cleanup.id(), Optional.empty()));
    assertThat(sent).hasSize(2);
    assertThat(sent.getLast().thread()).isEmpty();
    assertThat(sent.getLast().choice()).isEqualTo(ENGINE);
    assertThat(sent.getLast().prompt()).contains("No cleanup engine.", "Retry cleanup",
        cleanup.id().toString()).doesNotContain("hidden", "Missing outcome.", "Private cleanup",
            "Cancel ticket", "Move to history");
    assertThat(store.metadata(ticket.id())).isEqualTo(before);
    assertThat(store.cancellations().current(ticket.id()).orElseThrow().state())
        .isEqualTo(State.FAILED);
  }

  @Test
  void invalidAdviceCannotChangeRetryEligibilityOrRecordAWorkflowReply() {
    final TicketDbo ticket = running();
    final TicketPromptRequestDbo request = exchange(ticket, original.toString());
    store.recordWorkFailure(new TicketWorkFailureDbo(ticket.id(), request.id(),
        "Could not finish.", Kind.AGENT));
    final TicketMetadata before = store.metadata(ticket.id());
    final AdviceTopic topic = new AdviceTopic(ticket.id(), request.id(), Optional.empty());
    doReturn(result("{\"outcome\":\"merged\"}", UUID.randomUUID())).when(codex).start(any());
    assertThatThrownBy(() -> ask(topic)).isInstanceOf(InvalidPromptReplyException.class);
    assertThat(store.metadata(ticket.id())).isEqualTo(before);
    assertThat(store.prompts().history(ticket.id())).hasSize(1);
    assertThat(store.currentRetry(ticket.id())).isEmpty();
    assertThat(store.retryExecution(ticket.id(), before.version(), request.id()).id())
        .isEqualTo(request.id());
    assertThat(source.resolve("game.js")).hasContent("movePlayer();");
  }
}
