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
import org.tubalabs.canai.app.ticket.execution.ReleaseStart;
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
  private final ReleaseStart releases;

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
        "canai-rc/" + draft.candidateId().value(), draft.suggestedTag());
    return ReleaseCandidatePage.newTicket(board, session, form, draft, HttpStatus.OK, store)
        .addObject("commitUnavailable", !source.isEmpty() && commit.isEmpty());
  }

  @GetMapping("/release-candidate/review")
  ModelAndView review(@PathVariable String id, @RequestParam Optional<String> candidate)
      throws IOException {
    final BoardBaseDbo board = board(id);
    final TicketGitRepoStorage store = tickets.display(board);
    final ModelAndView page = new ModelAndView("fragments/tickets :: releasePanel")
        .addObject("board", board);
    return candidate.filter(key -> !key.isBlank()).map(key ->
        ReleaseCandidatePage.captured(page, store, TicketController.parseTicketId(key)))
        .orElseGet(() -> ReleaseCandidatePage.pending(page, store));
  }

  @PostMapping("/release-candidate")
  ModelAndView register(@PathVariable String id, @RequestParam UUID draftKey,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      @RequestParam(defaultValue = "false") boolean start,
      @ModelAttribute("releaseForm") ReleaseCandidateForm form, BindingResult binding,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen the Release Candidate form.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = board(id);
    final ReleaseCandidateDraft draft = ReleaseCandidateDraft.require(session, id, draftKey);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    if (draft.sourceBranch().isEmpty()) {
      return ReleaseCandidatePage.newTicket(board, session, form, draft,
          HttpStatus.CONFLICT, store);
    }
    final Optional<ReleaseCandidate> release = form.validate(draft.sourceBranch(), binding);
    if (release.isEmpty()) {
      return ReleaseCandidatePage.newTicket(board, session, form, draft,
          HttpStatus.BAD_REQUEST, store);
    }
    try {
      final BoardSettingsDbo defaults = settings.loadTicketDefaults(board);
      final Optional<EngineChoice> design = defaults.suggestedDesignEngine()
          .filter(engine -> engine.harness() != null);
      final Optional<EngineChoice> implementation = defaults.suggestedImplementationEngine()
          .filter(engine -> engine.harness() != null);
      if (design.isEmpty() || implementation.isEmpty()) {
        return ReleaseCandidatePage.newTicket(board, session, form, draft,
            HttpStatus.CONFLICT, store)
            .addObject("ticketError", "Set the ticket engine defaults in Board settings.");
      }
      final TicketDraft fields = TicketDraft.release(release.orElseThrow(), draft.candidateId(),
          draft.openedAt(), design.orElseThrow(), implementation.orElseThrow());
      if (start && !matchesBranches(board, release.orElseThrow())) {
        return ReleaseCandidatePage.newTicket(board, session, form, draft,
            HttpStatus.CONFLICT, store)
            .addObject("ticketError", "Use the current testing branch. "
                + "Check Board settings and reopen this form.");
      }
      final TicketId registered;
      if (start) {
        registered = releases.start(board, store, release.orElseThrow(), () -> {
          final TicketId key = draft.register(() -> store.tickets().createTicket(fields).id());
          return store.tickets().find(key).orElseThrow();
        });
      } else {
        registered = draft.register(() -> store.tickets().createTicket(fields).id());
      }
      redirect.addFlashAttribute("registeredTicketId", registered.value());
      return new ModelAndView("redirect:/r/{id}/");
    } catch (final TicketOptimisticLockingException | GitCheckoutException | GitHubAppException e) {
      return ReleaseCandidatePage.newTicket(board, session, form, draft,
          HttpStatus.CONFLICT, store)
          .addObject("ticketError", startError(e));
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not register a release candidate on board {}", board.id(), e);
      return ReleaseCandidatePage.newTicket(board, session, form, draft,
          HttpStatus.INTERNAL_SERVER_ERROR, store)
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
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketService service = store.tickets();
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
        return ReleaseCandidatePage.existing(board, session, ticket, form,
            HttpStatus.BAD_REQUEST, store)
            .addObject("exchangeCount", store.prompts().history(key).size());
      }
      service.editReleaseCandidate(key, version, release.orElseThrow());
      redirect.addFlashAttribute("ticketSaved", true);
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError",
          "The ticket changed before your edits could be saved. Review the current ticket.");
    } catch (final TicketStorageException e) {
      log.error("Could not edit release candidate {} on board {}", key, board.id(), e);
      return ReleaseCandidatePage.existing(board, session, ticket, form,
          HttpStatus.INTERNAL_SERVER_ERROR, store)
          .addObject("ticketError", "Could not save the ticket.")
          .addObject("exchangeCount", store.prompts().history(key).size());
    }
    return detail;
  }

  @PostMapping("/{ticketId}/release-candidate/{decision:start|accept|abandon|retry}")
  String decide(@PathVariable String id, @PathVariable String ticketId,
      @PathVariable String decision, @RequestParam long version,
      @RequestParam(defaultValue = "") String commit,
      @RequestParam(defaultValue = "") String recoveryConfirmation,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the board to review this release.");
    final BoardBaseDbo board = board(id);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId key = TicketController.parseTicketId(ticketId);
    try {
      if ("start".equals(decision)) {
        final ReleaseCandidate release = store.tickets().find(key)
            .flatMap(TicketDbo::releaseCandidate)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!matchesBranches(board, release)) {
          redirect.addFlashAttribute("ticketActionError",
              "This draft does not match the branches in Board settings. Open a new release.");
          return "redirect:/r/{id}/";
        }
        releases.start(board, store, release, () -> store.tickets().find(key)
            .filter(ticket -> ticket.version() == version).orElseThrow(() ->
                new TicketOptimisticLockingException("The release draft changed.")));
      } else if ("retry".equals(decision)) {
        store.releases().retryPreparation(key, version, recoveryConfirmation);
      } else {
        final TicketDbo saved = store.tickets().find(key).orElseThrow();
        if (saved.ticketSubState().filter(TicketStatus.RUNNING.substate()
            .PREPARATION_FAILED::equals).isPresent() && decision.equals("abandon")) {
          store.releases().decide(key, version, false, "");
        } else {
          final boolean approved = store.candidateTests().view(key).decision()
              .orElseThrow(() -> new TicketOptimisticLockingException(
                  "Open the release candidate board to decide.")).kind().name().equals("APPROVE");
          if (!decision.equals("accept")) {
            throw new TicketOptimisticLockingException("Retry the recorded decision.");
          }
          store.releases().decide(key, version, approved, commit, recoveryConfirmation);
        }
      }
      redirect.addFlashAttribute("releaseNotice", switch (decision) {
        case "accept" -> "Retrying publication of the recorded decision.";
        case "retry" -> "Release preparation queued for the saved commit.";
        case "abandon" -> "Candidate preparation canceled.";
        default -> "Release started. Preparing the selected testing commit.";
      });
      return "redirect:/r/{id}/";
    } catch (final TicketOptimisticLockingException | GitCheckoutException | GitHubAppException e) {
      redirect.addFlashAttribute("ticketActionError", startError(e));
      return "redirect:/r/{id}/";
    }
  }

  private String startError(RuntimeException failure) {
    if (failure instanceof TicketOptimisticLockingException) {
      return failure.getMessage();
    }
    log.warn("Could not capture the release commit", failure);
    return "Could not read the release branches. Check repository access and branch settings.";
  }

  private boolean matchesBranches(BoardBaseDbo board, ReleaseCandidate release) throws IOException {
    final BoardBranches branches = settings.loadBranches(board);
    return branches.testingBranch().filter(release.sourceBranch()::equals).isPresent();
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
}
