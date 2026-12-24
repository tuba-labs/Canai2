package org.tubalabs.canai.demo;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.prompts.BoardPromptService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;

@RequiredArgsConstructor
final class UiDemoTickets {
  static final String CATEGORY = "Board";
  private static final String AUTHOR = "Demo";
  private static final String DESCRIPTION = """
      Reopen the board with the previously selected filter.

      - Restore the filter on reload.
      - Allow the user to clear the filter.
      """;
  private static final List<String> GOALS = List.of("Reload preserves the selected filter.",
      "Clearing the filter shows all tickets.");
  private final TicketGitRepoStorage store;

  Seeded seed(BoardPromptService prompts) throws IOException {
    final TicketDbo draft = store.register(draft("To do · Draft", DESCRIPTION, TicketPriority.LOW,
        false), List.of(CATEGORY), GOALS, List.of(notes("Filter reproduction notes.")), AUTHOR);
    store.addHumanComment(draft.id(), draft.version(), AUTHOR, "Reproduced on the demo board.",
        List.of(notes("Filter selected before reload.")));
    create("To do · High priority", TicketPriority.HIGH, false);
    create("Ready · Medium priority", TicketPriority.MEDIUM, true);
    create("Ready · Emergency", TicketPriority.EMERGENCY, true);

    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    park("Design · One question", steps.DESIGNING, List.of("Which filter should be restored?"));
    park("Implementation · Two questions", steps.IMPLEMENTING, List.of(
        "Should a cleared filter be remembered?", "Should the filter apply to other boards?"));
    park("Merge · Needs input", steps.MERGING, List.of("Which filter behavior should be kept?"));
    final TicketInputDbo answered = park("Interview · Answer saved", steps.IMPLEMENTING,
        List.of("Does the filter belong to this board?"));
    store.input().answer(answered.ticketId(), answered.ticketVersion(), answered.id(),
        "Yes, keep it with this board.");
    followUp(steps.DESIGNING);
    typedQuestions(steps.DESIGNING);
    final TicketId invalid = invalidReply(prompts, PromptType.DESIGN, steps.DESIGNING,
        "Design · Invalid AI reply", """
        {"outcome":"designed","designDocument":["Unexpected array","Expected a string"]}
        """);
    final TicketId invalidMerge = invalidReply(prompts, PromptType.MERGE, steps.MERGING,
        "Merge · Invalid AI reply", """
        {"outcome":"merged","summary":"Merged the filter change.","commits":"Expected an array"}
        """);
    executionError(steps.IMPLEMENTING);

    knowledgeReview();
    final TicketDbo awaiting = manualTest("Ready for RC · Awaiting results",
        UiDemoMemories.IMPLEMENTATION, true);
    final TicketDbo tested = manualTest("Ready for RC · Result recorded");
    final List<TicketTestableGoalDbo> testedGoals = store.goals().list(tested.id(), false);
    final TicketTestableGoalDbo failedGoal = testedGoals.getFirst();
    recordGoal(tested, failedGoal, TestResult.FAILED, "The saved filter was reset.");
    recordGoal(tested, testedGoals.getLast(), TestResult.PASSED, "Clear restored all tickets.");

    final TicketDbo passed = manualTest("Done · Archived ticket");
    for (final TicketTestableGoalDbo goal : store.goals().list(passed.id(), false)) {
      recordGoal(passed, goal, TestResult.PASSED, "Verified in manual testing.");
    }
    store.tickets().saveTicket(passed.toBuilder().status(TicketStatus.DONE).build());
    final UUID exchange = store.prompts().history(awaiting.id()).getLast().request().id();
    return new Seeded(passed.id(), invalid, invalidMerge, awaiting.id(),
        store.promptResponses().find(awaiting.id(), exchange).orElseThrow().message());
  }

  private void typedQuestions(TicketSubState step) {
    final TicketDbo ticket = startStep(create("Saved filter preferences", TicketPriority.MEDIUM,
        false), step);
    store.input().requestQuestions(ticket.id(), ticket.version(), List.of(
        new InputQuestion("Which tickets should appear first?", InputQuestion.Type.CHOICE,
            List.of("All tickets", "Assigned to me", "Recently updated")),
        new InputQuestion("How many recent filters should we keep?", InputQuestion.Type.INTEGER,
            List.of("3", "5", "10")),
        new InputQuestion("What should we call the default view?", InputQuestion.Type.TEXT,
            List.of("My filters", "Saved views")),
        new InputQuestion("Remember the last filter?", InputQuestion.Type.BOOLEAN, List.of()),
        new InputQuestion("Which highlight color?", InputQuestion.Type.RGB, List.of()),
        new InputQuestion("When should old filters expire?", InputQuestion.Type.DATE, List.of())),
        Optional.empty(), Optional.empty(), Optional.empty());
  }

  private void followUp(TicketSubState step) {
    final TicketInputDbo first = park("Interview · Follow-up question", step,
        List.of("Which filters should be saved?"));
    final TicketId ticket = first.ticketId();
    // Keep the engine from claiming the answered round while we seed its follow-up.
    store.readConsistently(ticket, () -> {
      final TicketInputDbo answered = store.input().answer(ticket, first.ticketVersion(),
          first.id(), "Save the priority and category filters.");
      final TicketInputDbo resumed = store.input().resume(ticket, answered.ticketVersion(),
          answered.id());
      return store.input().request(ticket, resumed.ticketVersion(),
          "Should the text search be saved as well?");
    });
  }

  private TicketId invalidReply(BoardPromptService prompts, PromptType type, TicketSubState step,
      String title, String reply) throws IOException {
    final TicketDbo draft = store.tickets().createTicket(draft(title,
        "Restore the selected filter when the board reloads.", TicketPriority.HIGH, false));
    final TicketDbo ticket = startStep(draft, step);
    final RenderedPrompt prompt = prompts.render(type, new PromptInput.Saved(ticket.id()));
    final TicketPromptRequestDbo request = store.prompts().create(ticket.id(), prompt.type(),
        ticket.suggestedDesignEngine(), prompt.text(), Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(ticket.id(), request.id(), true,
        reply, request.timestamp(), Optional.of(UiDemoHarness.ENGINE), Optional.empty(),
        Optional.empty()));
    try {
      prompt.validateReply(reply);
    } catch (final InvalidPromptReplyException e) {
      store.prompts().recordInvalidReply(new TicketInvalidReplyDbo(ticket.id(), request.id(),
          ticket.version(), e.getMessage()));
      return ticket.id();
    }
    throw new IllegalStateException("The invalid demo reply passed validation.");
  }

  private TicketInputDbo park(String title, TicketSubState step, List<String> questions) {
    final TicketDbo ticket = startStep(create(title, TicketPriority.MEDIUM, false), step);
    return store.input().request(ticket.id(), ticket.version(), questions);
  }

  private void executionError(TicketSubState step) {
    final TicketDbo ticket = startStep(
        create("Implementation · Execution error", TicketPriority.HIGH, false), step);
    final TicketPromptRequestDbo request = store.prompts().create(ticket.id(),
        PromptType.IMPLEMENTATION, ticket.suggestedImplementationEngine(),
        "Implement the saved board filter.", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(ticket.id(), request.id(), false,
        "The demo harness stopped before it could reply.", request.timestamp(), Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.of(
            new RunTiming(18500, 0, 3000, OptionalLong.empty(), OptionalLong.empty()))));
  }

  private TicketDbo startStep(TicketDbo draft, TicketSubState step) {
    final TicketDbo running = draft.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(step)).build();
    return store.tickets().saveTicket(running);
  }

  private void knowledgeReview() {
    final TicketDbo ticket = startStep(store.tickets().createTicket(draft("Review filter rules",
        "Check existing filter behaviour without changing the repository.",
        TicketPriority.MEDIUM, false)), TicketStatus.RUNNING.substate().IMPLEMENTING);
    final TicketId id = ticket.id();
    report(id, PromptType.IMPLEMENTATION, """
        {"outcome":"no_changes","summary":"Checked the existing filter rules. No changes needed.",
         "proposedProductKnowledge":[],"lessons":[]}
        """, new RunTiming(10000, 0, 0, OptionalLong.empty(), OptionalLong.empty()));
    final ImplementationRevision revision = new ImplementationRevision(
        store.prompts().history(id).getLast().request().id(), "a".repeat(40));
    final TicketMergeDbo result = new TicketMergeDbo(id, TicketMergeDbo.key(id),
        revision.source(), Optional.empty(), Optional.empty()).toBuilder().reviewOnly(true)
        .publicationIteration(Optional.of(1)).implementation(Optional.of(revision)).build();
    store.beginManualTest(store.beginIntegration(ticket, result));
  }

  private TicketDbo manualTest(String title) {
    return manualTest(title, """
        {"source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "testingCommit":"cccccccccccccccccccccccccccccccccccccccc",
         "outcome":"implemented","summary":"Saved filter preferences. All six tests passed.",
         "report":{"excitement":"AVERAGE",
           "paragraphs":["Board filters are saved.","Return to view them."],"images":[]},
         "proposedProductKnowledge":[],"lessons":[]}
        """, false);
  }

  private TicketDbo manualTest(String title, String implementation, boolean aiTests) {
    final TicketDraft sample = draft(title, DESCRIPTION, TicketPriority.MEDIUM, false)
        .toBuilder().aiTests(aiTests).build();
    final TicketDbo draft = store.register(sample, List.of(CATEGORY), GOALS, List.of(), AUTHOR);
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    final TicketDbo designing = startStep(draft, steps.DESIGNING);
    store.design().saveDesign(draft.id(), "Save the selected filter in board preferences.");
    final TicketDbo implementing = startStep(designing, steps.IMPLEMENTING);
    final List<TicketTestableGoalDbo> goals = store.goals().list(draft.id(), false);
    final String reply = aiTests
        ? implementation.formatted(goals.getFirst().id(), goals.getLast().id()) : implementation;
    report(implementing.id(), PromptType.IMPLEMENTATION, reply,
        new RunTiming(180000, 54000, 18000, OptionalLong.of(103000), OptionalLong.of(81000)));
    final TicketDbo next = implementing.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build();
    return aiTests ? withEvidence(next, goals) : store.tickets().saveTicket(next);
  }

  private TicketDbo withEvidence(TicketDbo ticket, List<TicketTestableGoalDbo> goals) {
    final TicketId id = ticket.id();
    final ImplementationRevision revision = new ImplementationRevision(
        store.prompts().history(id).getLast().request().id(), "c".repeat(40));
    final TicketMergeDbo merge = new TicketMergeDbo(id, TicketMergeDbo.key(id), revision.source(),
        Optional.empty(), Optional.empty()).toBuilder()
        .implementation(Optional.of(revision)).build();
    final AiTestDbo passed = new AiTestDbo(id, UUID.randomUUID(), goals.getFirst().id(),
        goals.getFirst().text(), revision, ticket.created(), AiTestDbo.Verdict.PASSED,
        "Reloaded the board and confirmed the priority filter stayed selected.", Optional.empty());
    final AiTestDbo unable = new AiTestDbo(id, UUID.randomUUID(), goals.getLast().id(),
        goals.getLast().text(), revision, ticket.created(), AiTestDbo.Verdict.UNABLE_TO_TEST,
        "The sample board had no hidden tickets. Clear a filter that hides at least one ticket.",
        Optional.empty());
    return store.beginIntegration(ticket, merge, List.of(), List.of(passed, unable));
  }

  private void report(TicketId id, PromptType type, String reply, RunTiming timing) {
    final TicketPromptRequestDbo request = store.prompts().create(id, type, UiDemoHarness.ENGINE,
        "Restore the board filter.", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, reply,
        request.timestamp(), Optional.of(UiDemoHarness.ENGINE), Optional.empty(), Optional.empty(),
        Optional.of(timing)));
  }

  private void recordGoal(TicketDbo ticket, TicketTestableGoalDbo goal, TestResult result,
      String comment) {
    store.testResponses().record(ticket.id(), goal.id(), ticket.responseVersion(),
        AUTHOR, result, comment);
  }

  private TicketDbo create(String title, TicketPriority priority, boolean ready) {
    return store.tickets().createTicket(draft(title, DESCRIPTION, priority, ready));
  }

  private static TicketDraft draft(String title, String description, TicketPriority priority,
      boolean ready) {
    return new TicketDraft(title, description, priority, ready,
        UiDemoHarness.ENGINE, UiDemoHarness.ENGINE, "board_filter");
  }

  private static TicketAttachmentUpload notes(String text) {
    return new TicketAttachmentUpload("notes.txt", "text/plain",
        () -> new ByteArrayInputStream((text + "\n").getBytes(UTF_8)));
  }

  record Seeded(TicketId archived, TicketId invalidReply, TicketId invalidMerge, TicketId manual,
                String implementation) {
  }
}
