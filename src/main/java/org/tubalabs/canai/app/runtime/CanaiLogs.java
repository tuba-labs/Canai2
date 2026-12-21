package org.tubalabs.canai.app.runtime;

import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.logging.LogFile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CanaiLogs {
  private final Environment environment;

  public Optional<Path> consoleDirectory() {
    return Optional.ofNullable(environment.getProperty("canai.console-log-directory"))
        .filter(value -> !value.isBlank())
        .map(value -> Path.of(value).toAbsolutePath());
  }

  public Optional<Path> logFile() {
    return Optional.ofNullable(LogFile.get(environment))
        .map(file -> Path.of(file.toString()).toAbsolutePath());
  }
}
