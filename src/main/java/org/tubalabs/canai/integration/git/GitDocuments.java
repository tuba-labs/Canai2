package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.tubalabs.canai.integration.git.GitSkills.Target;

public interface GitDocuments {
  Tree tree(Target target);

  void prepare(Target target, String revision, Path workspace) throws IOException;

  Snapshot read(Target target, Tree tree, Set<String> paths, Set<String> linkTargets);

  record Blob(String mode, String id) {
    public boolean regular() {
      return mode.equals("100644") || mode.equals("100755");
    }
  }

  record Tree(String revision, Map<String, Blob> files) {
    public Tree {
      files = Map.copyOf(files);
    }
  }

  String publish(Target target, Snapshot reviewed, Map<String, String> changes,
      Supplier<GitRemote> writer);

  record Snapshot(String revision, Map<String, String> files, Map<String, String> modes) {
    public Snapshot {
      files = Map.copyOf(files);
      modes = Map.copyOf(modes);
    }
  }
}
