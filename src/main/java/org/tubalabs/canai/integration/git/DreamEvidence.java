package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.List;

/** Only committed archive evidence and blobs from the pinned testing revision. */
public interface DreamEvidence {
  String head(Path board);

  List<String> archives(Path board, String base, String head);

  boolean file(Path source, String testing, String path);
}
