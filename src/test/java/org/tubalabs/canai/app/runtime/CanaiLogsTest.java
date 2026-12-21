package org.tubalabs.canai.app.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class CanaiLogsTest {
  @Test
  void resolvesSpringLogFileAgainstWorkingDirectoryEvenWhenConsoleIsRedirected() {
    final MockEnvironment environment = new MockEnvironment()
        .withProperty("canai.console-log-directory", "launcher logs")
        .withProperty("logging.file.path", "logs");
    final CanaiLogs logs = new CanaiLogs(environment);
    assertThat(logs.consoleDirectory()).contains(Path.of("launcher logs").toAbsolutePath());
    assertThat(logs.logFile()).contains(Path.of("logs", "spring.log").toAbsolutePath());

    environment.setProperty("logging.file.name", "custom.log");
    assertThat(logs.logFile()).contains(Path.of("custom.log").toAbsolutePath());
  }
}
