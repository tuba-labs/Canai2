package org.tubalabs.canai.integration.git;

import java.util.Optional;

/** Immutable inputs for one integration attempt. A tag identifies a release promotion. */
public record MergeRefs(String sourceBranch, String source, String targetBranch, String target,
                        Optional<String> tag) {
  public MergeRefs {
    if (!GitRefNames.validBranch(sourceBranch) || !GitRefNames.validBranch(targetBranch)
        || sourceBranch.equals(targetBranch) || !validCommit(source) || !validCommit(target)
        || tag.filter(name -> !GitRefNames.validTag(name)).isPresent()) {
      throw new IllegalArgumentException("Invalid merge inputs.");
    }
  }

  public static boolean validCommit(String id) {
    return id != null && id.matches("[0-9a-f]{40}([0-9a-f]{24})?");
  }
}
