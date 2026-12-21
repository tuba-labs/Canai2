package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GitPublicationTest {
  private static final String BEFORE = "1".repeat(40);
  private static final String VERIFIED = "2".repeat(40);
  private static final String OTHER = "3".repeat(40);
  private static final String REF = "\trefs/heads/test";
  private final GitRemote remote = mock(GitRemote.class);
  private final GitPublication publication = new GitPublication(Path.of("fixture"), remote);

  @BeforeEach
  void prepare() {
    when(remote.url()).thenReturn("fixture");
  }

  @Test
  void unknownOutputNeverEntersTheExceptionChain() {
    final GitRemoteException remoteFailure = new GitRemoteException("Authorization: Bearer secret");
    assertThat(remoteFailure.problem()).isEmpty();
    assertThat(remoteFailure).hasMessage("Git remote operation failed.");
    assertThatThrownBy(() -> new LocalGitCommand.Result(2, "secret").require("Inspect"))
        .hasMessageNotContaining("secret");
  }

  @ParameterizedTest
  @CsvSource({
      "refusing to allow a GitHub App to update workflow without `workflows` permission,WORKFLOWS",
      "GH006: Protected branch update failed,PROTECTION",
      "GH013: Repository rule violations found,PROTECTION",
      "Authentication failed,AUTHENTICATION",
      "Permission denied (publickey).,AUTHENTICATION",
      "Write access to repository not granted,ACCESS",
      "Permission to repo denied to app,ACCESS",
      "[rejected] (stale info),COMPETING_UPDATE",
      "non-fast-forward,COMPETING_UPDATE",
      "Could not resolve host,TRANSPORT",
      "Connection reset by peer,TRANSPORT"
  })
  void keepsOnlyKnownRemoteConditions(String message, GitRemoteProblem expected) {
    final String raw = message + "\nAuthorization: Basic secret ENV=value /home/private "
        + "C:\\Users\\private https://user:password@example.test";
    when(remote.run(any(), any(), eq("Read remote refs"))).thenReturn(BEFORE + REF);
    when(remote.run(any(), any(), eq("Publish verified changes")))
        .thenThrow(new GitRemoteException(raw));
    assertThatThrownBy(() -> publication.advance("test", BEFORE, VERIFIED, true))
        .isInstanceOfSatisfying(GitOperationException.class, error -> {
          assertThat(error.failure()).isEqualTo(GitFailure.PUSH_FAILED);
          assertThat(error.expectedRevision()).contains(VERIFIED);
          assertThat(error.observedRevision()).contains(BEFORE);
          assertThat(error.confirmedTargetChange(BEFORE, VERIFIED)).isFalse();
          assertThat(error.getCause()).isInstanceOfSatisfying(GitRemoteException.class,
              cause -> assertThat(cause.problem()).contains(expected));
          assertThat(Throwables.getStackTrace(error))
              .doesNotContain("secret", "private", "password", "Authorization", "ENV=value");
        });
  }

  @Test
  void keepsAdvertisedCompetingRevisionEvenIfTheHistoryFetchFails() {
    when(remote.run(any(), any(), eq("Read remote refs"))).thenReturn(OTHER + REF);
    when(remote.run(any(), any(), eq("Fetch test")))
        .thenThrow(new GitCheckoutException("raw output"));
    assertFailure(GitFailure.TARGET_CHANGED, BEFORE, OTHER);
    verify(remote, never()).run(any(), any(), eq("Publish verified changes"));
  }

  @Test
  void distinguishesLostPushRaceFromRejectedPush() {
    when(remote.run(any(), any(), eq("Read remote refs")))
        .thenReturn(BEFORE + REF, OTHER + REF, BEFORE + REF, BEFORE + REF);
    when(remote.run(any(), any(), eq("Publish verified changes")))
        .thenThrow(new GitCheckoutException("raw output"));
    when(remote.run(any(), any(), eq("Fetch test")))
        .thenThrow(new GitCheckoutException("unavailable history"));
    assertFailure(GitFailure.TARGET_CHANGED_DURING_PUSH, BEFORE, OTHER);
    assertFailure(GitFailure.PUSH_FAILED, VERIFIED, BEFORE);
  }

  @Test
  void distinguishesFailedPreflightFromUnreadableAndMismatchedConfirmation() {
    when(remote.run(any(), any(), eq("Read remote refs")))
        .thenThrow(new GitCheckoutException("remote unavailable"))
        .thenReturn(BEFORE + REF)
        .thenThrow(new GitCheckoutException("remote unavailable"))
        .thenReturn(BEFORE + REF, OTHER + REF);
    when(remote.run(any(), any(), eq("Fetch test")))
        .thenThrow(new GitCheckoutException("unavailable history"));
    assertFailure(GitFailure.REMOTE_READ_FAILED, BEFORE, null);
    assertFailure(GitFailure.PUBLICATION_UNCONFIRMED, VERIFIED, null);
    assertFailure(GitFailure.PUBLICATION_UNCONFIRMED, VERIFIED, OTHER);
  }

  private void assertFailure(GitFailure failure, String expected, String observed) {
    assertThatThrownBy(() -> publication.advance("test", BEFORE, VERIFIED, true))
        .isInstanceOfSatisfying(GitOperationException.class, error -> {
          assertThat(error.failure()).isEqualTo(failure);
          assertThat(error.confirmedTargetChange(BEFORE, VERIFIED)).isFalse();
          assertThat(error.expectedRevision()).contains(expected);
          assertThat(error.observedRevision().orElse(null)).isEqualTo(observed);
        });
  }
}
