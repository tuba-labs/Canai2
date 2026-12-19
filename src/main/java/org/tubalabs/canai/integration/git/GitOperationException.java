package org.tubalabs.canai.integration.git;

import java.util.Optional;
import lombok.Getter;
import lombok.experimental.Accessors;

/** Carries selected evidence across the Git adapter boundary without exposing command output. */
@Getter
@Accessors(fluent = true)
public final class GitOperationException extends GitCheckoutException {
  private final GitFailure failure;
  private final Optional<String> expectedRevision;
  private final Optional<String> observedRevision;

  GitOperationException(GitFailure failure, String expected, String observed, Throwable cause) {
    super(failure.observed(), cause);
    this.failure = failure;
    expectedRevision = Optional.ofNullable(expected).filter(MergeRefs::validCommit);
    observedRevision = Optional.ofNullable(observed).filter(MergeRefs::validCommit);
  }
}
