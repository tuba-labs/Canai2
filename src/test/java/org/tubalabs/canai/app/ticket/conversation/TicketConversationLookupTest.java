package org.tubalabs.canai.app.ticket.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.ticket.conversation.TicketConversationLookup.Origin;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;
import org.tubalabs.canai.tools.RepositoryYaml;

class TicketConversationLookupTest extends TicketRepositoryFixture {
  private static final EngineChoice CODEX = new EngineChoice("codex", null, null);
  private final BoardBaseDbo board = new BoardBaseDbo("one", "One", "repo", null);
  private final FileSystem files = InMemoryBoards.boardFiles();
  private TicketSessionStore sessions;
  private TicketConversationLookup lookup;
  private TicketId ticket;

  @Override
  @BeforeEach
  protected void open() throws IOException {
    checkout = Files.createDirectory(files.getPath("/board"));
    super.open();
    final BoardTicketManager boards = mock(BoardTicketManager.class);
    // Even an identical copy of the history on another board has no local conversation there.
    when(boards.forBoard(any())).thenReturn(store);
    sessions = new TicketSessionStore(InMemoryBoards.runtime(files),
        RepositoryYaml.builder().build());
    final BoardPromptManager prompts = mock(BoardPromptManager.class);
    final ResponseContract design = new PromptContracts().forRequest(ReplyKind.DESIGN,
        List.of(), List.of());
    when(prompts.validateSaved(any(TicketPromptRequestDbo.class), any()))
        .thenAnswer(call -> design.validate(call.getArgument(1)));
    lookup = new TicketConversationLookup(boards, sessions, prompts);
    ticket = create().id();
  }

  @AfterEach
  void closeFiles() throws IOException {
    files.close();
  }

  @Test
  void requiresLocalOwnershipByBoardTicketAndExchange() throws IOException {
    final UUID thread = UUID.randomUUID();
    final TicketPromptRequestDbo request = failure(Optional.of(thread.toString()));
    final TicketBlocker blocker = new TicketBlocker(Kind.EXECUTION_ERROR, request.id());
    final HarnessResult result = new HarnessResult("failed", Optional.empty(), Optional.empty(),
        Optional.of(thread));
    assertThat(lookup.forBlocker(board, ticket, blocker).orElseThrow().threadId()).isEmpty();
    sessions.record(board.id(), request, result);
    assertThat(lookup.forBlocker(board, ticket, blocker).flatMap(Origin::threadId))
        .contains(thread);
    final BoardBaseDbo other = board.toBuilder().id("two").build();
    assertThat(lookup.forBlocker(other, ticket, blocker).orElseThrow().threadId()).isEmpty();
    assertThat(lookup.forBlocker(board, create().id(), blocker)).isEmpty();
    final TicketPromptRequestDbo unrelated = failure(Optional.of(thread.toString()));
    sessions.record(board.id(), unrelated, result);
    assertThat(lookup.forBlocker(board, ticket, new TicketBlocker(Kind.EXECUTION_ERROR,
        unrelated.id())).orElseThrow().threadId()).isEmpty();
    assertThat(lookup.forBlocker(board, ticket, blocker).flatMap(Origin::threadId))
        .contains(thread);
    final UUID different = UUID.randomUUID();
    final TicketPromptRequestDbo copied = failure(Optional.of(different.toString()));
    sessions.record(board.id(), copied.toBuilder().ticketId(create().id()).build(),
        new HarnessResult("failed", Optional.empty(), Optional.empty(), Optional.of(different)));
    assertThat(lookup.forBlocker(board, ticket, new TicketBlocker(Kind.EXECUTION_ERROR,
        copied.id())).orElseThrow().threadId()).isEmpty();
  }

  @Test
  void rejectsAmbiguousIdentifiersAndConflictingHarnessTelemetry() throws IOException {
    final UUID thread = UUID.fromString("00000001-0002-0003-0004-000000000005");
    final TicketPromptRequestDbo request = failure(Optional.of("1-2-3-4-5"));
    final HarnessResult result = new HarnessResult("failed", Optional.empty(), Optional.empty(),
        Optional.of(thread));
    sessions.record(board.id(), request, result);
    final TicketBlocker blocker = new TicketBlocker(Kind.EXECUTION_ERROR, request.id());
    final Path path = active(ticket).resolve("prompts").resolve(request.id().toString())
        .resolve("response.yml");
    final String original = at(path).read();
    for (final String invalid : List.of("1-2-3-4-5", "not-a-uuid", "../session")) {
      at(path).write(original.replace("1-2-3-4-5", invalid));
      assertThat(lookup.forBlocker(board, ticket, blocker).orElseThrow().threadId()).isEmpty();
    }
    at(path).write(original.replace("1-2-3-4-5", thread.toString())
        + "usedEngine:\n  harness: other\n");
    assertThat(lookup.forBlocker(board, ticket, blocker).orElseThrow().threadId()).isEmpty();
    final TicketPromptRequestDbo missing = failure(Optional.empty());
    assertThat(lookup.forBlocker(board, ticket, new TicketBlocker(Kind.EXECUTION_ERROR,
        missing.id())).orElseThrow().threadId()).isEmpty();
  }

  @Test
  void requiresACompletedExchangeForTheSameTicketAndStepBeforeWriting() throws IOException {
    final TicketDbo running = designing();
    final UUID missing = store.prompts().create(ticket, PromptType.DESIGN, CODEX, "Design",
        Optional.empty()).id();
    final UUID failed = failure(Optional.empty()).id();
    final UUID foreign = questions(create().id(), PromptType.DESIGN);
    final UUID wrongStep = questions(ticket, PromptType.IMPLEMENTATION);
    for (final UUID id : List.of(missing, failed, foreign, wrongStep)) {
      assertThatThrownBy(() -> store.input().request(ticket, running.version(), List.of("Why?"),
          Optional.of(id))).isInstanceOf(TicketOptimisticLockingException.class);
    }
    assertThat(store.input().history(ticket)).isEmpty();
    questions();
    final TicketInputDbo legacy = store.input().request(ticket, running.version(), "Why?");
    final UUID question = store.inputQuestions().list(ticket, legacy.id()).getFirst().id();
    assertThat(lookup.forQuestion(board, ticket, legacy.id(), question)).isEmpty();
  }

  @Test
  void rejectsChangedQuestionsAndInvalidSavedReplies() throws IOException {
    final TicketDbo running = designing();
    final UUID exchange = questions();
    final TicketInputDbo round = store.input().request(ticket, running.version(), List.of("Why?"),
        Optional.of(exchange));
    final UUID question = store.inputQuestions().list(ticket, round.id()).getFirst().id();
    final Path response = active(ticket).resolve("prompts").resolve(exchange.toString())
        .resolve("response.txt");
    at(response).write(at(response).read().replace("Why?", "Where?"));
    assertThat(lookup.forQuestion(board, ticket, round.id(), question)).isEmpty();
    at(response).write("not JSON");
    assertThat(lookup.forBlocker(board, ticket, new TicketBlocker(Kind.INTERVIEW, round.id())))
        .isEmpty();
  }

  @Test
  void rejectsRetargetedRoundEvenWithMatchingStepQuestionsAndTimestamps() throws IOException {
    final TicketDbo running = designing();
    final UUID first = questions();
    final UUID second = questions();
    final TicketInputDbo round = store.input().request(ticket, running.version(), List.of("Why?"),
        Optional.of(first));
    final UUID question = store.inputQuestions().list(ticket, round.id()).getFirst().id();
    final Origin origin = lookup.forQuestion(board, ticket, round.id(), question).orElseThrow();
    assertThat(origin.request().id()).isEqualTo(first);
    assertThat(origin.threadId()).isEmpty();
    final Path header = active(ticket).resolve("input").resolve(round.id().toString())
        .resolve("metadata.yml");
    at(header).write(at(header).read()
        .replace(first.toString(), second.toString()));
    assertThat(lookup.forQuestion(board, ticket, round.id(), question)).isEmpty();
    assertThat(lookup.forBlocker(board, ticket, new TicketBlocker(Kind.EXECUTION_ERROR, second)))
        .isEmpty();
  }

  private TicketDbo designing() {
    return store.tickets().saveTicket(store.tickets().find(ticket).orElseThrow().toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
  }

  private UUID questions() {
    return questions(ticket, PromptType.DESIGN);
  }

  private UUID questions(TicketId owner, PromptType type) {
    final TicketPromptRequestDbo request = store.prompts().create(owner, type, CODEX, "Ask",
        Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(owner, request.id(), true, """
        {"outcome":"needs_input","questions":["Why?"],"progress":""}
        """, request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    return request.id();
  }

  private TicketPromptRequestDbo failure(Optional<String> session) {
    final TicketPromptRequestDbo request = store.prompts().create(ticket, PromptType.DESIGN,
        CODEX, "Design", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(ticket, request.id(), true,
        "failed", request.timestamp(), Optional.empty(), Optional.empty(), session));
    store.recordWorkFailure(new TicketWorkFailureDbo(ticket, request.id(), "Work failed"));
    return request;
  }
}
