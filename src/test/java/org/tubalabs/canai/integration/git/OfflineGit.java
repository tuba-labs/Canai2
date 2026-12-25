package org.tubalabs.canai.integration.git;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.tubalabs.canai.tools.StrictDouble.strict;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;

/** One source repository. Script remote heads separately from the local ticket workspace. */
public final class OfflineGit {
  public final GitMerges merges = strict(GitMerges.class);
  public final GitBranchSync branches = strict(GitBranchSync.class);
  private final CommitGraph graph = new CommitGraph();
  private final OfflineWorkspace local = new OfflineWorkspace(graph);
  public final GitTicketWorkspace workspace = local.workspace;
  private final Map<String, Optional<String>> branchesByName = new HashMap<>();
  private final Map<String, MergeRefs> results = new HashMap<>();
  private Push next = Push.ACCEPT;
  private boolean offline;
  private int pushes;

  public enum Push {
    ACCEPT, REJECT, LOSE_ACK
  }

  public OfflineGit() {
    doAnswer(call -> new GitBranchSync.Heads(tip(call.getArgument(2))))
        .when(branches).refresh(any(), any(), anyString());
    doAnswer(call -> fetch(call.getArgument(2))).when(merges).fetch(any(), any(), anyString());
    doAnswer(call -> graph.includes(call.getArgument(1), call.getArgument(2)))
        .when(merges).includes(any(), anyString(), anyString());
    doAnswer(call -> graph.membership(call.getArgument(1), call.getArgument(2),
        call.getArgument(3), true, false)).when(merges).testing(any(), any(), any(), any());
    doAnswer(call -> {
      final Pin pin = call.getArgument(1);
      return graph.membership(pin.revision(), call.getArgument(2), call.getArgument(3),
          false, pin.testingBase());
    }).when(merges).inspect(any(), any(), any(), any());
    doAnswer(call -> integrated(call.getArgument(1))).when(merges).integrated(any(), any());
    doAnswer(call -> {
      publish(call.getArgument(2), call.getArgument(3));
      return null;
    }).when(merges).publish(any(), any(), any(), any());
    doAnswer(call -> {
      final MergeRefs refs = call.getArgument(2);
      final String result = call.getArgument(3);
      requireResult(refs, result);
      final String current = fetch(refs.targetBranch());
      if (!graph.includes(current, result)) {
        throw GitFailure.PRIOR_PUBLICATION_UNCONFIRMED.mismatch(result, current);
      }
      return null;
    }).when(merges).confirm(any(), any(), any(), any());
  }

  public String commit(String... parents) {
    return graph.commit(parents);
  }

  public void branch(String branch, String head) {
    branchesByName.put(branch, Optional.of(head));
  }

  public void missing(String branch) {
    branchesByName.put(branch, Optional.empty());
  }

  public void offline(boolean value) {
    offline = value;
  }

  public void nextPush(Push outcome) {
    next = outcome;
  }

  public int pushes() {
    return pushes;
  }

  public boolean conflicts(Path directory) {
    return local.conflicts(directory);
  }

  public void edit(GitTicketWorkspace.Checkout checkout) {
    local.edit(checkout);
  }

  public void conflictOnRework() {
    local.conflictOnRework();
  }

  private Optional<String> tip(String branch) {
    if (offline) {
      throw GitFailure.TESTING_FETCH_FAILED.failure();
    }
    if (!branchesByName.containsKey(branch)) {
      throw new AssertionError("Unexpected remote branch " + branch);
    }
    return branchesByName.get(branch);
  }

  private String fetch(String branch) {
    return tip(branch).orElseThrow(GitFailure.TESTING_FETCH_FAILED::failure);
  }

  private String integrated(MergeRefs refs) {
    if (refs.tag().isPresent() || !graph.includes(refs.source(), refs.target())) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    final String result = commit(refs.target(), refs.source());
    results.put(result, refs);
    return result;
  }

  private void requireResult(MergeRefs refs, String result) {
    if (!refs.equals(results.get(result))) {
      throw GitFailure.MERGE_PARENTS.failure();
    }
  }

  private void publish(MergeRefs refs, String result) {
    requireResult(refs, result);
    if (offline) {
      throw GitFailure.REMOTE_READ_FAILED.failure();
    }
    final String current = tip(refs.targetBranch())
        .orElseThrow(() -> GitFailure.TARGET_MISSING.mismatch(refs.target(), null));
    if (graph.includes(current, result)) {
      return;
    }
    if (!current.equals(refs.target())) {
      throw GitFailure.TARGET_CHANGED.mismatch(refs.target(), current);
    }
    pushes++;
    final Push outcome = next;
    next = Push.ACCEPT;
    if (outcome == Push.REJECT) {
      throw GitFailure.PUSH_FAILED.mismatch(result, current);
    }
    branch(refs.targetBranch(), result);
    if (outcome == Push.LOSE_ACK) {
      throw GitFailure.PUBLICATION_UNCONFIRMED.mismatch(result, null);
    }
  }
}
