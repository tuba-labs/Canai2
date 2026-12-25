package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Only committed archive evidence and blobs from the pinned testing revision. */
public interface DreamEvidence {
  String before(Path directory, String head, Instant start);

  Set<String> changedPaths(Path board, String base, String head);

  String head(Path board);

  List<String> archives(Path board, String base, String head);

  Set<String> categories(Path board, String head, String archive);

  List<DreamFile> tree(Path source, String testing);

  void export(Path source, List<DreamFile> files, Path directory) throws IOException;

  void feedback(Path board, String history, List<String> archives, Path directory)
      throws IOException;

  void reference(Path source, String testing, Path directory) throws IOException;

  boolean file(Path source, String testing, String path);
}
