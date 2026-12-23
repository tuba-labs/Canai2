package org.tubalabs.canai.demo;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InterviewStep;
import org.tubalabs.canai.board.investigation.InvestigationMessage;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.InputQuestion.Type;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.HarnessResult;

final class DashboardInterviews {
  private DashboardInterviews() {
  }

  static Instant investigation(InvestigationStore store) throws IOException {
    final UUID id = store.create("Filter settings").id();
    final TurnDbo chat = store.begin(store.read(id), Kind.CHAT, "Filter", List.of(),
        Optional.empty());
    complete(store, chat, "{\"answer\":\"Which filter?\"}");
    final TurnDbo request = store.begin(store.read(id), new InvestigationMessage(Kind.CHAT,
        "Draft", List.of(), Optional.empty(), Optional.empty(), Optional.of(InterviewStep.SINGLE)));
    complete(store, request, """
        {"answer":"Choose defaults","questions":[
          {"question":"Name?","type":"TEXT","recommendation":"All"},
          {"question":"Save?","type":"BOOLEAN","recommendation":"Yes"},
          {"question":"Size?","type":"INTEGER","recommendation":"5"},
          {"question":"Color?","type":"TEXT"},
          {"question":"Sort?","type":"BOOLEAN","recommendation":"Yes"}]}
        """);
    final Conversation round = store.read(id);
    final TurnDbo reply = store.begin(round, round.interview().orElseThrow().reply(
        List.of("All", "Yes", "5", InputQuestion.NO_ANSWER, "Other"),
        List.of("", "", "", "", "Use the last setting"), List.of(), List.of(), Optional.empty()));
    store.exchanges().finish(reply, Status.FAILED, Optional.empty(), Optional.of("Retry"));
    complete(store, store.retry(store.read(id)), "{\"answer\":\"Ready\",\"questions\":[]}");
    return reply.created();
  }

  private static void complete(InvestigationStore store, TurnDbo turn, String response)
      throws IOException {
    store.exchanges().record(turn, new HarnessResult(response, Optional.empty(), Optional.empty()));
    store.exchanges().finish(turn, Status.COMPLETED, Optional.empty(), Optional.empty());
  }

  static Instant needsInput(TicketGitRepoStorage store) {
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Filters", "Save filters",
        TicketPriority.MEDIUM, false, UiDemoHarness.ENGINE, UiDemoHarness.ENGINE, "filters"));
    final TicketDbo ticket = store.tickets().saveTicket(draft.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().requestQuestions(ticket.id(), ticket.version(),
        List.of(new InputQuestion("Name?", Type.TEXT, List.of(), "All"),
            new InputQuestion("Save?", Type.BOOLEAN, List.of(), "Yes"),
            new InputQuestion("Sort?", Type.BOOLEAN, List.of()),
            new InputQuestion("Size?", Type.TEXT, List.of("Large")),
            new InputQuestion("Color?", Type.TEXT, List.of(), " ")),
        Optional.empty(), Optional.empty(), Optional.empty());
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket.id(), round.id());
    final List<String> answers = List.of("All", InputQuestion.SKIPPED, "Yes", "Large", "Green");
    return store.readConsistently(ticket.id(), () -> {
      for (final TicketInputQuestionDbo item : items) {
        store.input().saveAnswer(ticket.id(), ticket.version(), round.id(),
            new Answer(item.id(), answers.get(item.position() - 1), "Demo", List.of()));
      }
      store.input().saveAnswer(ticket.id(), ticket.version(), round.id(),
          new Answer(items.getFirst().id(), "Recent", "Demo", List.of()));
      final TicketInputDbo resumed = store.input()
          .resume(ticket.id(), ticket.version(), round.id());
      store.input().requestQuestions(ticket.id(), ticket.version(),
          List.of(new InputQuestion("Again?", Type.BOOLEAN, List.of(), "Yes")),
          Optional.empty(), Optional.empty(), Optional.empty());
      return resumed.resumedAt().orElseThrow().toInstant();
    });
  }
}
