package org.tubalabs.canai.app.restart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.DeliveryReady;
import org.tubalabs.canai.app.notification.delivery.DeliveryFixture;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.ticket.execution.WorkDrain;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.NotificationProvider.Result;

@Tag("automated-integration")
@Timeout(15)
class DeliveryHandoverTest {
  private static final TicketId TICKET = new TicketId("CA-261220-ABC234");
  private final Destination news = new Destination(UUID.randomUUID(), "News", "fixture", true,
      Subscriptions.builder().publication(true).approval(true).needsInput(true).build());
  private final Clock clock = mock(Clock.class);
  private final Sender sender = new Sender();
  @TempDir
  Path root;

  private final class Owner implements AutoCloseable {
    final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    final RestartAdmission admission = new RestartAdmission();
    final RuntimeOwnership lock;
    final DeploymentLifecycle lifecycle;
    final DeliveryFixture fixture;
    final WorkDrain work;

    Owner(boolean standby) throws IOException {
      admission.starting();
      final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
      lock = new RuntimeOwnership(runtime, standby);
      fixture = new DeliveryFixture(context, runtime, mock(BoardBaseService.class), admission,
          clock, sender);
      context.getBeanFactory().registerSingleton("admission", admission);
      context.getBeanFactory().registerSingleton("harnesses", mock(HarnessRunManager.class));
      context.register(WorkDrain.class);
      context.refresh();
      work = context.getBean(WorkDrain.class);
      lifecycle = new DeploymentLifecycle(lock, admission, work, context);
      lifecycle.ready();
      fixture.runJobs();
    }

    void configure() throws IOException {
      fixture.settings.save("team", news, Optional.empty(), new Access("room", "fixture"), false);
    }

    void test() throws IOException {
      fixture.queue.test("team", news.id(), fixture.settings.list("team").getFirst().revision());
    }

    FutureTask<Void> cutoff(boolean managed) {
      final FutureTask<Void> stopping = new FutureTask<>(() -> {
        if (managed) {
          lifecycle.relinquish();
        } else {
          new StandaloneShutdown(work).drain();
        }
        return null;
      });
      Thread.startVirtualThread(stopping);
      await().until(() -> admission.status().phase() == Phase.RESTARTING);
      assertThat(stopping.isDone()).isFalse();
      assertThat(admission.reconciliation()).isEmpty();
      return stopping;
    }

    void assertClosed() {
      context.publishEvent(new DeliveryReady());
      fixture.poll();
      assertThat(fixture.jobs).isEmpty();
      assertThat(admission.reconciliation()).isEmpty();
    }

    @Override
    public void close() throws IOException {
      context.close();
      lock.release();
    }
  }

  @Test
  void waitsForLeadReceiptThenSendsOnlyRemainingBodyAndUpdateOnCommittedOwner() throws Exception {
    try (final Owner original = new Owner(false); final Owner candidate = new Owner(true)) {
      original.configure();
      final BlogPost body = new BlogPost("team", "Article", Optional.empty(), TICKET + "-1-",
          0, "");
      final Notification lead = new Notification(Event.PUBLICATION, "Article", "Published",
          "Overview", Optional.of(URI.create("https://example.org/article")), Optional.empty(),
          Optional.of(body), false);
      original.fixture.queue.publish("team", "article", Optional.of(TICKET), 1, List.of(lead));
      original.fixture.jobs.remove().run();
      original.lifecycle.prepare();
      final Notification reply = lead.toBuilder().event(Event.APPROVAL)
          .post(Optional.empty()).build();
      original.fixture.queue.publish("team", "article", Optional.of(TICKET), 2, List.of(reply));
      candidate.assertClosed();
      final FutureTask<Void> stopping = original.cutoff(true);
      assertThatThrownBy(candidate.lifecycle::activate).isInstanceOf(IOException.class);
      original.fixture.runJobs();
      stopping.get(2, TimeUnit.SECONDS);
      assertThat(sender.sent).hasSize(1);
      candidate.lifecycle.activate();
      candidate.assertClosed();
      assertThatThrownBy(original.lifecycle::resume).isInstanceOf(IOException.class);
      original.lifecycle.retire();
      original.assertClosed();
      candidate.lifecycle.commit();
      candidate.fixture.runJobs();
      candidate.fixture.poll();
      assertThat(sender.sent).extracting(call -> call.message().event())
          .containsExactly(Event.PUBLICATION, Event.PUBLICATION, Event.APPROVAL);
      assertThat(sender.sent.get(1).message().bodyReply()).isTrue();
      assertThat(sender.sent).extracting(Call::key).doesNotHaveDuplicates();
      assertThat(sender.sent).extracting(Call::parent)
          .containsExactly(Optional.empty(), Optional.of("receipt-1"), Optional.of("receipt-1"));
    }
  }

  @Test
  void rollbackResumesRateLimitedAlertOnlyWhenDueWithOriginalKey() throws Exception {
    try (final Owner original = new Owner(false); final Owner candidate = new Owner(true)) {
      original.configure();
      original.lifecycle.prepare();
      sender.limited = true;
      original.fixture.queue.standalone("team", original.fixture.settings.list("team").getFirst(),
          "interview", new Notification(Event.NEEDS_INPUT, "Question", "Needs input", "Open",
              Optional.empty(), Optional.empty()));
      original.fixture.runJobs();
      assertThat(sender.sent).hasSize(1);
      original.lifecycle.relinquish();
      candidate.lifecycle.activate();
      candidate.lifecycle.retire();
      candidate.assertClosed();
      original.lifecycle.resume();
      original.fixture.runJobs();
      sender.limited = false;
      when(clock.millis()).thenReturn(69_999L);
      original.fixture.poll();
      assertThat(sender.sent).hasSize(1);
      when(clock.millis()).thenReturn(70_000L);
      original.fixture.poll();
      original.fixture.poll();
      assertThat(sender.sent).hasSize(2);
      assertThat(sender.sent.getLast()).isEqualTo(sender.sent.getFirst());
    }
  }

  @Test
  void standaloneDrainsOnlyReservedSendsAndRestartRecoversBacklog() throws Exception {
    try (final Owner standalone = new Owner(false)) {
      standalone.configure();
      for (int count = 0; count < 12; count++) {
        standalone.test();
      }
      standalone.fixture.jobs.remove().run();
      final FutureTask<Void> stopping = standalone.cutoff(false);
      standalone.fixture.runJobs();
      stopping.get(2, TimeUnit.SECONDS);
      assertThat(sender.sent).hasSize(8);
      standalone.assertClosed();
    }
    try (final Owner replacement = new Owner(false)) {
      replacement.fixture.poll();
      assertThat(sender.sent).hasSize(12).extracting(Call::key).doesNotHaveDuplicates();
    }
  }

  private record Call(UUID key, Notification message, Optional<String> parent) {
  }

  private static final class Sender implements NotificationProvider {
    private final List<Call> sent = new ArrayList<>();
    private boolean limited;

    @Override
    public String id() {
      return "fixture";
    }

    @Override
    public boolean replies() {
      return true;
    }

    @Override
    public Result send(Access access, UUID key, Notification message, Optional<String> parent) {
      sent.add(new Call(key, message, parent));
      return limited ? Result.rateLimitedUntil(70_000L) : Result.delivered("receipt-" + sent.size());
    }
  }
}
