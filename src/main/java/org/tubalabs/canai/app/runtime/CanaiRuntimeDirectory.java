package org.tubalabs.canai.app.runtime;

import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
public final class CanaiRuntimeDirectory {
  private final Path path;

  public CanaiRuntimeDirectory(@Value("${user.home}") String userHome,
      @Value("${CANAI_RUNTIME_DIR:}") String override) {
    final Path directory = StringUtils.hasText(override)
        ? Path.of(override) : Path.of(userHome, CanaiDirectory.NAME);
    path = directory.toAbsolutePath();
  }

  public Path path() {
    return path;
  }

  public Path runs() {
    return path.resolve("runs");
  }
}
