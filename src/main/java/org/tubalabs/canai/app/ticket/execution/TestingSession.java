package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Bound to one live execution. No Git paths, branch names or destinations come from the caller. */
record TestingSession(TicketMergePlan plan, BoardSettingsManager settings,
                      DependencyGate dependencies, GitTicketWorkspace git, Path directory,
                      PromptType type, AttemptDiagnostics attempt, BoardBranches branches,
                      ResponseContract contract, List<String> items) {
  TicketExecution execution() {
    return plan.execution();
  }

  TicketDbo current() throws IOException {
    final TicketExecution run = execution();
    final TicketDbo ticket = run.owned(run::ticket);
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    if (ticket.status() != TicketStatus.RUNNING || ticket.releaseCandidate().isPresent()
        || attempt.stage() != (type == PromptType.MICRO_IMPLEMENTATION
            ? steps.MICRO_IMPLEMENTATION : steps.IMPLEMENTING)
        || !ticket.type().implementation()
        || ticket.ticketSubState().filter(attempt.stage()::equals).isEmpty()
        || run.store().promptResponses().find(run.id(), attempt.exchange()).isPresent()
        || !settings.loadBranches(run.board()).equals(branches)) {
      throw GitFailure.BRANCHES_CHANGED.failure();
    }
    return ticket;
  }

  static Optional<TicketMergeDbo> active(TicketExecution execution) {
    final int iteration = execution.ticket().responseVersion() + 1;
    return execution.store().merges().find(execution.id(), TicketMergeDbo.key(execution.id()))
        .filter(saved -> saved.publicationIteration().filter(value -> value == iteration)
            .isPresent());
  }

  private void requireFinished(TicketDbo ticket) {
    if (ticket.type() == TicketType.SEQUENTIAL) {
      final SubtaskProgressDbo state = execution().store().subtasks().progress(ticket.id());
      if (!state.finished() || state.failure().isPresent() || state.pending().isPresent()
          || state.batchStart().isPresent() || contract.sequential()) {
        throw GitFailure.CHECKPOINT_MISSING.failure();
      }
    }
  }

  String refresh() throws IOException {
    final TicketDbo ticket = current();
    requireFinished(ticket);
    final String testing = TicketMergePlan.testingBranch(branches, ticket);
    final String branch = TicketBranchName.forTicket(ticket.metadata());
    final Optional<TicketMergeDbo> saved = active(execution());
    saved.flatMap(TicketMergeDbo::inputs)
        .ifPresent(refs -> TicketMergePlan.checkBranches(branches, ticket, refs));
    final String target = plan.git().fetch(plan.board(), plan.boards().remote(execution().board()),
        testing);
    final Optional<String> published = saved.flatMap(TicketMergeDbo::verified)
        .filter(head -> head.equals(target) || plan.git().includes(plan.board(), target, head));
    if (published.isPresent()) {
      return "PUBLISHED " + published.orElseThrow();
    }
    final Checkout checkout = git.open(plan.board(), directory, branch, target, false);
    final Optional<String> pending = git.pending(directory);
    if (ticket.type() == TicketType.SEQUENTIAL && ticket.responseVersion() == 0
        && saved.isEmpty() && pending.isEmpty()) {
      final SubtaskProgressDbo state = execution().store().subtasks().progress(ticket.id());
      if (state.completed() == 0 || state.head().equals(checkout.base())) {
        return "BLOCKED No completed changes to merge. Leave testing unchanged.";
      }
      if (!checkout.head().equals(state.head())
          && !plan.git().includes(plan.board(), checkout.head(), state.head())) {
        throw GitFailure.SOURCE_CHANGED.failure();
      }
      if (checkout.head().equals(state.head())) {
        git.requireReviewed(checkout);
      }
    }
    final Checkout pinned = new Checkout(directory, branch, attempt.source().orElseThrow(),
        checkout.base(), pending);
    final String source;
    try {
      source = git.publish(plan.board(), pinned, "Implement " + ticket.id().value());
    } catch (final GitOperationException e) {
      // Only a checkout still at its original base can safely start work from scratch.
      if (e.failure() == GitFailure.NO_TICKET_COMMIT && saved.isEmpty() && pending.isEmpty()
          && pinned.head().equals(checkout.base()) && checkout.head().equals(checkout.base())) {
        return "NO_CHANGES Implement the ticket in this checkout, review your edits, "
            + "then call refresh_testing again.";
      }
      throw e;
    }
    final MergeRefs refs = new MergeRefs(branch, source, testing, target, Optional.empty());
    TicketMergePlan.checkBranches(branches, ticket, refs);
    final Checkout updated = new Checkout(directory, branch, source, checkout.base());
    if (!plan.git().includes(plan.board(), source, target)) {
      final Checkout merge = git.rework(plan.board(), updated, refs, target);
      return "INTEGRATING source=" + source + " target=" + merge.reworkTarget().orElseThrow();
    }
    git.requireReviewed(updated);
    if (saved.flatMap(TicketMergeDbo::inputs).filter(refs::equals).isEmpty()) {
      save(ticket, refs);
    }
    return "READY source=" + source + " target=" + target;
  }

  private void save(TicketDbo ticket, MergeRefs refs) {
    final UUID key = TicketMergeDbo.key(ticket.id());
    final TicketMergeDbo checkpoint = new TicketMergeDbo(ticket.id(), key, refs.source(),
        Optional.of(refs), Optional.empty()).toBuilder()
        .publicationIteration(Optional.of(ticket.responseVersion() + 1)).build();
    execution().owned(() -> execution().store().merges().find(ticket.id(), key).isPresent()
        ? execution().store().merges().edit(ticket.id(), key, previous -> checkpoint)
        : execution().store().merges().create(ticket.id(), () -> checkpoint));
  }

  String publish(String source, String target, List<String> reviewed, List<?> goalResults)
      throws IOException {
    final TicketDbo ticket = current();
    requireFinished(ticket);
    if (!contract.permitsPublication(goalResults)) {
      return "REVIEW_REQUIRED Follow the reply schema for goalResults and publication. "
          + "Return unresolved failures for human review without publishing.";
    }
    final TicketMergeDbo saved = active(execution())
        .orElseThrow(GitFailure.CHECKPOINT_MISSING::failure);
    final MergeRefs refs = saved.inputs().filter(input -> input.source().equals(source)
        && input.target().equals(target)).orElseThrow(GitFailure.CHECKPOINT_CHANGED::failure);
    TicketMergePlan.checkBranches(branches, ticket, refs);
    final Checkout checkout = git.open(plan.board(), directory, refs.sourceBranch(), target, false);
    if (!source.equals(checkout.head())) {
      throw GitFailure.SOURCE_CHANGED.failure();
    }
    git.requireReviewed(checkout);
    if (type == PromptType.MICRO_IMPLEMENTATION && (reviewed.isEmpty()
        || !git.changedFiles(plan.board(), target, source).stream().sorted().toList()
        .equals(reviewed.stream().sorted().toList()))) {
      return "REVIEW_REQUIRED Check the complete ticket diff against target or escalate.";
    }
    final String head = saved.verified().orElseGet(() -> verify(saved, refs));
    synchronized (execution().store().dependencies()) {
      if (!dependencies.allows(execution())) {
        return "BLOCKED Check prerequisite commits before retrying.";
      }
      synchronized (execution().store().releases()) {
        current();
        try {
          plan.publish(branches, refs, head, List.of(), false);
        } catch (final GitOperationException e) {
          if (e.confirmedTargetChange(target, head)) {
            return "ADVANCED Refresh testing, integrate and verify again.";
          }
          throw e;
        } catch (final TicketMergePlan.MicroTargetChanged advanced) {
          return "ADVANCED Refresh testing, integrate and verify again.";
        }
      }
    }
    return "PUBLISHED " + head;
  }

  private String verify(TicketMergeDbo saved, MergeRefs refs) {
    final String head = plan.git().integrated(plan.board(), refs);
    execution().owned(() -> execution().store().merges().edit(saved.ticketId(), saved.id(),
        previous -> {
          if (!previous.equals(saved)) {
            throw GitFailure.CHECKPOINT_CHANGED.failure();
          }
          return saved.toBuilder().verified(Optional.of(head)).build();
        }));
    return head;
  }
}
