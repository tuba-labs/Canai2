package org.tubalabs.canai.integration.git;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.tubalabs.canai.tools.StrictDouble.strict;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

final class OfflineWorkspace {
  final GitTicketWorkspace workspace = strict(GitTicketWorkspace.class);
  private final CommitGraph graph;
  private final Map<Path, Checkout> checkouts = new HashMap<>();
  private final Set<Path> dirty = new HashSet<>();
  private final Set<Path> conflicts = new HashSet<>();
  private boolean conflict;

  OfflineWorkspace(CommitGraph graph) {
    this.graph = graph;
    doAnswer(call -> open(call.getArgument(1), call.getArgument(2), call.getArgument(3),
        call.getArgument(4))).when(workspace).open(any(), any(), any(), any(), anyBoolean());
    doAnswer(call -> workspace.open(call.getArgument(0), call.getArgument(1), call.getArgument(2),
        call.getArgument(3), call.getArgument(4))).when(workspace)
        .open(any(), any(), any(), any(), anyBoolean(), any());
    doAnswer(call -> current(call.getArgument(0)).reworkTarget()).when(workspace).pending(any());
    doAnswer(call -> rework(call.getArgument(1), call.getArgument(2), call.getArgument(3)))
        .when(workspace).rework(any(), any(), any(), any());
    doAnswer(call -> publish(call.getArgument(1)))
        .when(workspace).publish(any(), any(), anyString());
    doAnswer(call -> {
      final Checkout checkout = call.getArgument(0);
      verify(checkout);
      if (dirty.contains(checkout.directory()) || checkout.reworkTarget().isPresent()) {
        throw GitFailure.DIRTY_RESULT.failure();
      }
      return null;
    }).when(workspace).requireReviewed(any());
    doAnswer(call -> {
      verify(call.getArgument(1));
      return null;
    }).when(workspace).verifyImplementation(any(), any());
  }

  void conflictOnRework() {
    conflict = true;
  }

  boolean conflicts(Path directory) {
    current(directory);
    return conflicts.contains(directory);
  }

  void edit(Checkout checkout) {
    verify(checkout);
    dirty.add(checkout.directory());
    conflicts.remove(checkout.directory());
  }

  private Checkout current(Path directory) {
    if (!checkouts.containsKey(directory)) {
      throw new AssertionError("Unexpected workspace " + directory);
    }
    return checkouts.get(directory);
  }

  private void verify(Checkout checkout) {
    final Checkout actual = current(checkout.directory());
    if (!actual.head().equals(checkout.head())) {
      throw GitFailure.IMPLEMENTATION_HEAD_CHANGED.mismatch(checkout.head(), actual.head());
    }
    if (!actual.base().equals(checkout.base()) || !actual.branch().equals(checkout.branch())
        || !matchesTarget(actual, checkout)) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
  }

  private boolean matchesTarget(Checkout actual, Checkout pinned) {
    return actual.reworkTarget().equals(pinned.reworkTarget())
        || actual.reworkTarget().isEmpty() && pinned.reworkTarget()
            .filter(target -> graph.includes(actual.head(), target)).isPresent();
  }

  private Checkout open(Path directory, String branch, String base, boolean starting) {
    if (starting && checkouts.containsKey(directory)) {
      throw GitFailure.CHECKOUT_EXISTS.failure();
    }
    final Checkout checkout = checkouts.computeIfAbsent(directory,
        path -> new Checkout(path, branch, base, base));
    if (!branch.equals(checkout.branch())) {
      throw GitFailure.WRONG_BRANCH.failure();
    }
    return checkout.toBuilder().reworkTarget(Optional.empty()).build();
  }

  private Checkout rework(Checkout checkout, MergeRefs previous, String target) {
    final Checkout current = current(checkout.directory());
    if (!current.head().equals(previous.source())
        || !current.branch().equals(previous.sourceBranch())) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    if (current.reworkTarget().isPresent()) {
      return current;
    }
    verify(checkout);
    if (dirty.contains(checkout.directory())) {
      throw GitFailure.REWORK_DIRTY.failure();
    }
    if (graph.includes(target, previous.source())) {
      throw GitFailure.REWORK_ALREADY_MERGED.failure();
    }
    final Checkout merge = checkout.toBuilder().reworkTarget(Optional.of(target)).build();
    if (!graph.includes(checkout.head(), target)) {
      checkouts.put(checkout.directory(), merge);
      if (conflict) {
        conflicts.add(checkout.directory());
        conflict = false;
      }
    }
    return merge;
  }

  private String publish(Checkout pinned) {
    final Path directory = pinned.directory();
    final Checkout checkout = current(directory);
    if (!checkout.branch().equals(pinned.branch()) || !checkout.base().equals(pinned.base())
        || !graph.includes(checkout.head(), pinned.head())
        || !matchesTarget(checkout, pinned)) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    if (conflicts.contains(directory)) {
      throw GitFailure.MERGE_PENDING.failure();
    }
    final String head;
    if (checkout.reworkTarget().isPresent()) {
      head = graph.commit(checkout.head(), checkout.reworkTarget().orElseThrow());
    } else if (dirty.contains(directory)) {
      head = graph.commit(checkout.head());
    } else if (checkout.head().equals(checkout.base())) {
      throw GitFailure.NO_TICKET_COMMIT.failure();
    } else {
      return checkout.head();
    }
    dirty.remove(directory);
    checkouts.put(directory, new Checkout(directory, checkout.branch(), head, checkout.base()));
    return head;
  }
}
