package org.tubalabs.canai.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.GitSkills.Target;

final class DemoDocuments implements GitDocuments {
  private Snapshot snapshot = new Snapshot("a".repeat(40),
      Map.of("AGENTS.md", "Maintain gameplay requirements in [Combat](design/Combat.md).",
          "design/Combat.md", "Players can block while moving.\nUse the combat state machine.\n"
              + "Return focus after closing the inventory.",
          "history/Audit.md", "Archived balance notes.\n".repeat(48000),
          "vendor/License.md", "Third-party notices.\n".repeat(2000)), Map.of());

  @Override
  public synchronized Tree tree(Target target) {
    final Map<String, Blob> blobs = new HashMap<>();
    snapshot.files().forEach((path, text) ->
        blobs.put(path, new Blob("100644", Integer.toString(text.hashCode()))));
    return new Tree(snapshot.revision(), blobs);
  }

  @Override
  public synchronized void prepare(Target target, String revision, Path workspace)
      throws IOException {
    Files.createDirectory(workspace);
    Files.writeString(workspace.resolve("AGENTS.md"), snapshot.files().get("AGENTS.md"));
  }

  @Override
  public synchronized Snapshot read(Target target, Tree tree, Set<String> paths,
      Set<String> linkTargets) {
    final Map<String, String> files = new HashMap<>(snapshot.files());
    files.keySet().retainAll(paths);
    return new Snapshot(tree.revision(), files, Map.of());
  }

  @Override
  public synchronized String publish(Target target, Snapshot reviewed, Map<String, String> edits,
      Supplier<GitRemote> writer) {
    if (!snapshot.revision().equals(reviewed.revision())) {
      throw new IllegalStateException("Changed demo revision.");
    }
    final Map<String, String> files = new HashMap<>(snapshot.files());
    files.putAll(edits);
    files.values().removeIf(String::isEmpty);
    snapshot = new Snapshot(UUID.randomUUID().toString(), files, Map.of());
    return snapshot.revision();
  }
}
