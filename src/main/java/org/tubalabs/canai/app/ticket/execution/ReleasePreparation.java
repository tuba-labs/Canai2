package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.persistence.ReleaseReview;
import org.tubalabs.canai.board.ticket.release.CandidateReport;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubRepositoryAccessException;

@Component
@RequiredArgsConstructor
@Slf4j
class ReleasePreparation {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitMerges git;
  private final TicketStageHooks hooks;
  private final CanaiRuntimeDirectory runtime;
  private final BoardProjectTrust trust;

  void run(TicketExecution execution, Path board, TicketDbo ticket) throws IOException {
    final TicketSubState step = ticket.ticketSubState().orElseThrow();
    final List<ReleaseMemberDbo> members = execution.store().releases().members(ticket.id());
    if (step == STEPS.ARCHIVING) {
      new ReleaseArchive(execution, members).finish();
      return;
    }
    final BoardBranches branches = settings.loadBranches(execution.board());
    try {
      final TicketMergeDbo merge = new TicketMergePlan(execution, board, boards, git).checkpoint();
      final MergeRefs refs = TicketMergePlan.approved(branches,
          ticket.releaseCandidate().orElseThrow(), merge);
      if (step == STEPS.PREPARING_RELEASE) {
        prepare(execution, board, ticket, refs);
      } else if (step == STEPS.RELEASING) {
        execution.store().candidateTests().resumeLegacy(ticket.id());
        new ReleaseReview(execution.store()).whenReady(members, () -> {
          TicketExecution.checkInterrupted();
          execution.owned(() -> null);
          final CandidateReport report = new CandidateReport(
              execution.store().candidateTests().view(ticket.id()));
          git.report(board, boards.publicationRemote(execution.board()), refs, report.approved(),
              report.filename(), report.markdown());
          if (report.approved()) {
            if (refs.targetBranch().startsWith("canai-rc/")) {
              deploy(execution, board, ticket, refs);
            }
            transition(execution, ticket, STEPS.ARCHIVING, "Accepted " + refs.source());
            new ReleaseArchive(execution, members).finish();
          } else {
            execution.owned(() -> execution.store().tickets().saveTicket(ticket.toBuilder()
                .ticketSubState(Optional.empty()).ready(false).status(TicketStatus.DONE)
                .text("Rejected " + refs.source()).build()));
          }
        });
      }
    } catch (final GitCheckoutException | GitHubAppException | TicketOptimisticLockingException e) {
      TicketExecution.checkInterrupted();
      if (execution.ticket().version() != ticket.version()) {
        throw e;
      }
      log.warn("Could not complete release step for {}", ticket.id());
      if (e instanceof BoardProjectTrust.WorkspaceFailure) {
        transition(execution, ticket, step == STEPS.PREPARING_RELEASE
            ? STEPS.PREPARATION_FAILED : STEPS.AWAITING_ACCEPTANCE, e.getMessage());
      } else if (step == STEPS.PREPARING_RELEASE) {
        final String reason = e instanceof GitHubRepositoryAccessException denied
            && denied.reason() == GitHubRepositoryAccessException.Reason.WORKFLOWS
            ? "Grant and approve GitHub App Contents and Workflows write permissions, then retry."
            : "Check the candidate branch, history and push permissions.";
        transition(execution, ticket, STEPS.PREPARATION_FAILED, reason);
      } else {
        transition(execution, ticket, STEPS.AWAITING_ACCEPTANCE,
            "Publication unconfirmed. Review the candidate branch, reports and tags.");
      }
    }
  }

  private Path directory(TicketExecution execution, TicketDbo ticket) {
    return runtime.path().resolve("runs").resolve(execution.board().id())
        .resolve(ticket.id().value()).resolve("candidate");
  }

  private void prepare(TicketExecution execution, Path board, TicketDbo ticket, MergeRefs refs) {
    final Path directory = directory(execution, ticket);
    git.open(board, directory, refs);
    trust.inherit(board, directory);
    git.verify(board, directory, refs, List.of(refs.source()));
    TicketExecution.checkInterrupted();
    execution.owned(() -> null);
    git.candidate(board, boards.publicationRemote(execution.board()), refs);
    transition(execution, ticket, STEPS.AWAITING_ACCEPTANCE, "");
  }

  private void deploy(TicketExecution execution, Path board, TicketDbo ticket, MergeRefs refs) {
    final Path directory = directory(execution, ticket);
    git.open(board, directory, refs);
    trust.inherit(board, directory);
    git.verify(board, directory, refs, List.of(refs.source()));
    final PromptWork work = PromptWork.builder().sourceRef(Optional.of(refs.source()))
        .targetRef(Optional.of(refs.target())).build();
    hooks.run(execution, TicketHook.BEGIN_RELEASE_CANDIDATE, ticket.version(), directory, work);
    TicketExecution.checkInterrupted();
  }

  private void transition(TicketExecution execution, TicketDbo ticket, TicketSubState step,
      String message) {
    execution.owned(() -> execution.store().tickets().saveTicket(ticket.toBuilder()
        .ticketSubState(Optional.of(step)).ready(false).text(message).build()));
  }
}
