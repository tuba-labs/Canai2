package org.tubalabs.canai.app.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.BlogAnnouncements;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.State;
import org.tubalabs.canai.app.notification.delivery.RecordingProvider.Call;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.report.DreamPostDbo;
import org.tubalabs.canai.app.report.DreamPublished;
import org.tubalabs.canai.app.report.ReportPublished;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.HookFailed;
import org.tubalabs.canai.app.settings.HookProblemDbo;
import org.tubalabs.canai.app.settings.HookProblems;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.report.Excitement;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;
import org.tubalabs.canai.tools.ManualClock;
import org.tubalabs.canai.tools.ManualExecutor;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class NotificationDeliveryTest {
  private static final TicketId TICKET = new TicketId("CA-261219-ABC234");
  private static final URI URL = URI.create("https://team.github.io/app/" + TICKET + ".html");
  private static final URI IMAGE = URL.resolve(TICKET + "-1-0.png");
  private static final Access ACCESS = new Access("private-address", "private-key");
  private static final Subscriptions ALL = new Subscriptions(true, true, true, true, true, false);
  private final BoardHookSettings hooks = mock(BoardHookSettings.class);
  private final RecordingProvider provider = new RecordingProvider();
  private NotificationSettings settings;
  private ManualDispatch schedule;
  private NotificationProblems problems;
  private DeliveryRepository deliveries;
  private BlogAnnouncements listener;
  private boolean live = true;
  @TempDir
  Path root;

  @BeforeEach
  void restart() {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    settings = NotificationFixture.settings(runtime, yaml, provider);
    deliveries = new DeliveryRepository(runtime, yaml);
    problems = new NotificationProblems(deliveries, settings);
    listener = new BlogAnnouncements(new NotificationQueue(settings, deliveries, ignored -> {}));
    final NotificationDelivery delivery = new NotificationDelivery(settings, deliveries,
        (url, revision) -> live, new DeliveryAttempt(deliveries, hooks));
    schedule = new ManualDispatch(deliveries, delivery, problems);
  }

  private void add(String name, Access access) throws IOException {
    settings.save("", new Destination(UUID.randomUUID(), name, provider.id(), true, ALL),
        Optional.empty(), access, false);
  }

  private void publish(int revision, Status before, Status after) throws IOException {
    listener.accept(new ReportPublished(before == null ? Type.PUBLISHED : Type.REPUBLISHED,
        "team", TICKET, URL, revision, 1, after, OffsetDateTime.now(), "Public title",
        "Public excerpt", Optional.of(IMAGE), Optional.ofNullable(before), 1, Optional.empty()));
  }

  @Test
  void sharesTheTestLinkOnlyInExplicitlySelectedAnnouncements() throws IOException {
    final URI url = URI.create("https://test.example.org");
    when(hooks.testUrl("team")).thenReturn(Optional.of(url));
    add("Default", ACCESS);
    final Subscriptions sharing = ALL.toBuilder().includeTestUrl(Set.of(Event.PUBLICATION)).build();
    settings.save("team", new Destination(UUID.randomUUID(), "Selected", provider.id(), true,
        sharing), Optional.empty(), ACCESS, false);
    final BlogPost post = new BlogPost("team", "Article", Optional.empty(),
        TICKET + "-1-", 0, "digest");
    listener.accept(new ReportPublished(Type.PUBLISHED, "team", TICKET, URL, 1, 1,
        Status.TESTING, OffsetDateTime.now(), "Title", "Article", Optional.empty(),
        Optional.empty(), 0, Optional.of(post)));
    schedule.dispatch(0);
    assertThat(provider.sent).allSatisfy(call -> assertThat(call.message().article()).contains(URL))
        .extracting(call -> call.message().testUrl())
        .containsExactlyInAnyOrder(Optional.empty(), Optional.of(url));
    schedule.dispatch(0);
    assertThat(provider.sent).hasSize(4);
    assertThat(provider.sent.subList(2, 4)).allSatisfy(call -> {
      assertThat(call.message().bodyReply()).isTrue();
      assertThat(call.message().testUrl()).isEmpty();
    });
  }

  @Test
  void dispatchesOneUnconfirmedSendAndReconcilesOnlyWhenDue() throws IOException {
    final ManualExecutor tasks = new ManualExecutor();
    final ManualClock clock = new ManualClock(Instant.EPOCH);
    final NotificationDelivery delivery = new NotificationDelivery(settings, deliveries,
        (url, revision) -> true, new DeliveryAttempt(deliveries, hooks));
    schedule = new ManualDispatch(deliveries, delivery, problems, tasks);
    provider.scripted = true;
    provider.results.add(Result.failure(NotificationProvider.Status.UNKNOWN));
    provider.reconciliations.add(Result.delivered("receipt"));
    add("News", ACCESS);
    publish(1, null, Status.TESTING);
    schedule.dispatch(clock.millis());
    schedule.dispatch(clock.millis());
    assertThat(tasks.pending()).isOne();
    assertThat(provider.sent).isEmpty();
    tasks.runNext();
    final DeliveryDbo pending = deliveries.pending().iterator().next();
    schedule.dispatch(clock.millis());
    assertThat(tasks.pending()).isZero();
    clock.advance(Duration.ofMillis(pending.due()));
    schedule.dispatch(clock.millis());
    tasks.runNext();
    assertThat(provider.sent).extracting(RecordingProvider.Call::key)
        .containsExactly(pending.submissionKey());
    assertThat(provider.checked).containsExactly(pending.submissionKey());
    assertThat(deliveries.pending()).isEmpty();
  }

  @Test
  void findingsWaitForDeploymentAndRespectOverridesWithoutRatingsOrReplies() throws IOException {
    add("Tickets only", ACCESS);
    final Subscriptions findings = Subscriptions.builder().dreamFinding(true).levels(Set.of())
        .build();
    assertThat(findings.blogAnnouncements()).isTrue();
    for (final String name : Set.of("News", "Mute later")) {
      settings.save("", new Destination(UUID.randomUUID(), name, provider.id(), true, findings),
          Optional.empty(), ACCESS, false);
    }
    final DreamPostDbo post = new DreamPostDbo(UUID.randomUUID(), Instant.now(), Action.CREATE,
        Kind.LESSON, Optional.of("Check filters on refresh."));
    final DreamPublished event = new DreamPublished("team", post, URL.resolve(post.path()));
    live = false;
    listener.finding(event);
    schedule.dispatch(0);
    assertThat(provider.sent).isEmpty();
    assertThat(deliveries.pending()).hasSize(2).allMatch(row -> row.state() == State.PAGES);
    restart();
    final View mute = settings.list("team").stream()
        .filter(view -> view.destination().name().equals("Mute later")).findFirst().orElseThrow();
    settings.save("team", mute.destination().toBuilder().events(ALL).build(),
        Optional.of(mute.revision()), new Access("", ""), false);
    live = true;
    schedule.dispatch(5000);
    restart();
    listener.finding(event);
    schedule.dispatch(10000);
    assertThat(provider.sent).singleElement().satisfies(call -> {
      assertThat(call.message().excerpt()).isEqualTo(post.publicSummary().get());
      assertThat(call.message().article()).contains(event.url());
      assertThat(call.parent()).isEmpty();
    });
    assertThat(deliveries.pending()).isEmpty();
  }

  @Test
  void filtersByReportAtQueueAndDeliveryAcrossRestarts() throws IOException {
    final Subscriptions highlights = ALL.toBuilder().levels(Set.of(Excitement.EXCITING)).build();
    final Destination news = new Destination(UUID.randomUUID(), "News", provider.id(), true,
        highlights);
    settings.save("", news, Optional.empty(), ACCESS, false);
    add("All changes", ACCESS);
    publish(1, null, Status.TESTING);
    assertThat(deliveries.pending()).singleElement().satisfies(row ->
        assertThat(row.destination()).isNotEqualTo(news.id()));
    schedule.dispatch(0);

    final BlogPost post = new BlogPost("team", "New asset", Optional.empty(),
        TICKET + "-2-", 0, "digest", Excitement.EXCITING);
    listener.accept(new ReportPublished(Type.REPUBLISHED, "team", TICKET, URL, 2, 2,
        Status.APPROVED, OffsetDateTime.now(), "Title", "New asset", Optional.empty(),
        Optional.of(Status.TESTING), 1, Optional.of(post)));
    restart();
    assertThat(deliveries.pending()).hasSize(2);
    final View all = settings.list("team").stream()
        .filter(view -> !view.destination().id().equals(news.id())).findFirst().orElseThrow();
    final Subscriptions quieter = ALL.toBuilder().levels(Set.of(Excitement.AVERAGE)).build();
    settings.save("team", all.destination().toBuilder().events(quieter).build(),
        Optional.of(all.revision()), new Access("", ""), false);
    schedule.dispatch(1);
    schedule.dispatch(2);
    assertThat(provider.sent).extracting(call -> call.message().event())
        .containsExactly(Event.PUBLICATION, Event.RESUBMISSION, Event.RESUBMISSION);
    assertThat(provider.sent.get(1).parent()).isEmpty();
    assertThat(provider.sent.getLast().message().bodyReply()).isTrue();
    assertThat(deliveries.pending()).isEmpty();
  }

  @Test
  void interruptedBodyReconcilesIndependentlyAndMissingLeadReplacesTheRoot() throws IOException {
    add("News", ACCESS);
    final BlogPost text = new BlogPost("team", "One\n\nTwo", Optional.empty(),
        TICKET + "-1-", 0, "digest");
    listener.accept(new ReportPublished(Type.PUBLISHED, "team", TICKET, URL, 1, 1,
        Status.TESTING, OffsetDateTime.now(), "Title", "One", Optional.empty(),
        Optional.empty(), 0, Optional.of(text)));
    schedule.dispatch(0);
    final DeliveryDbo reply = deliveries.pending().iterator().next();
    assertThat(reply.message().bodyReply()).isTrue();
    assertThat(reply.parent()).contains("sent-1");
    assertThat(reply.submissionKey()).isNotEqualTo(reply.id());
    deliveries.save(reply.toBuilder().state(State.SENDING).build());
    restart();
    schedule.dispatch(1);
    assertThat(provider.checked).containsExactly(reply.submissionKey());
    assertThat(provider.sent).hasSize(1);
    provider.outcome = Result.failure(NotificationProvider.Status.RETRY);
    provider.results.add(Result.failure(NotificationProvider.Status.MISSING_PARENT));
    schedule.dispatch(5001);
    assertThat(provider.sent).extracting(Call::parent)
        .containsExactly(Optional.empty(), Optional.of("sent-1"), Optional.empty());
    assertThat(provider.sent).extracting(Call::key).doesNotHaveDuplicates();
    restart();
    publish(2, Status.TESTING, Status.APPROVED);
    schedule.dispatch(5002);
    assertThat(provider.sent.getLast().parent()).contains("sent-3");
  }

  @Test
  void coalescedFirstDecisionReachesBothAudiencesOnce() throws IOException {
    add("All events", ACCESS);
    final Subscriptions approvals = new Subscriptions(false, true, false, false, false, false);
    settings.save("", new Destination(UUID.randomUUID(), "Approvals", provider.id(), true,
        approvals), Optional.empty(), ACCESS, false);
    publish(1, null, Status.APPROVED);
    schedule.dispatch(0);
    restart();
    publish(1, null, Status.APPROVED);
    schedule.dispatch(1);
    assertThat(provider.sent).extracting(call -> call.message().event())
        .containsExactlyInAnyOrder(Event.PUBLICATION, Event.APPROVAL);
  }

  @Test
  void deploymentLagAndRestartKeepMessagesOrderedAndReplaySafe() throws IOException {
    add("News", ACCESS);
    live = false;
    publish(1, null, Status.TESTING);
    publish(2, Status.TESTING, Status.APPROVED);
    schedule.dispatch(0);
    assertThat(provider.sent).isEmpty();
    restart();
    live = true;
    schedule.dispatch(4999);
    assertThat(provider.sent).isEmpty();
    schedule.dispatch(5000);
    assertThat(provider.sent).singleElement().satisfies(call -> {
      assertThat(call.message()).isEqualTo(new Notification(Event.PUBLICATION, "Public title",
          "In testing", "Public excerpt", Optional.of(URL), Optional.of(IMAGE)));
      assertThat(call.parent()).isEmpty();
    });
    restart();
    publish(1, null, Status.TESTING);
    schedule.dispatch(6000);
    assertThat(provider.sent).hasSize(2);
    assertThat(provider.sent.getLast().parent()).contains("sent-1");
    try (final Stream<Path> records = Files.list(root.resolve("notifications/deliveries"))) {
      for (final Path path : records.toList()) {
        assertThat(Files.readString(path)).doesNotContain("private-key", "private-address");
      }
    }
  }

  @Test
  void explicitMissingParentReplacesRootEvenAfterStandaloneRetryAndRestart() throws IOException {
    add("News", ACCESS);
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    publish(2, Status.TESTING, Status.REJECTED);
    provider.results.add(Result.failure(NotificationProvider.Status.MISSING_PARENT));
    provider.results.add(Result.failure(NotificationProvider.Status.RETRY));
    schedule.dispatch(1);
    restart();
    schedule.dispatch(5001);
    restart();
    publish(3, Status.REJECTED, Status.APPROVED);
    schedule.dispatch(6000);
    assertThat(provider.sent).extracting(Call::parent).containsExactly(Optional.empty(),
        Optional.of("sent-1"), Optional.empty(), Optional.empty(), Optional.of("sent-4"));
    assertThat(provider.sent.get(2).key()).isEqualTo(provider.sent.get(3).key());
    assertThat(provider.sent).allSatisfy(call ->
        assertThat(call.message().article()).contains(URL));
  }

  @Test
  void retriesOnlyFailingDestinationAndRecoversAfterConfigurationChange() throws IOException {
    add("Fast", ACCESS);
    add("Slow", new Access("unreliable", ""));
    add("Expired", new Access("other", "expired"));
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    assertThat(provider.sent).hasSize(3);
    assertThat(problems.list("team")).hasSize(1);
    assertThat(problems.list("other")).isEmpty();
    final View expired = settings.list("").getFirst();
    settings.save("", expired.destination(), Optional.of(expired.revision()),
        new Access("", "new-key"), false);
    schedule.dispatch(1);
    assertThat(problems.list("team")).isEmpty();
    schedule.dispatch(5000);
    schedule.dispatch(14999);
    assertThat(provider.sent).hasSize(5);
    schedule.dispatch(15000);
    assertThat(provider.sent).hasSize(6);
    assertThat(problems.list("team")).singleElement()
        .satisfies(issue -> assertThat(issue.name()).contains("Slow", "retry"));
    assertThat(deliveries.pending()).singleElement().satisfies(row ->
        assertThat(row.due()).isEqualTo(35000));
  }

  @Test
  void uncertainSendReconcilesWithoutDuplicateOrLeakingProviderFailures() throws IOException {
    add("News", new Access("private-address", "lost-ack"));
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    restart();
    schedule.dispatch(5000);
    assertThat(provider.sent).hasSize(1);
    assertThat(problems.list("team").toString()).contains("uncertain")
        .doesNotContain("secret transport details", "private-address", "lost-ack");
    provider.outcome = Result.delivered("recovered");
    schedule.dispatch(15000);
    assertThat(provider.checked).containsOnly(provider.sent.getFirst().key());
    assertThat(provider.sent).hasSize(1);
    assertThat(problems.list("team")).isEmpty();
    assertThat(ACCESS.toString()).doesNotContain(ACCESS.address(), ACCESS.credential());
  }

  @Test
  void respectsServerDelayAndReportsActionableTestFeedbackAcrossRestart() throws IOException {
    add("News", ACCESS);
    final View view = settings.list("").getFirst();
    final UUID id = view.destination().id();
    new NotificationQueue(settings, deliveries, ignored -> {}).test("", id, view.revision());
    provider.results.add(new Result(NotificationProvider.Status.RETRY, Optional.empty(),
        Optional.of(DeliveryFeedback.LIMIT), 70000));
    provider.results.add(new Result(NotificationProvider.Status.UNAVAILABLE, Optional.empty(),
        Optional.of(DeliveryFeedback.TRUST), 0));
    schedule.dispatch(0);
    restart();
    schedule.dispatch(69999);
    assertThat(provider.sent).hasSize(1);
    assertThat(problems.testStatus("", id)).contains("rate limit");
    schedule.dispatch(70000);
    assertThat(provider.sent.getLast().key()).isEqualTo(provider.sent.getFirst().key());
    assertThat(problems.testStatus("", id)).contains("trusted fingerprints");
    assertThat(problems.problems()).singleElement().satisfies(problem ->
        assertThat(problem.name()).contains("Verify all joined").doesNotContain("private"));
    settings.save("", view.destination(), Optional.of(view.revision()), ACCESS, false);
    assertThat(problems.testStatus("", id)).isEmpty();
    schedule.dispatch(70001);
    assertThat(problems.testStatus("", id)).isEqualTo("Test delivered");
  }

  @Test
  void interruptedSubmissionUsesSameIdempotencyKey() throws IOException {
    add("News", ACCESS);
    publish(1, null, Status.TESTING);
    final DeliveryDbo row = deliveries.pending().iterator().next();
    deliveries.save(row.toBuilder().state(State.SENDING).build());
    restart();
    provider.idempotent = true;
    schedule.dispatch(0);
    assertThat(provider.checked).containsExactly(row.id());
    assertThat(provider.sent).extracting(Call::key).containsExactly(row.id());
    assertThat(deliveries.pending()).isEmpty();
  }

  @Test
  void testsAndHookAlertsStaySeparateFromPublicBlogSubscriptions() throws IOException {
    add("News", ACCESS);
    final Subscriptions privateOnly = ALL.toBuilder().hookFailure(true).levels(Set.of()).build();
    assertThat(privateOnly.blogAnnouncements()).isFalse();
    final UUID id = UUID.randomUUID();
    settings.save("team", new Destination(id, "Operations", provider.id(), true, privateOnly),
        Optional.empty(), ACCESS, false);
    final NotificationQueue queue = new NotificationQueue(settings, deliveries, ignored -> {});
    final OperationalAlerts events = new OperationalAlerts(settings, queue, problems);
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final HookProblems hooks = new HookProblems(runtime,
        new YamlSettingsStore(RepositoryYaml.builder().build()), event ->
            events.failed((HookFailed) event));
    final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "local", null);
    hooks.record(board, new HookProblemDbo(TICKET, TicketHook.BEGIN_DESIGN, 4, 0, "private log"));
    final View view = settings.list("team").getLast();
    queue.test("team", id, view.revision());
    publish(1, null, Status.TESTING);
    schedule.dispatch(0);
    assertThat(provider.sent).extracting(call -> call.message().event())
        .containsExactlyInAnyOrder(Event.PUBLICATION, Event.HOOK_FAILURE, Event.TEST);
    assertThat(problems.testStatus("team", view)).isEqualTo("Test delivered");
    assertThat(provider.sent.toString()).doesNotContain("private log");
  }

  @Test
  void boardOverridesCanOptOutAndCannotRedirectPrivateQueuedWork() throws IOException {
    add("News", ACCESS);
    final View view = settings.list("team").getFirst();
    final UUID id = view.destination().id();
    final Destination off = new Destination(id, "Local", provider.id(), false, ALL);
    settings.save("team", off, Optional.of(view.revision()), new Access("", ""), false);
    publish(1, null, Status.TESTING);
    assertThat(deliveries.pending()).isEmpty();
    assertThat(settings.list("other").getFirst().destination().enabled()).isTrue();
    settings.remove("team", id, settings.list("team").getFirst().revision());
    publish(2, Status.TESTING, Status.REJECTED);
    settings.save("team", view.destination(), Optional.of(view.revision()),
        new Access("new-address", ""), false);
    schedule.dispatch(0);
    assertThat(provider.sent).isEmpty();
    assertThat(deliveries.pending()).isEmpty();
  }
}
