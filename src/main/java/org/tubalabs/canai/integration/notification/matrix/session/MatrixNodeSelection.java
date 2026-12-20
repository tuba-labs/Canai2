package org.tubalabs.canai.integration.notification.matrix.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.node.NodeTools;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Publish Canai's selection with the SDK. A legacy or manual install uses the service PATH. */
@Component
@RequiredArgsConstructor
public final class MatrixNodeSelection {
  private final CanaiRuntimeDirectory runtime;
  private final ObjectMapper json;

  public Path sdk() {
    return runtime.path().resolve("notifications/matrix/sdk");
  }

  public String command(Path sdk) throws IOException {
    return read(sdk).map(tools -> tools.executable().toString()).orElse("node");
  }

  Optional<NodeTools> read(Path sdk) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path receipt = sdk.resolve("node.json");
    if (!files.regular(receipt)) {
      return Optional.empty();
    }
    final MatrixNodeDbo data = json.readValue(files.text(receipt), MatrixNodeDbo.class);
    if (data == null || data.executable() == null || data.npmCli() == null) {
      throw new IOException("Incomplete Matrix Node.js selection.");
    }
    try {
      return Optional.of(new NodeTools(Path.of(data.executable()), Path.of(data.npmCli())));
    } catch (final IllegalArgumentException invalid) {
      throw new IOException("Invalid Matrix Node.js selection.", invalid);
    }
  }

  void save(Path candidate, NodeTools tools) throws IOException {
    final MatrixNodeDbo data = new MatrixNodeDbo(tools.executable().toString(),
        tools.npmCli().toString());
    Files.writeString(candidate.resolve("node.json"), json.writeValueAsString(data),
        StandardOpenOption.CREATE_NEW);
  }
}
