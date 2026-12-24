package org.tubalabs.canai.integration.git;

import java.util.HashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/** A helper can outlive Git and still hold the log or a pack open on Windows. */
@RequiredArgsConstructor
final class GitProcess implements AutoCloseable {
  private final Process process;
  private final Set<ProcessHandle> helpers = new HashSet<>();

  void observe() {
    process.descendants().forEach(helpers::add);
  }

  @Override
  public void close() {
    if (process.isAlive()) {
      observe();
      process.destroyForcibly();
    }
    helpers.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
    if (process.isAlive()) {
      process.onExit().join();
    }
    for (final ProcessHandle helper : helpers) {
      if (helper.isAlive()) {
        helper.onExit().join();
      }
    }
  }
}
