package org.tubalabs.canai.tools;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;

/** Submissions never start a thread. Take tasks separately to control completion order. */
public final class ManualExecutor implements Executor {
  private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();

  @Override
  public void execute(Runnable task) {
    tasks.add(task);
  }

  public int pending() {
    return tasks.size();
  }

  public Runnable take() {
    final Runnable task = tasks.poll();
    if (task == null) {
      throw new AssertionError("Expected a queued task.");
    }
    return task;
  }

  public void runNext() {
    take().run();
  }
}
