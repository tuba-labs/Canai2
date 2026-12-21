package org.tubalabs.canai.app.restart;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(5)
class CoalescingTaskTest {
  private final RestartAdmission admission = new RestartAdmission();

  @Test
  void oneFollowUpCoversSignalsDuringWorkAndCannotCrossCutoff() throws InterruptedException {
    final Queue<Runnable> jobs = new ArrayDeque<>();
    final Queue<Runnable> actions = new ArrayDeque<>();
    final CoalescingTask task = new CoalescingTask(admission::reconciliation, jobs::add,
        () -> actions.remove().run());
    actions.add(() -> {
      task.request();
      task.request();
    });
    actions.add(() -> {
      task.request();
      admission.request();
    });
    task.request();
    task.request();
    admission.prepare();
    assertThat(jobs).hasSize(1);
    jobs.remove().run();
    assertThat(jobs).hasSize(1);
    jobs.remove().run();
    admission.seal();
    assertThat(actions).isEmpty();
    assertThat(jobs).isEmpty();
  }

  @Test
  void failedSubmissionReleasesAdmissionAndAllowsRecovery() throws InterruptedException {
    final Queue<Runnable> jobs = new ArrayDeque<>();
    final AtomicBoolean reject = new AtomicBoolean(true);
    final Executor executor = job -> {
      if (reject.getAndSet(false)) {
        throw new RejectedExecutionException();
      }
      jobs.add(job);
    };
    final CoalescingTask task = new CoalescingTask(admission::reconciliation, executor, () -> {});
    task.request();
    task.request();
    jobs.remove().run();
    admission.request();
    admission.seal();
  }
}
