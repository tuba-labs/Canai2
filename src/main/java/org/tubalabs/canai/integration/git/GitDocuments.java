package org.tubalabs.canai.integration.git;

import java.util.Map;
import java.util.function.Supplier;
import org.tubalabs.canai.integration.git.GitSkills.Target;

public interface GitDocuments {
  Snapshot read(Target target);

  String publish(Target target, Snapshot reviewed, Map<String, String> changes,
      Supplier<GitRemote> writer);

  record Snapshot(String revision, Map<String, String> files, Map<String, String> modes) {
    public Snapshot {
      files = Map.copyOf(files);
      modes = Map.copyOf(modes);
    }
  }
}
