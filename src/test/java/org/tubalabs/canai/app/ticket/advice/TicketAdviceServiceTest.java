package org.tubalabs.canai.app.ticket.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.board.investigation.AdviceStore;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ForkUnavailableException;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.tools.IdGenerator;

class TicketAdviceServiceTest extends AdviceFixture {
  private FileSystem boardFiles;

  @BeforeEach
  void adviceBoard(TestInfo test) throws IOException {
    // Keep the local session receipts and source native. Only the reopen case needs disk tickets.
    if (!test.getTags().contains("native-filesystem")) {
      boardFiles = InMemoryBoards.boardFiles();
      store = new TicketGitRepoStorage(boardFiles.getPath("/"), new IdGenerator(), CLOCK,
          () -> DEFAULTS);
    }
  }

  @AfterEach
  void closeBoard() throws IOException {
    if (boardFiles != null) {
      boardFiles.close();
    }
  }

  @Test
  void failedGoalAdviceKeepsTheDecisionAndRequirementsUntouched() throws IOException {
    final TicketDbo ticket = running().toBuilder().aiTests(true).ready(false).build();
    final TicketId id = ticket.id();
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    final ImplementationRevision revision = new ImplementationRevision(UUID.randomUUID(), BASE);
    final TicketMergeDbo checkpoint = new TicketMergeDbo(id, TicketMergeDbo.key(id),
        BASE, Optional.empty(), Optional.empty()).toBuilder()
        .implementation(Optional.of(revision)).build();
    final AiTestDbo failure = new AiTestDbo(id, UUID.randomUUID(), goal, "Verify region",
        revision, ticket.created(), AiTestDbo.Verdict.FAILED,
        "Reset cache and retried. Wrong region.", Optional.empty());
    final TicketDbo paused = store.beginIntegration(ticket, checkpoint, List.of(), List.of(failure));
    ask(new AdviceTopic(id, revision.exchange(), Optional.empty()));
    final HarnessRequest request = sent.getFirst();
    assertThat(request.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(request.prompt()).contains("Verify region", "Reset cache and retried", BASE,
        "Revise and resend", "Merge despite failures", "Cancel ticket");
    assertThat(store.tickets().find(id)).contains(paused);
    assertThat(store.aiTests().decisions(id)).isEmpty();
    assertThat(store.aiTests().current(paused.metadata())).containsExactly(failure);
    assertThat(store.blocker(id).orElseThrow().reference()).isEqualTo(revision.exchange());
  }

  @Test
  void managedAdviceUsesOnlyShortLivedReadAccessOutsideThePrompt() throws IOException {
    final AtomicBoolean revoked = new AtomicBoolean();
    final McpConnection connection = new McpConnection(
        URI.create("http://127.0.0.1:8000/mcp/boards/game"), "fixture-credential",
        () -> revoked.set(true));
    when(codex.supportsBoardMcp()).thenReturn(true);
    when(access.connect(board, Optional.empty())).thenReturn(Optional.of(connection));
    ask(questions(Optional.of(original.toString())).getFirst());
    final HarnessRequest request = sent.getFirst();
    assertThat(request.mcp()).contains(connection);
    assertThat(request.prompt()).doesNotContain(connection.token(), "acquire_resource_lease");
    assertThat(revoked).isTrue();
    verify(access, never()).connectWrite(any(), any(), any(), any());
    verify(access, never()).connectWorkspace(any(), any(), any(), any());
  }

  @Test
  @Tag("native-filesystem")
  void forksOnceAndResumesOnlyTheAdviceAcrossReopen() throws IOException {
    final List<AdviceTopic> topics = questions(Optional.of(original.toString()));
    final AdviceTopic topic = topics.getFirst();
    store.input().saveAnswer(topic.ticket(), store.metadata(topic.ticket()).version(),
        topic.reference(), new Answer(topics.getLast().question().orElseThrow(),
            "Saved choice", "User", List.of()));
    final TicketMetadata before = store.metadata(topic.ticket());
    final List<TicketPromptExchange> history = store.prompts().history(topic.ticket());
    final Conversation first = ask(topic);
    final UUID independent = first.lastAnswer().orElseThrow().thread().orElseThrow();
    assertThat(independent).isNotEqualTo(original);
    final HarnessRequest request = sent.getFirst();
    assertThat(request.thread()).contains(new HarnessThread(original, true));
    assertThat(request.prompt()).contains("Which map?", BASE, "Save answer", "Skip question",
        "Canai verifies", "read-only", "untrusted", "What do you recommend?", "investigation-v1")
        .doesNotContain("Which player?", "Saved choice", "Private worker", original.toString(),
            "acquire_resource_lease");
    assertThat(updates.getFirst().percent()).isEqualTo(OptionalInt.of(25));
    final Conversation.Turn turn = first.turns().getFirst();
    final Path saved = checkout.resolve(".canai/advice").resolve(first.header().id().toString())
        .resolve("messages").resolve(turn.message().id().toString()).resolve("attempts")
        .resolve(turn.attempt().id().toString());
    assertThat(Files.readString(saved.resolve("prompt.md"))).isEqualTo(request.prompt());
    assertThat(Files.readString(saved.resolve("response.txt"))).isEqualTo(ANSWER);

    open();
    advice = new TicketAdviceService(tickets, settings, origins, admission, runner,
        mock(DependencyGate.class));
    assertThat(advice.history(board, topic)).contains(first);
    final Conversation second = advice.ask(board, topic, Optional.of(first.revision()),
        "Why? Bearer secret-value", updates::add);
    assertThat(sent.getLast().thread()).contains(new HarnessThread(independent, false));
    assertThat(sent.getLast().prompt()).contains("Why?", "[redacted]")
        .doesNotContain("secret-value", "What do you recommend?", "Independent recommendation",
            "Which map?", "First line");
    assertThat(second.turns()).hasSize(2).allSatisfy(item -> {
      assertThat(item.answer()).isEqualTo("Independent recommendation");
      assertThat(item.attempt().usage()).contains(USAGE);
      assertThat(item.attempt().thread()).contains(independent);
    });
    assertThatThrownBy(() -> ask(topic)).isInstanceOf(InvestigationConflict.class);
    assertThat(sent).hasSize(2).allSatisfy(item -> {
      assertThat(item.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
      assertThat(item.workspace()).isEqualTo(source);
    });
    assertThat(store.metadata(topic.ticket())).isEqualTo(before);
    assertThat(store.prompts().history(topic.ticket())).isEqualTo(history);
    assertThat(store.inputQuestions().list(topic.ticket(), topic.reference()).getLast().answer())
        .contains("Saved choice");
    assertThat(new InvestigationStore(source).list()).isEmpty();
    assertThat(source.resolve("game.js")).hasContent("movePlayer();");
    assertThat(admission.status().operations()).isEmpty();
  }

  @Test
  void describesAvailableActionsWithoutIncludingSavedAnswers() throws IOException {
    final List<AdviceTopic> topics = questions(Optional.of(original.toString()));
    for (final AdviceTopic topic : topics) {
      store.input().saveAnswer(topic.ticket(), store.metadata(topic.ticket()).version(),
          topic.reference(), new Answer(topic.question().orElseThrow(), "Private choice",
              "User", List.of()));
    }
    final AdviceTopic topic = topics.getFirst();
    final TicketMetadata before = store.metadata(topic.ticket());
    ask(topic);
    assertThat(sent.getFirst().prompt()).contains("Update answer", "queued to resume")
        .doesNotContain("Private choice", "Skip question");
    assertThat(store.metadata(topic.ticket())).isEqualTo(before);
    assertThat(store.input().current(topic.ticket()).orElseThrow().readyToResume()).isTrue();
  }

  @Test
  void isolatesQuestionsTicketsAndBoardsEvenWithTheSameOriginalSession() throws IOException {
    final List<AdviceTopic> topics = questions(Optional.of(original.toString()));
    final AdviceTopic topic = topics.getFirst();
    final Conversation first = ask(topic);
    assertThat(advice.history(board.toBuilder().id("other").build(), topic)).isEmpty();
    final AdviceTopic otherTicket = new AdviceTopic(create().id(), topic.reference(),
        topic.question());
    assertThat(advice.history(board, otherTicket)).isEmpty();
    assertThat(advice.history(board, topics.getLast())).isEmpty();
    final Conversation other = ask(topics.getLast());
    assertThat(other.lastAnswer().orElseThrow().thread())
        .isNotEqualTo(first.lastAnswer().orElseThrow().thread());
    assertThat(sent.getLast().prompt()).contains("Which player?").doesNotContain("Which map?");
    assertThat(sent.getLast().thread()).contains(new HarnessThread(original, true));
  }

  @Test
  void usesBoardDesignForLegacyAndMalformedSessions() throws IOException {
    ask(questions(Optional.empty()).getFirst());
    ask(questions(Optional.of("invalid")).getFirst());
    assertThat(sent).hasSize(2).allSatisfy(request -> {
      assertThat(request.choice()).isEqualTo(ENGINE);
      assertThat(request.thread()).isEmpty();
      assertThat(request.prompt()).contains("Which map?", "Ticket title", "First line")
          .doesNotContain("Private worker");
    });
  }

  @Test
  void onlyAnExplicitPreSubmissionForkRejectionAllowsOneFreshAttempt() throws IOException {
    doReturn(new Run(CompletableFuture.failedFuture(new ForkUnavailableException())))
        .when(codex).start(any());
    final Conversation chat = ask(questions(Optional.of(original.toString())).getFirst());
    verify(codex).start(any());
    assertThat(chat.turns()).hasSize(1);
    assertThat(chat.lastAnswer().orElseThrow().number()).isEqualTo(2);
    assertThat(sent).hasSize(1);
    assertThat(sent.getFirst().choice()).isEqualTo(ENGINE);
    assertThat(sent.getFirst().thread()).isEmpty();
    assertThat(sent.getFirst().prompt()).contains("Which map?", BASE);
  }

  @Test
  void stopsAnInterruptedRunAndDoesNotReplayItOnRead() throws IOException {
    final AdviceTopic topic = questions(Optional.of(original.toString())).getFirst();
    final TicketMetadata before = store.metadata(topic.ticket());
    final CompletableFuture<HarnessResult> pending = new CompletableFuture<>();
    doAnswer(call -> {
      assertThatThrownBy(() -> ask(topic)).isInstanceOf(InvestigationConflict.class);
      Thread.currentThread().interrupt();
      return new Run(pending);
    }).when(codex).start(any());
    try {
      assertThatThrownBy(() -> ask(topic)).isInstanceOf(AgentException.class);
    } finally {
      Thread.interrupted();
    }
    assertThat(pending.isCancelled()).isTrue();
    assertThat(advice.history(board, topic).orElseThrow().latest().orElseThrow().attempt().status())
        .isEqualTo(Status.STOPPED);
    assertThat(store.metadata(topic.ticket())).isEqualTo(before);
    assertThat(store.inputQuestions().list(topic.ticket(), topic.reference())).allSatisfy(item ->
        assertThat(item.answer()).isEmpty());
    assertThat(store.currentRetry(topic.ticket())).isEmpty();
    assertThat(source.resolve("game.js")).hasContent("movePlayer();");
    verify(codex).start(any());
    assertThat(sent).isEmpty();
  }

  @Test
  void failedFollowUpCannotAuthorizeResumingAnUncertainTurn() throws IOException {
    final AdviceTopic topic = questions(Optional.of(original.toString())).getFirst();
    final Conversation first = ask(topic);
    doReturn(new Run(CompletableFuture.failedFuture(new AgentException("lost connection"))))
        .when(codex).start(any());
    assertThatThrownBy(() -> advice.ask(board, topic, Optional.of(first.revision()), "More?",
        updates::add)).isInstanceOf(AgentException.class);
    final Conversation failed = advice.history(board, topic).orElseThrow();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(sent).hasSize(1);
    final Conversation fresh = advice.ask(board, topic, Optional.of(failed.revision()),
        "New question", updates::add);
    assertThat(sent).hasSize(2);
    assertThat(sent.getLast().choice()).isEqualTo(ENGINE);
    assertThat(sent.getLast().thread()).isEmpty();
    assertThat(sent.getLast().prompt()).contains("Which map?", "New question")
        .doesNotContain("More?");
    assertThat(fresh.turns()).hasSize(3);
    verify(codex, times(2)).start(any());
  }

  @Test
  void neverResendsUnknownAttemptsOrResumesAnUnvalidatedThread() throws IOException {
    final AdviceTopic topic = questions(Optional.of(original.toString())).getFirst();
    final AdviceStore chats = new AdviceStore(store.checkout(), board.id(), topic);
    chats.begin(Optional.empty(), "Interrupted by shutdown");
    final Conversation interrupted = advice.history(board, topic).orElseThrow();
    assertThat(interrupted.latest().orElseThrow().attempt().status()).isEqualTo(Status.STOPPED);
    assertThat(sent).isEmpty();
    doReturn(new Run(CompletableFuture.failedFuture(new AgentException("disconnected"))),
        result("{}", UUID.randomUUID()), result(ANSWER, original)).when(codex).start(any());
    for (final Class<?> error : List.of(AgentException.class, InvalidPromptReplyException.class,
        AgentException.class)) {
      final String revision = advice.history(board, topic).orElseThrow().revision();
      assertThatThrownBy(() -> advice.ask(board, topic, Optional.of(revision), "New question",
          updates::add)).isInstanceOf(error);
      final Conversation failed = advice.history(board, topic).orElseThrow();
      assertThat(failed.lastAnswer()).isEmpty();
      assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    }
    verify(codex, times(3)).start(any());
    assertThat(sent).isEmpty();
  }
}
