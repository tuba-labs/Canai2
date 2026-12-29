package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.TicketTemplates;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.InvalidPrerequisite;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Children;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.recovery.RecoveryDraft;
import org.tubalabs.canai.board.ticket.recovery.RecoveryRequest;
import org.tubalabs.canai.board.ticket.template.TemplateText;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.http.FormError;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.ticket.TicketRegistrationPage.Choices;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.git.GitCheckoutException;

@Controller
@RequestMapping("/r/{id}/tickets")
@RequiredArgsConstructor
@Slf4j
class TicketRegistrationController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final TicketRegistrationPage page;
  private final HarnessRegistry harnesses;
  private final TicketSuggestionPage suggestions;
  private final TicketTemplates templates;
  private final DependencyGate dependencies;

  @PostMapping("/{ticketId}/refresh")
  String refresh(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @RequestParam("version") long version, @RequestParam("revision") UUID revision,
      @RequestParam("ticketToken") String token,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen the ticket.");
    final BoardBaseDbo board = findBoard(id);
    try {
      dependencies.refresh(board, tickets.forBoard(board), TicketController.parseTicketId(ticketId),
          version, revision);
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError", e.getMessage());
    } catch (final GitCheckoutException e) {
      log.warn("Could not refresh ticket {}", ticketId, e);
      redirect.addFlashAttribute("ticketActionError",
          "Check the preserved workspace for uncommitted changes, conflicts or moved refs.");
    }
    return "redirect:/r/{id}/tickets/{ticketId}";
  }

  @InitBinder({"form", "source"})
  void registrationBinding(WebDataBinder binder) {
    binder.setDeclarativeBinding(true);
  }

  @GetMapping(value = "/new", params = "installCodebase")
  ModelAndView installCodebase(@PathVariable String id, @RequestParam String installCodebase,
      HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final boolean yolo = "yolo".equals(installCodebase);
    if (yolo) {
      if (!page.yoloEnabled(board)) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN);
      }
    } else if (!"maintenance".equals(installCodebase)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    final Choices choices = page.choices(board);
    return page.render(board, session, TicketRegistrationForm.installCodebase(choices, yolo),
        choices, HttpStatus.OK);
  }

  @GetMapping(value = "/new", params = "followUp")
  ModelAndView followUp(@PathVariable String id, @RequestParam String followUp,
      HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final TicketId key = TicketController.parseTicketId(followUp);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final String description;
    try {
      description = store.readSnapshot(key, () -> followUpDescription(store, key));
    } catch (final NoSuchElementException missing) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket", missing);
    }
    final Choices choices = page.choices(board);
    final TicketRegistrationForm form = TicketRegistrationForm.empty(choices).toBuilder()
        .description(description).see(List.of(key.value())).build();
    return page.render(board, session, form, choices, HttpStatus.OK);
  }

  private static String followUpDescription(TicketGitRepoStorage store, TicketId key) {
    final TicketMetadata original = store.metadata(key);
    if (original.status() != TicketStatus.DONE) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    final int iteration = original.responseVersion();
    return store.tested(key, iteration)
        .filter(merge -> merge.publicationIteration().orElse(iteration) == iteration)
        .filter(merge -> merge.inputs().filter(refs -> refs.tag().isEmpty()).isPresent())
        .flatMap(TicketMergeDbo::verified)
        .map(commit -> "Follow-up to commit " + commit + ".").orElse("");
  }

  @GetMapping("/new")
  ModelAndView form(@PathVariable("id") String id,
      @ModelAttribute("source") TicketSuggestionSource source,
      @RequestParam Optional<Boolean> ready, @RequestParam Optional<Boolean> skipDesign,
      @RequestParam Optional<Boolean> aiTests, @RequestParam Optional<UUID> template,
      Model model,
      @RequestParam(required = false) String recovery, HttpSession session)
      throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    if (source.present()) {
      return suggestions.open(board, source, ready, skipDesign, aiTests, model, session);
    }
    final Choices choices = page.choices(board);
    if (recovery == null && template.isPresent()) {
      try {
        final TicketTemplate saved = templates.available(board, template.get());
        final TemplateText patterns = TemplateText.from(saved);
        final List<String> names = patterns.names();
        final TemplateText text;
        if (model.getAttribute("templateInput") instanceof TemplateInput input
            && input.revision().equals(saved.fields().revision())) {
          text = patterns.fill(input.values());
        } else if (!names.isEmpty()) {
          return new ModelAndView("board/ticket/template-input").addObject("board", board)
              .addObject("template", saved.fields()).addObject("names", names)
              .addObject("ticketToken", FormToken.forSession(session));
        } else {
          text = patterns;
        }
        return page.render(board, session, TemplateFields.apply(saved, text, choices), choices,
            HttpStatus.OK).addObject("goalRows", text.goals().stream()
                .map(goal -> new TicketGoalEdit(Optional.empty(), goal)).toList());
      } catch (final IllegalArgumentException invalid) {
        return new ModelAndView("redirect:/r/{id}/ticket-templates?template=" + template.get()
            + "&unavailable=true");
      }
    }
    if (recovery == null) {
      return page.render(board, session, TicketRegistrationForm.empty(choices), choices,
          HttpStatus.OK);
    }
    final RecoveryDraft draft = recoveryDraft(board, recovery);
    return page.render(board, session, TicketRegistrationForm.recovery(draft, choices),
        choices, HttpStatus.OK).addObject("recoveryDraft", draft)
        .addObject("goalRows", draft.goals().stream()
            .map(text -> new TicketGoalEdit(Optional.empty(), text)).toList());
  }

  private record TemplateInput(UUID revision, Map<String, String> values) {
  }

  @PostMapping("/new/template")
  ModelAndView fill(@PathVariable String id, @RequestParam UUID template,
      @RequestParam UUID revision, @RequestParam(defaultValue = "") String ticketToken,
      @RequestParam Map<String, String> fields, HttpSession session, Principal user,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Reopen the template.");
    final Map<String, String> values = new HashMap<>();
    fields.forEach((name, value) -> {
      if (name.startsWith("value.")) {
        values.put(name.substring("value.".length()), value);
      }
    });
    final TemplateInput input = new TemplateInput(revision, values);
    if ("true".equals(fields.get("register"))) {
      if (!startup.ready()) {
        return new ModelAndView("redirect:/setup");
      }
      return registerTemplate(findBoard(id), template, input, user, redirect);
    }
    redirect.addFlashAttribute("templateInput", input);
    return new ModelAndView("redirect:/r/{id}/tickets/new?template=" + template
        + "&draft=" + UUID.randomUUID());
  }

  private ModelAndView registerTemplate(BoardBaseDbo board, UUID template, TemplateInput input,
      Principal user, RedirectAttributes redirect) throws IOException {
    final TicketTemplate saved;
    try {
      saved = templates.available(board, template);
    } catch (final IllegalArgumentException unavailable) {
      return FormError.fragment(HttpStatus.CONFLICT, unavailable.getMessage());
    }
    if (!saved.fields().revision().equals(input.revision())) {
      return FormError.fragment(HttpStatus.CONFLICT,
          "The template changed. Reopen it before registering.");
    }
    final Choices choices = page.choices(board);
    if (choices.defaults().isEmpty()) {
      return FormError.fragment(HttpStatus.SERVICE_UNAVAILABLE, "Could not load ticket defaults.");
    }
    final TemplateText patterns = TemplateText.from(saved);
    final TemplateText text = patterns.fill(input.values());
    final TicketRegistrationForm form = TemplateFields.apply(saved, text, choices);
    final BindingResult binding = new BeanPropertyBindingResult(form, "form");
    validateCategories(form, choices, binding);
    final Optional<TicketDraft> draft = form.draft(binding, harnesses, choices.design(),
        choices.implementation(), "", false);
    if (binding.hasFieldErrors("title")) {
      return patterns.firstTitleField().map(name -> FormError.fragment(HttpStatus.BAD_REQUEST,
          "Enter values that give the ticket a one-line title of 1 to "
              + TicketFields.TITLE_MAX_LENGTH + " characters.").addObject("field", "value." + name))
          .orElseGet(() -> FormError.fragment(HttpStatus.BAD_REQUEST,
              "Open the ticket editor to enter a title before registering."));
    }
    final TicketRegistrationChildren children = new TicketRegistrationChildren(
        TicketRegistrationChildren.goals(text.goals().toArray(String[]::new), null),
        List.of(), Set.of());
    if (children.hasMissingReferences(form.description())) {
      return FormError.fragment(HttpStatus.BAD_REQUEST,
          "Open the ticket editor to attach the referenced files or remove their references.");
    }
    if (draft.isEmpty()) {
      return FormError.fragment(HttpStatus.BAD_REQUEST,
          "Open the ticket editor to complete the required fields before registering.");
    }
    return registerDirectly(board, draft.get(), form.categoryIds(), children, user, redirect);
  }

  private RecoveryDraft recoveryDraft(BoardBaseDbo board, String reference) throws IOException {
    try {
      return RecoveryDraft.open(tickets.forBoard(board), RecoveryRequest.parse(reference));
    } catch (final IllegalArgumentException | NoSuchElementException error) {
      throw new TicketOptimisticLockingException("Invalid recovery request.", error);
    }
  }

  @ExceptionHandler(TicketOptimisticLockingException.class)
  ModelAndView staleRecovery() {
    return new ModelAndView("fragments/tickets :: actionError", HttpStatus.CONFLICT)
        .addObject("ticketActionError", "The failure or recovery changed. Reopen the original"
            + " ticket to review its current recovery link.");
  }

  @PostMapping("/quick")
  ModelAndView quickRegister(@PathVariable String id, @RequestParam String title,
      @RequestParam String ticketType, @RequestParam(defaultValue = "") String ticketToken,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> attachments,
      HttpSession session, Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Reopen the board.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final Optional<BoardSettingsDbo> preferences = page.defaults(board);
    if (preferences.isEmpty()) {
      return quickError(HttpStatus.SERVICE_UNAVAILABLE, "Could not load ticket defaults.");
    }
    final BoardSettingsDbo defaults = preferences.get();
    if (!defaults.quickRegister() || ("YOLO".equals(ticketType) && !page.yoloEnabled(board))) {
      return quickError(HttpStatus.CONFLICT,
          "This shortcut is no longer available. Refresh the board.");
    }
    final TicketRegistrationForm form = TicketRegistrationForm.quick(title, ticketType, defaults);
    final BindingResult binding = new BeanPropertyBindingResult(form, "form");
    final Optional<TicketDraft> draft = form.draft(binding, harnesses,
        defaults.suggestedDesignEngine(), defaults.suggestedImplementationEngine(), "", false);
    if (draft.isEmpty()) {
      if (binding.hasFieldErrors("title")) {
        return FormError.fragment(HttpStatus.BAD_REQUEST, "Enter a title on one line.")
            .addObject("field", "title");
      }
      return quickError(HttpStatus.BAD_REQUEST, binding.hasFieldErrors("ticketType")
          ? "Choose a ticket type." : "Use Create Ticket to choose compatible engines.");
    }
    final TicketRegistrationChildren children = new TicketRegistrationChildren(List.of(),
        TicketRegistrationChildren.uploads(attachments, null), Set.of());
    if (children.hasMissingReferences(form.description())) {
      return FormError.fragment(HttpStatus.BAD_REQUEST,
          "Remove the attachment references or use Create Ticket to attach the files.")
          .addObject("field", "title");
    }
    return registerDirectly(board, draft.get(), List.of(), children, user, redirect);
  }

  private ModelAndView registerDirectly(BoardBaseDbo board, TicketDraft draft,
      List<String> categories, TicketRegistrationChildren children, Principal user,
      RedirectAttributes redirect) {
    try {
      final TicketDbo ticket = tickets.forBoard(board).register(draft, categories,
          children.goalTexts(), children.uploads(), user == null ? "System" : user.getName());
      redirect.addFlashAttribute("registeredTicketId", ticket.id().value());
      return new ModelAndView("redirect:/r/{id}/");
    } catch (final IllegalArgumentException e) {
      return FormError.invalid(e);
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not register ticket on board {}", board.id(), e);
      return quickError(HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not register the ticket. Check the board before retrying.");
    }
  }

  private static ModelAndView quickError(HttpStatus status, String message) {
    return new ModelAndView("fragments/tickets :: actionError", status)
        .addObject("ticketActionError", message);
  }

  @PostMapping({"", "/{ticketId}/edit"})
  ModelAndView register(
      @PathVariable("id") String id,
      @PathVariable(name = "ticketId", required = false) String ticketId,
      @ModelAttribute("form") TicketRegistrationForm form,
      BindingResult binding,
      @ModelAttribute("source") TicketSuggestionSource source,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> attachments,
      @RequestParam(name = "registerAnother", defaultValue = "false") boolean registerAnother,
      @RequestParam(required = false) String recovery,
      @RequestParam(name = "ticketToken", defaultValue = "") String token,
      @RequestParam(name = "version", defaultValue = "0") long version,
      @RequestParam(name = "childrenRevision", defaultValue = "") String childrenRevision,
      @RequestParam(defaultValue = "") List<String> originalSee,
      HttpServletRequest request, HttpSession session, Principal user, Model model,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen the Register ticket form.");
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final TicketId key = ticketId == null ? null : TicketController.parseTicketId(ticketId);
    final Optional<RecoveryRequest> requestFor;
    if (recovery != null) {
      if (key != null || source.present()) {
        return staleRecovery();
      }
      final RecoveryDraft reviewed = recoveryDraft(board, recovery);
      model.addAttribute("recoveryDraft", reviewed);
      requestFor = Optional.of(reviewed.request());
    } else {
      requestFor = Optional.empty();
    }
    final TicketGitRepoStorage editing = key == null ? null : tickets.forBoard(board);
    final Children saved;
    final String savedBranchSuffix;
    if (editing != null) {
      final TicketDbo current = editing.tickets().find(key)
          .filter(ticket -> ticket.type() != TicketType.RELEASE_CANDIDATE)
          .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket"));
      if (editing.batches().pending(key).isPresent()) {
        redirect.addFlashAttribute("ticketActionError", editing.batches().pending(key).get());
        return new ModelAndView("redirect:/r/{id}/tickets/{ticketId}");
      }
      if (current.status() != TicketStatus.TODO) {
        redirect.addFlashAttribute("ticketActionError", "Only To do tickets can be edited.");
        return new ModelAndView("redirect:/r/{id}/tickets/{ticketId}");
      }
      if (current.version() != version) {
        return conflict(redirect);
      }
      saved = editing.children(key);
      if (!saved.revision().equals(childrenRevision)) {
        return conflict(redirect);
      }
      model.addAttribute("originalSee", originalSee);
      model.addAttribute("editorTicket", current);
      model.addAttribute("exchangeCount", editing.prompts().history(key).size());
      model.addAttribute("editorVersion", version);
      model.addAttribute("childrenRevision", childrenRevision);
      model.addAttribute("savedAttachments", saved.attachments());
      savedBranchSuffix = TicketBranchName.suffix(current);
    } else {
      saved = null;
      savedBranchSuffix = "";
    }
    final Choices choices = page.choices(board).withCategories(saved == null ? List.of()
        : saved.categories().stream().map(TicketMemoryCategoryDbo::categoryId).toList());
    final Optional<TicketSuggestionReview> suggestion = key == null && source.present()
        ? Optional.of(suggestions.restore(board, source, model, choices)) : Optional.empty();
    final String[] goals = request.getParameterValues("goals");
    final String[] goalIds = request.getParameterValues("goalIds");
    final TicketRegistrationChildren children;
    try {
      model.addAttribute("goalRows", TicketRegistrationChildren.goals(goals, goalIds));
      children = TicketRegistrationChildren.from(goals, goalIds, attachments,
          request.getParameterValues("attachmentIds"),
          key != null || suggestion.isPresent()
              ? request.getParameterValues("retainedAttachments") : null);
    } catch (final IllegalArgumentException e) {
      return page.render(board, session, form, choices, HttpStatus.BAD_REQUEST)
          .addObject("attachmentError", "Review the goals and select the attachments again.");
    }
    if (suggestion.isPresent()) {
      model.addAttribute("selectedFiles", children.retained());
    } else if (saved != null) {
      model.addAttribute("savedAttachments", saved.attachments().stream()
          .filter(file -> children.retained().contains(file.id())).toList());
    }
    model.addAttribute("reselectAttachments", !children.uploads().isEmpty());
    model.addAttribute("draftAttachments", children.uploads());
    if ("YOLO".equals(form.ticketType()) && editing == null
        && (!page.yoloEnabled(board) || requestFor.isPresent())) {
      binding.rejectValue("ticketType", "disabled");
    }
    final Optional<TicketDraft> draft = form.draft(binding, harnesses, choices.design(),
        choices.implementation(), savedBranchSuffix, false);
    if (!form.categoryIds().isEmpty() && choices.categories().isEmpty()) {
      return page.render(board, session, form, choices, HttpStatus.INTERNAL_SERVER_ERROR);
    }
    validateCategories(form, choices, binding);
    if (children.hasMissingReferences(form.description())) {
      return page.render(board, session, form, choices, HttpStatus.BAD_REQUEST)
          .addObject("attachmentError", "Attach the referenced files or remove their references.");
    }
    if (binding.hasErrors()) {
      return page.render(board, session, form, choices, HttpStatus.BAD_REQUEST);
    }
    try {
      final List<TicketId> see = form.see().stream().map(TicketId::new).toList();
      final List<TicketId> links = form.dependsOn().stream().map(TicketId::new).toList();
      final String userId = user == null ? "System" : user.getName();
      if (editing != null) {
        editing.edit(key, new TicketGitRepoStorage.Edit(version, childrenRevision,
            draft.orElseThrow(), form.categoryIds(), children.goals(), children.uploads(),
            children.retained(), userId, links),
            originalSee.stream().map(TicketId::new).toList(), see);
        redirect.addFlashAttribute("ticketSaved", true);
        return new ModelAndView("redirect:/r/{id}/tickets/{ticketId}");
      }
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final TicketRewriteDraft pending = TicketRewriteDrafts.open(session, id, form.rewriteKey(),
          store.tickets()::newDraftId);
      final TicketId registered;
      if (suggestion.isPresent()) {
        registered = source.register(suggestion.get(), draft.orElseThrow(), form.categoryIds(),
            children, pending, userId, links, see);
        if (!registerAnother) {
          return new ModelAndView("redirect:/r/{id}/tickets/" + registered.value());
        }
      } else {
        final TicketDraft fields = draft.orElseThrow().toBuilder()
            .candidateId(Optional.of(pending.candidate())).build();
        // Keep the same lock order as promotion through the suggestion editor.
        synchronized (store.dependencies()) {
          registered = pending.register(attempts -> store.register(fields, form.categoryIds(),
              children.goalTexts(), children.uploads(), userId, attempts, Optional.empty(), links,
              requestFor, ignored -> {}, see).id());
        }
      }
      if (requestFor.isPresent()) {
        return new ModelAndView("redirect:/r/{id}/tickets/" + registered.value());
      }
      redirect.addFlashAttribute("registeredTicketId", registered.value());
      final String next = registerAnother ? "/tickets/new" : "/";
      return new ModelAndView("redirect:/r/{id}" + next);
    } catch (final TicketOptimisticLockingException e) {
      return requestFor.isPresent() ? staleRecovery() : conflict(redirect);
    } catch (final InvalidPrerequisite e) {
      return page.render(board, session, form, choices, HttpStatus.BAD_REQUEST)
          .addObject("dependencyError", e.getMessage());
    } catch (final IllegalArgumentException e) {
      return page.render(board, session, form, choices, HttpStatus.BAD_REQUEST)
          .addObject("ticketError", e.getMessage());
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not register ticket on board {}", board.id(), e);
      return page.render(board, session, form, choices, HttpStatus.INTERNAL_SERVER_ERROR)
          .addObject("ticketError",
              editing == null ? "Could not register the ticket. Check the board before retrying."
                  : "Could not save the ticket. Check the board before retrying.");
    }
  }

  @ExceptionHandler(InvestigationConflict.class)
  ModelAndView staleSuggestion() {
    return new ModelAndView("fragments/tickets :: actionError", HttpStatus.CONFLICT)
        .addObject("ticketActionError", "Reopen the latest suggestions in the investigation.");
  }

  private static ModelAndView conflict(RedirectAttributes redirect) {
    redirect.addFlashAttribute("ticketActionError",
        "The ticket changed before your edits could be saved. Review the current ticket.");
    return new ModelAndView("redirect:/r/{id}/tickets/{ticketId}");
  }

  private BoardBaseDbo findBoard(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private static void validateCategories(TicketRegistrationForm form, Choices choices,
      BindingResult binding) {
    final Set<String> available = choices.categories().map(Set::copyOf).orElse(Set.of());
    try {
      form.categoryIds().forEach(MemoryCategoryName::require);
      if (!available.containsAll(choices.aliases().selection(form.categoryIds()))) {
        binding.rejectValue("categoryIds", "unknown");
      }
    } catch (final IllegalArgumentException e) {
      binding.rejectValue("categoryIds", "invalid");
    }
  }
}
