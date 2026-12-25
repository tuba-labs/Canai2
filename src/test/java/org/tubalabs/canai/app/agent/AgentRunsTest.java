package org.tubalabs.canai.app.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.agent.RunSnapshot.State;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.http.mcp.AgentBoardRoute;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.RepositoryFork;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.WhipReaction;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class AgentRunsTest {
  private final Harness harness = mock(Harness.class);
  private final HarnessRun running = mock(HarnessRun.class);
  private final CompletableFuture<HarnessResult> completion = new CompletableFuture<>();
  private final ResourceLeaseManager leases = ResourceLeaseManager.service();
  private final UUID id = UUID.randomUUID();
  private final EngineChoice choice = new EngineChoice("fixture", null, null);
  private final BoardBaseDbo board = new BoardBaseDbo("one", "One", "repo", null);
  private final CountDownLatch drained = new CountDownLatch(1);
  @TempDir
  Path root;
  private AgentRuns runs;
  private AgentService service;

  @BeforeEach
  void setup() throws IOException {
    when(harness.id()).thenReturn("fixture");
    when(harness.enabled()).thenReturn(true);
    when(harness.start(any())).thenReturn(running);
    when(running.completion()).thenReturn(completion);
    when(running.progress()).thenReturn(OptionalInt.of(48));
    runs = open();
    service = new AgentService(root, runs, new AgentResources(leases),
        mock(AgentBoardRoute.class), drained);
    service.bind("first", 1, 1);
  }

  private AgentRuns open() {
    return new AgentRuns(new HarnessRegistry(List.of(harness)), new RunStore(root), request -> {
      throw new AssertionError();
    });
  }

  private RunSubmission request(UUID run, Duration budget) {
    final TicketPromptRequestDbo exchange = new TicketPromptRequestDbo(
        new TicketId("CA-261220-ABC234"), run, PromptType.DESIGN, "Plan", choice,
        OffsetDateTime.parse("2026-12-21T00:00:00Z"), Optional.empty());
    return new RunSubmission(board, exchange, root.toString(), root.resolve(run.toString())
        .toString(), Access.READ_ONLY, Operation.PROMPT, budget);
  }

  @Test
  void restrictsLiveInputToTheFourTicketPrompts() {
    assertThat(List.of(PromptType.values()).stream().filter(PromptType::supportsSteering))
        .containsExactlyInAnyOrder(PromptType.DESIGN, PromptType.TEST_FEATURE,
            PromptType.IMPLEMENTATION, PromptType.IMPLEMENTATION_RESUME);
  }

  @Test
  void implementationForkKeepsWorkspaceAndReservationAcrossHandover() throws Exception {
    when(harness.id()).thenReturn("codex");
    final AgentRuns managed = open();
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketPromptRequestDbo exchange = new TicketPromptRequestDbo(
        new TicketId("CA-261220-ABC234"), id, PromptType.IMPLEMENTATION, "ticket only",
        engine, OffsetDateTime.now(), Optional.empty());
    final RepositoryFork fork = new RepositoryFork(
        new RepositoryBaseline(UUID.randomUUID(), "local", "receipt", "model"), "changes");
    final HarnessRequest work = new HarnessRequest(engine, exchange.message(), root.resolve("work"),
        root.resolve("output"), Access.WORKSPACE_WRITE).toBuilder()
        .operation(Operation.IMPLEMENTATION).repositoryFork(Optional.of(fork)).build();
    final String payload = AgentJson.encode(RunSubmission.of(board, exchange, work,
        Duration.ofMinutes(1)));
    final RunSubmission input = AgentJson.decode(payload, RunSubmission.class);
    managed.submit(input);
    managed.submit(input);
    final ArgumentCaptor<HarnessRequest> started = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(started.capture());
    assertThat(started.getValue().workspace()).isEqualTo(work.workspace());
    assertThat(started.getValue().repositoryFork()).contains(fork);
    assertThat(started.getValue().access()).isEqualTo(Access.WORKSPACE_WRITE);
    assertThat(started.getValue().prompt()).isEqualTo(exchange.message());
    completion.complete(new HarnessResult("result", Optional.empty(), Optional.empty()));
    await().until(() -> managed.inspect(id).result().isPresent());
    assertThat(open().submit(input).result()).isPresent();
    verify(harness).start(any());
  }

  @Test
  void keepsSteeringReceiptsThroughHandoverWithoutReplayingInput() throws IOException {
    final RunSubmission submission = request(id, Duration.ofMinutes(1));
    final String payload = AgentJson.encode(new SteeringChannel.Post(UUID.randomUUID(),
        "Reviewer", "Which?", List.of(), "Which?"));
    runs.submit(submission);
    final ArgumentCaptor<HarnessRequest> capture = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(capture.capture());
    final HarnessRequest.ResponseText listener = capture.getValue().responseText().orElseThrow();
    final List<String> received = new ArrayList<>();
    listener.steering((text, receipt) -> {
      received.add(text);
      receipt.accept(Delivery.ACCEPTED);
    });
    assertThat(service.steer("first", id.toString(), payload)).isEqualTo("ACCEPTED");
    service.bind("next", 2, 1);
    assertThatThrownBy(() -> service.steer("first", id.toString(), payload))
        .isInstanceOf(IllegalStateException.class);
    assertThat(service.steer("next", id.toString(), payload)).isEqualTo("UNCONFIRMED");
    listener.reply("Europe");
    completion.complete(new HarnessResult("final", Optional.empty(), Optional.empty()));
    await().until(() -> runs.inspect(id).result().isPresent());
    final RunSnapshot restored = open().inspect(id);
    assertThat(restored.steering().messages()).extracting(SteeringChannel.Message::text)
        .containsExactly("Which?", "Europe");
    assertThat(restored.result().orElseThrow().response()).isEqualTo("final");
    assertThat(service.steer("next", id.toString(), payload)).isEqualTo("REJECTED");
    assertThat(received).containsExactly("Which?");
  }

  @Test
  void readsSingleReactionsFromAnOlderRunningAgent() {
    final String legacy = """
        {"run":"%s","sequence":2,"text":"More ink!"}
        """.formatted(id);
    assertThat(AgentJson.decode(legacy, WhipReaction.class).lines()).containsExactly("More ink!");
  }

  @Test
  void secondHarnessSurvivesOwnerChangeAndLostAcknowledgementWithoutNativeResume()
      throws Exception {
    final RunSubmission input = request(id, Duration.ofMinutes(1));
    final LiveActivity activity = new LiveActivity(AgentActivity.CODING, 100,
        Optional.of("Drawing maps"), Optional.of(new WhipReaction(UUID.randomUUID(), 1,
            List.of("EEP! A map!", "My plotter is racing!", "I RAN OUT OF INK!"))));
    when(running.activity()).thenReturn(Optional.of(activity));
    final String encoded = AgentJson.encode(input);
    final RunSnapshot first = AgentJson.decode(service.submit("first", encoded), RunSnapshot.class);
    final ArgumentCaptor<HarnessRequest> started =
        ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(started.capture());
    started.getValue().counters().tool("first", "Shell", false);
    started.getValue().counters().sample(100, new TokenUsage(8, OptionalLong.of(1), 3));
    assertThat(first.activity()).contains(activity);
    assertThat(first.startup()).isPresent();
    service.bind("second", 2, 1);
    assertThat(service.submit("second", encoded)).isEqualTo(AgentJson.encode(first));
    when(running.firstModelRequest()).thenReturn(Optional.of(
        first.startup().orElseThrow().invoked().plusMillis(420)));
    assertThatThrownBy(() -> service.cancel("first", id.toString()))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> runs.submit(request(id, Duration.ofMinutes(2))))
        .isInstanceOf(IllegalArgumentException.class);
    when(running.timing()).thenReturn(Optional.of(new RunTiming(300, 20, 10,
        OptionalLong.empty(), OptionalLong.empty(), OptionalLong.of(70))));
    final HarnessResult reply = new HarnessResult("done", Optional.of(choice),
        Optional.of(new TokenUsage(10, OptionalLong.of(2), 5)));
    completion.complete(reply);
    await().pollDelay(Duration.ZERO).until(() -> runs.inspect(id).state() == State.SUCCEEDED);
    final AgentRuns restored = open();
    assertThat(restored.submit(input)).isEqualTo(runs.inspect(id));
    assertThat(restored.inspect(id).result()).contains(reply);
    assertThat(restored.inspect(id).usage().tools()).containsEntry("Shell", 1L);
    assertThat(restored.inspect(id).usage().samples()).hasSize(1);
    assertThat(restored.inspect(id).startup().orElseThrow().firstRequest())
        .contains(first.startup().orElseThrow().invoked().plusMillis(420));
    assertThat(restored.inspect(id).activity()).isEmpty();
    assertThat(restored.inspect(id).measurement().orElseThrow().timing().resourceWaitMs())
        .hasValue(70);
    restored.acknowledge(id);
    restored.acknowledge(id);
    assertThat(restored.outstanding()).isEmpty();
    assertThat(restored.submit(input).state()).isEqualTo(State.UNKNOWN);
    verify(harness).start(any());
    verify(running, never()).cancel();
    restored.submit(request(UUID.randomUUID(), Duration.ofSeconds(5)));
    restored.drain();
    verify(harness, times(2)).start(any());
  }

  @Test
  void abandonedReservationAndUnknownIdNeverRelaunch() throws Exception {
    final RunSubmission input = request(id, Duration.ofMinutes(1));
    new RunStore(root).reserve(input);
    assertThat(open().submit(input).state()).isEqualTo(State.UNKNOWN);
    assertThat(runs.inspect(UUID.randomUUID()).state()).isEqualTo(State.UNKNOWN);
    assertThatThrownBy(() -> runs.acknowledge(id)).isInstanceOf(IllegalStateException.class);
    final AgentRuns recovered = open();
    assertThatThrownBy(() -> recovered.confirmStopped(id, "other", input.request().ticketId()))
        .isInstanceOf(IllegalArgumentException.class);
    recovered.confirmStopped(id, board.id(), input.request().ticketId());
    assertThat(recovered.inspect(id).state()).isEqualTo(State.FAILED);
    verify(harness, never()).start(any());
  }

  @Test
  void onlyNewOwnerCanCancelAndOnlyOnce() throws Exception {
    when(running.activity()).thenReturn(Optional.of(new LiveActivity(AgentActivity.CODING, 100,
        Optional.empty(), Optional.of(new WhipReaction(UUID.randomUUID(), 1,
            List.of("More ink!", "MY PLOTTER!"))))));
    runs.submit(request(id, Duration.ofMinutes(1)));
    service.bind("second", 2, 1);
    service.cancel("second", id.toString());
    service.cancel("second", id.toString());
    verify(running).cancel();
    assertThat(runs.inspect(id).state()).isEqualTo(State.ACTIVE);
    assertThatThrownBy(() -> runs.confirmStopped(id, board.id(), new TicketId("CA-261220-ABC234")))
        .isInstanceOf(IllegalStateException.class);
    completion.cancel(false);
    await().pollDelay(Duration.ZERO).until(() -> runs.inspect(id).state() == State.CANCELLED);
    assertThat(open().inspect(id).activity()).isEmpty();
  }

  @Test
  void timeoutAndDrainWaitForShutdownAcrossHandover() throws Exception {
    final CountDownLatch expire = new CountDownLatch(1);
    final CountDownLatch cancelled = new CountDownLatch(1);
    final CompletableFuture<Duration> budget = new CompletableFuture<>();
    final CompletableFuture<HarnessResult> exit = new CompletableFuture<>() {
      @Override
      public HarnessResult get(long timeout, TimeUnit unit)
          throws InterruptedException, TimeoutException {
        budget.complete(Duration.ofNanos(unit.toNanos(timeout)));
        if (!expire.await(15, TimeUnit.SECONDS)) {
          throw new IllegalStateException("Expiry was never triggered");
        }
        throw new TimeoutException();
      }
    };
    when(running.completion()).thenReturn(exit);
    doAnswer(call -> {
      cancelled.countDown();
      return null;
    }).when(running).cancel();
    final RunSnapshot initial = runs.submit(request(id, Duration.ofMinutes(1)));
    service.bind("second", 2, 1);
    final Thread shutdown = Thread.startVirtualThread(service::drain);
    try {
      await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10))
          .until(() -> shutdown.getState() == Thread.State.WAITING);
      assertThat(budget.get(5, TimeUnit.SECONDS)).isPositive().isLessThanOrEqualTo(
          Duration.ofMinutes(1));
      expire.countDown();
      assertThat(cancelled.await(5, TimeUnit.SECONDS)).isTrue();
      verify(running).cancel();
      assertThat(drained.getCount()).isOne();
      assertThat(runs.inspect(id).deadline()).isEqualTo(initial.deadline());
    } finally {
      expire.countDown();
      exit.cancel(false);
    }
    assertThat(drained.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(runs.inspect(id).state()).isEqualTo(State.TIMEOUT);
  }

  @Test
  void queuedOperationsKeepPositionAndHolderUntilRelease() throws Exception {
    final Duration budget = Duration.ofMinutes(1);
    final Instant end = Instant.now().plus(budget);
    try (final Run first = leases.open("a", id, budget, end);
        final Run second = leases.open("b", UUID.randomUUID(), budget, end);
        final Run third = leases.open("c", UUID.randomUUID(), budget, end)) {
      final UUID holder = first.acquire().orElseThrow();
      final CompletableFuture<UUID> waiting = acquire(second);
      await().pollDelay(Duration.ZERO).until(() -> leases.occupancy().waiting() == 1);
      service.bind("second", 2, 1);
      final CompletableFuture<UUID> last = acquire(third);
      await().pollDelay(Duration.ZERO).until(() -> leases.occupancy().waiting() == 2);
      assertThat(leases.positions("b")).containsValue(1);
      assertThat(leases.positions("c")).containsValue(2);
      assertThat(first.release(holder)).isTrue();
      assertThat(second.release(waiting.get(5, TimeUnit.SECONDS))).isTrue();
      assertThat(third.release(last.get(5, TimeUnit.SECONDS))).isTrue();
    }
  }

  private CompletableFuture<UUID> acquire(Run run) {
    return CompletableFuture.supplyAsync(() -> {
      try {
        return run.acquire().orElseThrow();
      } catch (final InterruptedException failure) {
        throw new AssertionError(failure);
      }
    }, Thread::startVirtualThread);
  }
}
