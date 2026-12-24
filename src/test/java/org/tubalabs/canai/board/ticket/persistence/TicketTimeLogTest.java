package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.AgentAttempt;
import org.tubalabs.canai.board.ticket.history.AgentWork;
import org.tubalabs.canai.board.ticket.history.TicketActivityDbo;
import org.tubalabs.canai.board.ticket.history.TicketElapsed;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval.Source;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.IdGenerator;
import org.tubalabs.canai.tools.ManualClock;

class TicketTimeLogTest extends TicketRepositoryFixture {
  private final ManualClock clock = new ManualClock(CLOCK.instant());

  @Override
  @BeforeEach
  protected void open() throws IOException {
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), clock, () -> DEFAULTS);
  }

  @Test
  void accountsForQueueAndWorkerTimeAcrossInputAndManualTesting() throws IOException {
    final TicketDbo draft = create();
    final TicketId id = draft.id();
    assertThat(store.timeLog().history(id)).isEmpty();
    at(10);
    final TicketDbo ready = store.tickets().saveTicket(draft.toBuilder().ready(true).build());
    at(20);
    assertThat(measure(id).workerMs()).isEqualTo(10000);
    final TicketDbo working = store.tickets().saveTicket(ready.toBuilder().ready(false)
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    at(40);
    final TicketInputDbo round = store.input().request(id, working.version(), "Which region?");
    at(100);
    assertThat(measure(id).totalMs()).isEqualTo(30000);
    final TicketInputDbo answered = store.input().answer(id, round.ticketVersion(),
        round.id(), "North");
    at(104);
    store.input().saveAnswer(id, answered.ticketVersion(), round.id(),
        new Answer(store.inputQuestions().list(id, round.id()).getFirst().id(),
            "South", "Reviewer", List.of()));
    at(105);
    store.input().resume(id, answered.ticketVersion(), round.id());
    at(120);
    final TicketDbo merging = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().ready(true)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    at(140);
    store.timeLog().record(merging, Phase.WORKING);
    at(150);
    store.tickets().saveTicket(merging.toBuilder().ready(false)
        .status(TicketStatus.TEST).ticketSubState(Optional.empty()).build());
    at(900);
    open();
    final TicketElapsed counted = measure(id);
    assertThat(counted.workerMs()).isEqualTo(35000);
    assertThat(counted.mergeMs()).isZero();
    assertThat(counted.workflowMs()).isEqualTo(45000);
    assertThat(counted.totalMs()).isEqualTo(80000);
    assertThat(store.timeLog().history(id)).extracting(TicketTimeDbo::phase)
        .containsExactly(Phase.READY, Phase.WORKING, Phase.NEEDS_INPUT, Phase.QUEUED,
            Phase.WORKING, Phase.QUEUED, Phase.WORKING, Phase.MANUAL_TEST);
  }

  @Test
  void pausesForAFailedAttemptAndQueuesAgainOnlyOnRetry() throws IOException {
    final TicketDbo ready = store.tickets().createTicket(new TicketDraft("Ready", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE));
    final TicketId id = ready.id();
    at(3);
    final TicketDbo working = store.tickets().saveTicket(ready.toBuilder().ready(false)
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    at(4);
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ENGINE, "prompt", Optional.empty());
    at(10);
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), false,
        "Interrupted", store.timeLog().now(), Optional.empty(), Optional.empty(),
        Optional.empty()));
    at(100);
    assertThat(measure(id).totalMs()).isEqualTo(10000);
    store.retryExecution(id, working.version(), request.id());
    at(104);
    open();
    assertThat(measure(id).workerMs()).isEqualTo(7000);
    assertThat(measure(id).totalMs()).isEqualTo(14000);
  }

  @Test
  void excludesUnreadyGapsAndSeparatesResourceWaitsInLiveAndSavedRuns() throws IOException {
    final TicketDbo ready = store.tickets().createTicket(new TicketDraft("Ready", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE));
    final TicketId id = ready.id();
    at(5);
    final TicketDbo paused = store.tickets().saveTicket(ready.toBuilder().ready(false).build());
    at(65);
    final TicketDbo queued = store.tickets().saveTicket(paused.toBuilder().ready(true).build());
    at(70);
    store.tickets().saveTicket(queued.toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    at(72);
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ENGINE, "prompt", Optional.empty());
    at(92);
    final RunTiming run = new RunTiming(20000, 4000, 1000, OptionalLong.of(8000),
        OptionalLong.empty(), OptionalLong.of(6000));
    final TicketElapsed live = TicketElapsed.measure(store.timeLog().history(id),
        store.timeLog().now(), store.prompts().history(id), key -> Optional.of(run)).orElseThrow();
    assertThat(live.workerMs()).isEqualTo(10000);
    assertThat(live.resourceMs()).isEqualTo(6000);
    assertThat(live.periods().getLast().resourceMs()).isEqualTo(6000);
    assertThat(live.agentMs()).isEqualTo(14000);
    assertThat(live.workflowMs()).isEqualTo(2000);
    assertThat(live.totalMs()).isEqualTo(32000);
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "reply", store.timeLog().now(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.of(run)));
    open();
    assertThat(measure(id)).isEqualTo(live);
  }

  @Test
  void preservesExchangeAndIterationAcrossReloadAndResumesAtTheSameClockInstant()
      throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final TicketGitRepoStorage pinned = store.display();
    final TicketPromptRequestDbo first = record(id, PromptType.IMPLEMENTATION);
    final TicketPromptRequestDbo resumed = record(id, PromptType.IMPLEMENTATION_RESUME);
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TEST).build());
    final TicketPromptRequestDbo rework = record(id, PromptType.IMPLEMENTATION_RESUME);
    assertThat(pinned.activities().list(id)).isEmpty();
    final List<TicketActivityDbo> saved = store.display().activities().list(id);
    assertThat(saved).hasSize(9).allMatch(row -> row.stage() == WorkStage.IMPLEMENTATION);
    assertThat(saved).filteredOn(row -> row.iteration() == 1).extracting(TicketActivityDbo::exchange)
        .containsOnly(first.id(), resumed.id());
    assertThat(saved).filteredOn(row -> row.iteration() == 2).extracting(TicketActivityDbo::exchange)
        .containsOnly(rework.id());
    at(10);
    open();
    assertThat(store.activities().list(id)).containsExactlyInAnyOrderElementsOf(saved);
    final WorkflowHistory workflow = new WorkflowHistory(1, store.history().transitions(id));
    final List<AgentWork> work = AgentAttempt.collect(store.prompts().history(id),
        store.activities().list(id), workflow, exchange -> Optional.empty()).stream()
        .map(AgentWork::from).toList();
    assertThat(work).hasSize(3).allSatisfy(run -> {
      assertThat(run.totalMs()).isEqualTo(100);
      assertThat(run.durations()).containsEntry(AgentActivity.CODING, 80L);
    });
  }

  private TicketPromptRequestDbo record(TicketId id, PromptType type) {
    final TicketPromptRequestDbo request = store.prompts().create(id, type, ENGINE, "Prompt",
        Optional.empty());
    final TicketPromptResponseDbo response = new TicketPromptResponseDbo(id, request.id(), true,
        "Reply", request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.of(new RunTiming(100, 20, 0, OptionalLong.empty(), OptionalLong.empty())));
    final List<ActivityInterval> intervals = List.of(
        new ActivityInterval(0, 30, AgentActivity.CODING, Source.REPORTED),
        new ActivityInterval(30, 50, AgentActivity.RUNNING_TESTS, Source.MEASURED),
        new ActivityInterval(50, 100, AgentActivity.CODING, Source.REPORTED));
    assertThatThrownBy(() -> store.promptResponses().record(response, Optional.empty(),
        intervals.reversed())).isInstanceOf(IllegalArgumentException.class);
    assertThat(store.promptResponses().find(id, request.id())).isEmpty();
    store.promptResponses().record(response, Optional.empty(), intervals);
    assertThatThrownBy(() -> store.promptResponses().record(response, Optional.empty(), intervals))
        .isInstanceOf(IllegalStateException.class);
    return request;
  }

  private TicketElapsed measure(TicketId id) {
    return TicketElapsed.measure(store.timeLog().history(id), store.timeLog().now(),
        store.prompts().history(id), key -> Optional.empty()).orElseThrow();
  }

  private void at(int second) {
    clock.advance(Duration.between(clock.instant(), CLOCK.instant().plusSeconds(second)));
  }
}
