package org.tubalabs.canai.app.settings;

import org.tubalabs.canai.integration.git.GitRefNames;
import org.tubalabs.canai.integration.git.MergeRefs;

public record ManualTestHookSuccessDbo(String testingBranch, String commit) {
  public ManualTestHookSuccessDbo {
    if (testingBranch == null || !GitRefNames.validBranch(testingBranch)
        || !MergeRefs.validCommit(commit)) {
      throw new IllegalArgumentException("Invalid manual test hook revision.");
    }
  }
}
