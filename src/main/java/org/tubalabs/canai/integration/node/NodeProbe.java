package org.tubalabs.canai.integration.node;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

public interface NodeProbe {
  Optional<NodeTools> find(Path directory) throws IOException;

  boolean usable(NodeTools tools, Path directory) throws IOException;
}
