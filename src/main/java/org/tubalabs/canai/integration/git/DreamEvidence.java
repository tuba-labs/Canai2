package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Only committed archive evidence and blobs from the pinned testing revision. */
public interface DreamEvidence {
  String head(Path board);

  List<String> archives(Path board, String base, String head);

  List<DreamFile> tree(Path source, String testing);

  void export(Path source, List<DreamFile> files, Path directory) throws IOException;

  void feedback(Path board, String history, List<String> archives, Path directory)
      throws IOException;

  void reference(Path source, String testing, Path directory) throws IOException;

  boolean file(Path source, String testing, String path);
}
