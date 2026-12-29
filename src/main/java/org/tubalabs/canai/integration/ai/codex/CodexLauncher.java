package org.tubalabs.canai.integration.ai.codex;

import java.io.IOException;
import org.tubalabs.canai.integration.ai.codex.windows.WindowsProcess;

/** Apply the same launch policy to every Codex executable, including setup and fallback. */
@FunctionalInterface
interface CodexLauncher {
  Process start(ProcessBuilder command, boolean leaveWorkOpen) throws IOException;

  static CodexLauncher system() {
    return forPlatform(CodexHarness.usesWindowsJobs());
  }

  static CodexLauncher forPlatform(boolean windows) {
    return windows ? WindowsProcess::start : (command, ignored) -> command.start();
  }
}
