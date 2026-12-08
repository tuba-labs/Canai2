package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestReadiness;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Controller
@RequestMapping("/r/{id}/tickets")
@RequiredArgsConstructor
@Slf4j
class ReleaseCandidateController {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;

  @InitBinder("releaseForm")
  void bind(WebDataBinder binder) {
    binder.setDeclarativeBinding(true);
  }

  @GetMapping("/release-candidate/new")
  ModelAndView form(@PathVariable String id, HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final Instant openedAt = Instant.now();
    final BoardBaseDbo board = board(id);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final BoardBranches branches = settings.loadBranches(board);
    final String source = branches.testingBranch().orElse("");
    final ReleaseCandidateDraft draft = ReleaseCandidateDraft.open(session, id,
        store.tickets().newDraftId(), openedAt, source);
    final String commit = branches.testingBranch().flatMap(branch -> suggestCommit(board, branch))
        .orElse("");
    final ReleaseCandidateForm form = new ReleaseCandidateForm(commit,
        branches.deploymentBranch().orElse(""), draft.suggestedTag());
    return ReleaseCandidatePage.newTicket(board, session, form, draft, HttpStatus.OK)
        .addObject("commitUnavailable", !source.isEmpty() && commit.isEmpty())
        .addObject("pendingManualTests", ManualTestReadiness.pending(store));
  }

  @PostMapping("/release-candidate")
  ModelAndView register(@PathVariable String id, @RequestParam UUID draftKey,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      @ModelAttribute("releaseForm") ReleaseCandidateForm form, BindingResult binding,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen the Release Candidate form.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = board(id);
    final ReleaseCandidateDraft draft = ReleaseCandidateDraft.require(session, id, draftKey);
    if (draft.sourceBranch().isEmpty()) {
      return ReleaseCandidatePage.newTicket(board, session, form, draft, HttpStatus.CONFLICT);
    }
    final Optional<ReleaseCandidate> release = form.validate(draft.sourceBranch(), binding);
    if (release.isEmpty()) {
      return ReleaseCandidatePage.newTicket(board, session, form, draft, HttpStatus.BAD_REQUEST);
    }
    try {
      final BoardSettingsDbo defaults = settings.loadTicketDefaults(board);
      final Optional<EngineChoice> design = defaults.suggestedDesignEngine()
          .filter(engine -> engine.harness() != null);
      final Optional<EngineChoice> implementation = defaults.suggestedImplementationEngine()
          .filter(engine -> engine.harness() != null);
      if (design.isEmpty() || implementation.isEmpty()) {
        return ReleaseCandidatePage.newTicket(board, session, form, draft, HttpStatus.CONFLICT)
            .addObject("ticketError", "Set the ticket engine defaults in Board settings.");
      }
      final TicketDraft fields = TicketDraft.release(release.orElseThrow(), draft.candidateId(),
          draft.openedAt(), design.orElseThrow(), implementation.orElseThrow());
      final TicketService service = ticketService(board);
      final TicketId registered = draft.register(() -> service.createTicket(fields).id());
      redirect.addFlashAttribute("registeredTicketId", registered.value());
      return new ModelAndView("redirect:/r/{id}/");
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not register a release candidate on board {}", board.id(), e);
      return ReleaseCandidatePage.newTicket(board, session, form, draft,
          HttpStatus.INTERNAL_SERVER_ERROR)
          .addObject("ticketError", "Could not register the ticket.");
    }
  }

  @PostMapping("/{ticketId}/release-candidate/edit")
  ModelAndView edit(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      @ModelAttribute("releaseForm") ReleaseCandidateForm form, BindingResult binding,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen the Release Candidate form.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = board(id);
    final TicketService service = ticketService(board);
    final TicketId key = TicketController.parseTicketId(ticketId);
    final TicketDbo ticket = service.find(key)
        .filter(saved -> saved.type() == TicketType.RELEASE_CANDIDATE)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket"));
    final ModelAndView detail = new ModelAndView("redirect:/r/{id}/tickets/{ticketId}");
    try {
      if (ticket.version() != version || ticket.status() != TicketStatus.TODO) {
        throw new TicketOptimisticLockingException("The release candidate changed.");
      }
      final Optional<ReleaseCandidate> release = form.validate(
          ticket.releaseCandidate().orElseThrow().sourceBranch(), binding);
      if (release.isEmpty()) {
        return ReleaseCandidatePage.existing(board, session, ticket, form, HttpStatus.BAD_REQUEST);
      }
      service.editReleaseCandidate(key, version, release.orElseThrow());
      redirect.addFlashAttribute("ticketSaved", true);
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError",
          "The ticket changed before your edits could be saved. Review the current ticket.");
    } catch (final TicketStorageException e) {
      log.error("Could not edit release candidate {} on board {}", key, board.id(), e);
      return ReleaseCandidatePage.existing(board, session, ticket, form,
          HttpStatus.INTERNAL_SERVER_ERROR).addObject("ticketError", "Could not save the ticket.");
    }
    return detail;
  }

  private Optional<String> suggestCommit(BoardBaseDbo board, String branch) {
    try {
      return boards.remoteBranchHead(board, branch).filter(ReleaseCandidate::validCommitId);
    } catch (final GitCheckoutException | GitHubAppException e) {
      log.warn("Could not read the testing branch head for board {}. {}", board.id(),
          e.getMessage());
      return Optional.empty();
    }
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private TicketService ticketService(BoardBaseDbo board) throws IOException {
    return tickets.forBoard(board).tickets();
  }
}
