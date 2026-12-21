package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

public interface PagesBranch {
  enum Target {
    STANDALONE("gh-pages", "blog-attempt"), INTEGRATED("canai-blog", "integrated-attempt");

    final String ref;
    final String attempt;

    Target(String name, String attempt) {
      this.ref = "refs/heads/" + name;
      this.attempt = "refs/canai/" + attempt;
    }

    public boolean reserved(String name) {
      return ref.equalsIgnoreCase("refs/heads/" + name);
    }
  }

  void initialize(Path directory, GitRemote remote, Map<String, byte[]> empty, boolean hasPosts)
      throws IOException;

  void publish(Path directory, GitRemote remote, Target target, String message,
      Map<String, byte[]> files) throws IOException;

  boolean published(Path directory, GitRemote remote, Target target, String message)
      throws IOException;

  Optional<String> pendingBuild(Path directory);

  void requested(Path directory, String commit);
}
