package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Board data changes are independent of source integration and releases. */
public interface BoardHistory {
  String checkpoint(Path data, String url) throws IOException;

  Optional<String> synchronize(Path data, GitRemote remote, String head);

  void advance(Path data, String previous, String incoming) throws IOException;
}
