package org.tubalabs.canai.integration.node;

import java.nio.file.Path;

/** A trusted Node executable and npm's JavaScript entry point, independent of shell wrappers. */
public record NodeTools(Path executable, Path npmCli) {
  public NodeTools {
    if (!executable.isAbsolute() || !npmCli.isAbsolute()
        || !npmCli.endsWith("npm/bin/npm-cli.js")) {
      throw new IllegalArgumentException("Expected absolute Node and npm paths.");
    }
  }
}
