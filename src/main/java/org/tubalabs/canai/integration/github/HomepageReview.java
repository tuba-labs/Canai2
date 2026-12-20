package org.tubalabs.canai.integration.github;

import java.util.List;

public record HomepageReview(String repository, String branch, String revision,
                             List<File> files) {
  public record File(String path, Change change) {
  }

  public enum Change {
    CREATE, OVERWRITE, IDENTICAL
  }
}
