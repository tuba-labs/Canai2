package org.tubalabs.canai.app.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.notification.delivery.RecordingProvider.Call;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class OperationalDeliveryTest extends TicketRepositoryFixture {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team board", "local", null);
  private static final String BASE = "https://host.example/canai/";
  private final BoardHookSettings hooks = mock(BoardHookSettings.class);
  private final RecordingProvider provider = new RecordingProvider();
  @TempDir
  Path root;
  private NotificationSettings settings;
  private OperationalAlerts alerts;
  private ManualDispatch schedule;
  private FileSystem boardFiles;

  // Only ticket setup moves to memory. Restart checks reload delivery receipts from disk.
  @RegisterExtension
  final BeforeEachCallback alertCheckout = context -> {
    if (!context.getTags().contains("native-filesystem")) {
      boardFiles = InMemoryBoards.boardFiles();
      checkout = Files.createDirectory(boardFiles.getPath("/board"));
    }
  };

  @AfterEach
  void closeBoard() throws IOException {
    if (boardFiles != null) {
      boardFiles.close();
    }
  }

  @BeforeEach
  void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    settings = NotificationFixture.settings(runtime, yaml, provider);
    final DeliveryRepository records = new DeliveryRepository(runtime, yaml);
    final NotificationProblems problems = new NotificationProblems(records, settings);
    alerts = new OperationalAlerts(settings,
        new NotificationQueue(settings, records, ignored -> {}),
        problems);
    final NotificationDelivery delivery = new NotificationDelivery(settings, records,
        (url, revision) -> false, new DeliveryAttempt(records, hooks));
    schedule = new ManualDispatch(records, delivery, problems);
    store.onWorkflowChange(change -> alerts.ticket(BOARD, store, change));
  }

  private void subscribe(String name, Subscriptions subscriptions) throws IOException {
    settings.save("", new Destination(UUID.randomUUID(), name, provider.id(), true, subscriptions,
        BASE), Optional.empty(), new Access("private route", "private token"), false);
  }

  private TicketDbo running() {
    return store.tickets().saveTicket(create().toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
  }

  private List<Notification> sent() throws IOException {
    schedule.dispatch(0);
    assertThat(provider.sent).allSatisfy(call -> {
      assertThat(call.parent()).isEmpty();
      assertThat(call.message().article()).isEmpty();
      assertThat(call.message().screenshot()).isEmpty();
      assertThat(call.message().title()).contains(BOARD.name());
      assertThat(call.message().toString()).doesNotContain("private", "Ticket title");
    });
    return provider.sent.stream().map(Call::message).toList();
  }

  @Test
  void commandLaunchesRespectIndividualSubscriptionsAndCurrentSharing() throws IOException {
    final TicketId ticket = create().id();
    final URI url = URI.create("https://example.org/test");
    when(hooks.testUrl(BOARD.id())).thenReturn(Optional.of(url));
    final Set<Event> starts = EnumSet.range(Event.BEGIN_DESIGN, Event.DEPLOYMENT_STARTED);
    subscribe("Team", Subscriptions.builder().starts(starts)
        .includeTestUrl(Set.of(Event.BEGIN_DESIGN, Event.DEPLOYMENT_STARTED)).build());
    subscribe("Deploy", Subscriptions.builder().starts(Set.of(Event.DEPLOYMENT_STARTED)).build());
    for (final TicketHook hook : TicketHook.values()) {
      alerts.hookStarted(BOARD, ticket, hook);
      assertThat(sent().getLast()).satisfies(message -> {
        assertThat(message.event().name()).isEqualTo(hook.name());
        assertThat(message.status()).contains(hook.getLabel());
        assertThat(message.canaiLink()).contains(BASE + "r/team/tickets/" + ticket);
        assertThat(message.testUrl()).isEqualTo(hook == TicketHook.BEGIN_DESIGN
            ? Optional.of(url) : Optional.empty());
      });
    }
    assertThat(sent()).hasSize(9);
    for (int launch = 0; launch < 3; launch++) {
      alerts.deploymentStarted(BOARD);
      final List<Notification> messages = sent();
      assertThat(messages.subList(messages.size() - 2, messages.size()))
          .allSatisfy(message -> assertThat(message.status())
              .isEqualTo("Deployment command started"))
          .extracting(Notification::testUrl).containsExactlyInAnyOrder(Optional.of(url),
              Optional.empty());
    }
    assertThat(sent()).hasSize(15);
    alerts.deploymentStarted(BOARD);
    when(hooks.testUrl(BOARD.id())).thenReturn(Optional.empty());
    assertThat(sent().subList(15, 17))
        .allSatisfy(message -> assertThat(message.testUrl()).isEmpty());
  }

  @Test
  @Tag("native-filesystem")
  void observesOnlyNewRoundsAcrossEditsReopeningAndRestart() throws IOException {
    final TicketDbo old = running();
    store.input().request(old.id(), old.version(), "private question");
    subscribe("Interviews", Subscriptions.builder().needsInput(true).build());
    subscribe("Failures", Subscriptions.builder().executionFailure(true).build());
    open();
    restart();
    store.blocker(old.id());
    final TicketDbo ticket = running();
    final TicketId id = ticket.id();
    assertThatThrownBy(() -> store.input().request(id, 99, "private"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(sent()).isEmpty();
    final TicketInputDbo round = store.input().request(id, ticket.version(), List.of("A?", "B?"));
    final UUID question = store.inputQuestions().list(id, round.id()).getFirst().id();
    for (final String text : List.of("private answer", "private edit")) {
      store.input().saveAnswer(id, ticket.version(), round.id(),
          new Answer(question, text, "user", List.of()));
      store.blocker(id);
    }
    restart();
    assertThat(sent()).singleElement().satisfies(message -> {
      assertThat(message.event()).isEqualTo(Event.NEEDS_INPUT);
      assertThat(message.excerpt()).isEqualTo(BASE + "r/team/tickets/" + id);
    });
    restart();
    alerts.ticket(BOARD, store, new TicketWorkflowChange.Interview(id, round.id()));
    assertThat(sent()).hasSize(1);
    final TicketInputDbo answered = store.input().answer(id, ticket.version(), round.id(),
        store.inputQuestions().list(id, round.id()).stream().collect(
            Collectors.toMap(q -> q.id(), q -> "private answer")));
    final TicketInputDbo resumed = store.input().resume(id, answered.ticketVersion(), round.id());
    store.input().request(id, resumed.ticketVersion(), "private follow-up");
    assertThat(sent()).extracting(Notification::event)
        .containsExactly(Event.NEEDS_INPUT, Event.NEEDS_INPUT);
  }

  @Test
  void lateFailureCannotAnnounceAnOlderInterviewOrTestingIteration() throws IOException {
    final TicketDbo interview = running();
    final TicketPromptRequestDbo first = prompt(interview, true);
    store.input().request(interview.id(), interview.version(), "private");
    final TicketDbo implementation = running();
    final TicketPromptRequestDbo second = prompt(implementation, true);
    testing(implementation);
    subscribe("Team", Subscriptions.builder().needsInput(true).manualTest(true)
        .executionFailure(true).build());
    for (final TicketPromptRequestDbo previous : List.of(first, second)) {
      store.recordWorkFailure(new TicketWorkFailureDbo(previous.ticketId(), previous.id(),
          "private late diagnostic"));
    }
    assertThat(sent()).isEmpty();
  }

  @Test
  void aRetryRetainsItsKeyAndDoesNotBlockTheNextAlert() throws IOException {
    subscribe("Team", Subscriptions.builder().needsInput(true).build());
    final TicketDbo one = running();
    store.input().request(one.id(), one.version(), "private");
    provider.results.add(Result.failure(NotificationProvider.Status.RETRY));
    assertThat(sent()).hasSize(1);
    restart();
    final TicketDbo two = running();
    store.input().request(two.id(), two.version(), "private");
    assertThat(sent()).hasSize(2);
    schedule.dispatch(5000);
    assertThat(provider.sent).extracting(Call::key).containsExactly(provider.sent.get(0).key(),
        provider.sent.get(1).key(), provider.sent.get(0).key());
    assertThat(provider.sent.get(1).key()).isNotEqualTo(provider.sent.get(0).key());
  }

  @Test
  void failuresUseTheExchangeWithoutAnnouncingInterviews() throws IOException {
    subscribe("Team", Subscriptions.builder().needsInput(true).executionFailure(true)
        .ticketClosed(true).build());
    prompt(running(), false);
    final TicketDbo agent = running();
    final TicketPromptRequestDbo request = prompt(agent, true);
    store.recordWorkFailure(new TicketWorkFailureDbo(agent.id(), request.id(), "private error"));
    final TicketDbo invalid = running();
    final UUID exchange = prompt(invalid, true).id();
    final TicketInvalidReplyDbo error = new TicketInvalidReplyDbo(invalid.id(), exchange,
        invalid.version(), "private validation error");
    store.prompts().recordInvalidReply(error);
    store.prompts().recordInvalidReply(error);
    store.archiveInvalidReply(invalid.id(), invalid.version(), exchange);
    assertThat(sent()).extracting(Notification::status).containsExactlyInAnyOrder(
        "Execution failed", "Execution failed", "Invalid AI reply",
        "Archived after an invalid reply");
    assertThat(sent()).extracting(Notification::event).doesNotContain(Event.NEEDS_INPUT);
  }

  private TicketPromptRequestDbo prompt(TicketDbo ticket, boolean success) {
    final TicketPromptRequestDbo request = store.prompts().create(ticket.id(), PromptType.DESIGN,
        ENGINE, "private prompt", Optional.empty());
    reply(request, success);
    return request;
  }

  private void reply(TicketPromptRequestDbo request, boolean success) {
    store.promptResponses().record(new TicketPromptResponseDbo(request.ticketId(), request.id(),
        success, "private response", request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()));
  }

  @Test
  void reportsCleanupOnceThenCancellationWithoutClaimingCompletion() throws IOException {
    subscribe("Team", Subscriptions.builder().executionFailure(true).ticketClosed(true).build());
    final TicketDbo ticket = running();
    final TicketId id = ticket.id();
    final UUID round = store.input().request(id, ticket.version(), "private question").id();
    store.cancellations().request(id, ticket.version(), round, "Reviewer");
    final TicketPromptRequestDbo first = claim(id);
    reply(first, false);
    store.cancellations().fail(first, TicketCancellationDbo.State.FAILED, "private log",
        Optional.empty());
    store.cancellations().retry(id, store.metadata(id).version(), first.id());
    final TicketPromptRequestDbo retry = claim(id);
    reply(retry, true);
    store.cancellations().complete(retry, new PromptReply.Cancellation("canceled",
        "private report", List.of(), "deleted", "absent"));
    assertThat(sent()).extracting(Notification::status)
        .containsExactlyInAnyOrder("Cleanup failed", "Ticket cancelled");
  }

  private TicketPromptRequestDbo claim(TicketId id) {
    return store.cancellations().claim(store.cancellations().current(id).orElseThrow(), ENGINE,
        new RenderedPrompt(PromptType.CANCEL, "private prompt", null)).orElseThrow();
  }

  @Test
  void publishesEachIterationAndClassifiesVerifiedClosures() throws IOException {
    subscribe("Testing", Subscriptions.builder().manualTest(true).build());
    subscribe("Closures", Subscriptions.builder().ticketClosed(true).build());
    final TicketDbo initial = testing(running());
    final TicketDbo correction = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketDbo second = store.beginManualTest(correction);
    alerts.ticket(BOARD, store,
        new TicketWorkflowChange.Transition(second.id(), second.version()));
    store.tickets().saveTicket(second.toBuilder().status(TicketStatus.DONE).build());
    final TicketDbo withdrawn = testing(running());
    final TicketDbo reverting = store.tickets().saveTicket(withdrawn.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().REVERTING)).build());
    store.merges().edit(withdrawn.id(), TicketMergeDbo.key(withdrawn.id()),
        row -> merge(withdrawn.id(), "b", "c"));
    store.tickets().saveTicket(reverting.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
    restart();
    assertThat(sent()).extracting(Notification::status).containsExactlyInAnyOrder(
        "Ready for RC · iteration 1", "Ready for RC · iteration 2",
        "Ready for RC · iteration 1", "Ticket completed",
        "Change withdrawn from testing");
  }

  private TicketDbo testing(TicketDbo ticket) {
    store.merges().create(ticket.id(), () -> merge(ticket.id(), "a", "b"));
    return store.beginManualTest(ticket);
  }

  private TicketMergeDbo merge(TicketId id, String source, String result) {
    final MergeRefs refs = new MergeRefs("work", source.repeat(40), "test", "d".repeat(40),
        Optional.empty());
    return new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(), Optional.of(refs),
        Optional.of(result.repeat(40)));
  }

  @Test
  @Tag("native-filesystem")
  void onlyCompletedChatTurnsNotifyEvenAfterRetryAndArchive() throws IOException {
    final InvestigationStore chats = new InvestigationStore(checkout);
    final UUID id = chats.create("private investigation").id();
    chats.exchanges().onAnswer(turn -> alerts.answer(BOARD, turn));
    finish(chats, id, Kind.CHAT, Status.COMPLETED);
    subscribe("Answers", Subscriptions.builder().investigationAnswer(true).build());
    finish(chats, id, Kind.CHAT, Status.FAILED);
    finish(chats, id, Kind.CHAT, Status.STOPPED);
    final TurnDbo retry = chats.retry(chats.read(id));
    complete(chats, retry, Status.COMPLETED);
    finish(chats, id, Kind.COMPACT, Status.COMPLETED);
    finish(chats, id, Kind.SINGLE, Status.COMPLETED);
    finish(chats, id, Kind.BREAKDOWN, Status.COMPLETED);
    chats.save(chats.read(id).header().toBuilder().archived(true).build());
    assertThat(chats.list().getFirst().answers()).hasSize(2);
    restart();
    alerts.answer(BOARD, retry);
    assertThat(sent()).singleElement().satisfies(message -> {
      assertThat(message.event()).isEqualTo(Event.INVESTIGATION_ANSWER);
      assertThat(message.excerpt()).isEqualTo(BASE + "r/team/investigations/" + id);
    });
  }

  private void finish(InvestigationStore chats, UUID id, Kind kind, Status status)
      throws IOException {
    final TurnDbo turn = chats.begin(chats.read(id), kind, kind == Kind.CHAT ? "private" : "",
        List.of(), Optional.empty());
    complete(chats, turn, status);
  }

  private void complete(InvestigationStore chats, TurnDbo turn, Status status) throws IOException {
    final String body = turn.kind() == Kind.CHAT ? "{\"answer\":\"private\"}" : "{\"tickets\":[]}";
    chats.exchanges().record(turn, new HarnessResult(body, Optional.empty(), Optional.empty()));
    chats.exchanges().finish(turn, status, Optional.of(UUID.randomUUID()), Optional.empty());
  }
}
