package org.tubalabs.canai.http.investigation;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.Principal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketTemplates;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamInvestigation;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.investigation.InvestigationRoom.Decision;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.settings.YoloSettingsDbo;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.categories.CategoryEvidence;
import org.tubalabs.canai.board.investigation.CategoryDraft;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.CreationStateDbo;
import org.tubalabs.canai.board.investigation.DreamSnapshot;
import org.tubalabs.canai.board.investigation.InterviewStep;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationMessage;
import org.tubalabs.canai.board.investigation.InvestigationPromotion;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.InvestigationTicket;
import org.tubalabs.canai.board.investigation.KnowledgeDecisionDbo;
import org.tubalabs.canai.board.investigation.TicketCreation;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.memories.CategoryApplication;
import org.tubalabs.canai.board.memories.CategoryDecisionDbo;
import org.tubalabs.canai.board.memories.CategoryDiscussion;
import org.tubalabs.canai.board.memories.CategoryPreview;
import org.tubalabs.canai.board.memories.EntryDecision;
import org.tubalabs.canai.board.memories.InvestigationKnowledge.Target;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.http.BoardBatchResponse;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.investigation.InvestigationBatch.Action;
import org.tubalabs.canai.http.investigation.context.ContextCapture;
import org.tubalabs.canai.http.investigation.context.ContextIndex;
import org.tubalabs.canai.http.investigation.context.ProposalContext;
import org.tubalabs.canai.http.statistics.ReportItem;
import org.tubalabs.canai.http.statistics.SelectionReport;
import org.tubalabs.canai.http.ticket.TicketRegistrationChildren;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;

@Controller
@RequestMapping("/r/{id}/investigations")
@RequiredArgsConstructor
@Slf4j
class InvestigationController {
  private final BoardBaseService boards;
  private final StartupChecks startup;
  private final InvestigationManager investigations;
  private final InvestigationAccess access;
  private final ContextCapture contexts;
  private final ContextIndex index;
  private final InvestigationStream stream;
  private final BoardBatchResponse batches;
  private final LegacyStreams legacy = new LegacyStreams();
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;
  private final BoardMemoryManager memories;
  private final BoardTicketManager tickets;
  private final TicketTemplates templates;
  private final ModelPricingService pricing;

  @ModelAttribute("board")
  BoardBaseDbo board(@PathVariable String id, HttpServletRequest request) throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    if ("POST".equals(request.getMethod())) {
      final String token = Optional.ofNullable(request.getHeader("X-Canai-Token"))
          .orElseGet(() -> request.getParameter("ticketToken"));
      FormToken.require(request.getSession(), token == null ? "" : token,
          "Reload the investigation before making changes.");
    }
    return boards.find(id).orElseThrow();
  }

  @GetMapping("/new")
  String newDraft(HttpServletResponse response) {
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    return draftRedirect();
  }

  @PostMapping
  String create(@ModelAttribute("board") BoardBaseDbo board, @RequestParam Optional<String> ticket)
      throws IOException {
    final String link = ticket.isEmpty() ? "" : "&ticket=" + access.source(board, ticket.get());
    return draftRedirect() + link;
  }

  private String draftRedirect() {
    return "redirect:/r/{id}/investigations/" + UUID.randomUUID() + "?draft=true";
  }

  @GetMapping("/archive")
  ModelAndView archive(@ModelAttribute("board") BoardBaseDbo board) throws IOException {
    return new ModelAndView("board/investigation-archive")
        .addObject("archive", investigations.list(board).stream()
            .filter(entry -> entry.item().archived())
            .toList());
  }

  @PostMapping("/statistics")
  ModelAndView statistics(@ModelAttribute("board") BoardBaseDbo board,
      @RequestParam(defaultValue = "") List<String> selected,
      @RequestParam(defaultValue = "false") boolean download, HttpSession session,
      HttpServletResponse response, RedirectAttributes redirect) {
    final List<InvestigationSelection> checks = InvestigationSelection.parse(selected);
    final ModelAndView back = new ModelAndView("redirect:/r/{id}/");
    if (checks.isEmpty()) {
      return back;
    }
    final InvestigationStatistics statistics =
        new InvestigationStatistics(new TicketCostEstimator(pricing));
    final List<ReportItem> items = new ArrayList<>();
    try {
      for (final InvestigationSelection check : checks) {
        items.add(statistics.item(access.room(board, check.id()).history(check.revision())));
      }
    } catch (final InvestigationConflict | NoSuchElementException e) {
      redirect.addFlashAttribute("ticketActionError",
          "The investigation selection changed. Select investigations again to view statistics.");
      return back;
    } catch (final IOException e) {
      log.warn("Could not read investigation statistics for board {}", board.id(), e);
      redirect.addFlashAttribute("ticketActionError",
          "Could not read statistics for all selected investigations. Check the application log.");
      return back;
    }
    final ModelAndView view = new ModelAndView(download ? "board/statistics-report"
        : "board/statistics").addObject("investigation", true)
        .addObject("report", SelectionReport.from(items, OffsetDateTime.now(ZoneOffset.UTC)));
    if (download) {
      response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
          "attachment; filename=\"investigation-statistics.html\"");
    } else {
      view.addObject("ticketToken", FormToken.forSession(session));
      view.addObject("checks", checks.stream()
          .map(check -> check.id() + ":" + check.revision()).toList());
    }
    return view;
  }

  @PostMapping("/archive")
  String archiveSelected(@ModelAttribute("board") BoardBaseDbo board,
      @RequestParam(defaultValue = "") List<String> selected, @RequestHeader HttpHeaders headers,
      HttpServletResponse response, RedirectAttributes redirect) {
    final InvestigationBatch batch = new InvestigationBatch(board, access, selected, Action.ARCHIVE);
    return batches.send(board.id(), headers, response, redirect, batch::run);
  }

  @PostMapping("/trash")
  String trashSelected(@ModelAttribute("board") BoardBaseDbo board,
      @RequestParam(defaultValue = "") List<String> selected, @RequestHeader HttpHeaders headers,
      HttpServletResponse response, RedirectAttributes redirect) {
    final InvestigationBatch batch = new InvestigationBatch(board, access, selected, Action.TRASH);
    return batches.send(board.id(), headers, response, redirect, batch::run);
  }

  @PostMapping(value = "/{key}", params = "proposalDraft=true")
  ModelAndView proposalDraft(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam UUID proposal, @ModelAttribute ProposalContext edit, HttpSession session)
      throws IOException {
    memories.requireEnabled(board);
    if (access.exists(board, key)) {
      throw new InvestigationConflict("Open a fresh proposal investigation.");
    }
    final MemoryReview review = memories.suggestionsForBoard(board).pending().stream()
        .filter(item -> item.suggestion().id().equals(proposal)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("This proposal is no longer pending."));
    final Optional<String> ticket = access.origin(board, review.suggestion().ticket());
    return chat(board, key, false, true, ticket, Optional.empty(), Optional.empty(), session)
        .addObject("sourceProposal", review.canSplit() ? review : null)
        .addObject("proposalSnapshot", edit.snapshot(review));
  }

  @PostMapping(value = "/{key}", params = "draft=true")
  ModelAndView categoryDraft(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String category, @RequestParam String instructions, @RequestParam String color,
      @RequestParam(defaultValue = "false") boolean noColor, @RequestParam Optional<UUID> categoryId,
      HttpSession session) throws IOException {
    final CategoryDraft draft = category(board, category, instructions, noColor ? "" : color,
        categoryId);
    if (access.exists(board, key)) {
      throw new InvestigationConflict("Open a fresh category investigation.");
    }
    return chat(board, key, false, true, Optional.empty(), Optional.empty(), Optional.empty(),
        session)
        .addObject("sourceCategory", draft).addObject("categoryLabel", draft.name());
  }

  private CategoryDraft category(BoardBaseDbo board, String name, String instructions, String color,
      Optional<UUID> expected) throws IOException {
    final MemoryService catalog = memories.forBoard(board);
    synchronized (catalog) {
      if (!catalog.listCategories().contains(name)) {
        throw new IllegalArgumentException("Reopen the category editor. This category changed.");
      }
      expected.ifPresent(id -> catalog.aliases().requireCurrent(name, id));
      return new CategoryDraft(name, instructions, color,
          catalog.aliases().primary(name).orElseThrow());
    }
  }

  @GetMapping("/{key}/context-index")
  @ResponseBody
  ResponseEntity<ContextIndex.Snapshot> contextIndex(@ModelAttribute("board") BoardBaseDbo board)
      throws IOException {
    return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
        .body(index.prepare(board));
  }

  @GetMapping("/{key}")
  ModelAndView chat(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam(defaultValue = "false") boolean sequential,
      @RequestParam(defaultValue = "false") boolean draft, @RequestParam Optional<String> ticket,
      @RequestParam Optional<UUID> dreamRun, @RequestParam Optional<UUID> dreamReview,
      HttpSession session) throws IOException {
    final boolean unsaved = draft && !access.exists(board, key);
    final Conversation chat = unsaved ? new Conversation(InvestigationDbo.draft(key), List.of())
        : access.room(board, key).read();
    final TicketId source = unsaved && ticket.isPresent() ? access.source(board, ticket.get())
        : chat.header().sourceTicket().orElse(null);
    final Optional<DreamInvestigation> finding = unsaved
        ? access.dream(board, dreamRun, dreamReview, ticket) : Optional.empty();
    final Optional<DreamSnapshot.Label> dream = finding.map(DreamInvestigation::label)
        .or(chat.header()::sourceDream);
    final BoardSettingsDbo defaults = ticketDefaults(board);
    final YoloSettingsDbo policy = yoloPolicy(board);
    final Optional<UUID> proposal = chat.sourceProposal();
    final MemoryReview review = proposal.isEmpty() || chat.header().privateChat()
        || chat.header().archived() || defaults.knowledgeDisabled() ? null
        : memories.suggestionsForBoard(board).pending().stream().filter(MemoryReview::canSplit)
            .filter(item -> item.suggestion().id().equals(proposal.get())).findFirst().orElse(null);
    return new ModelAndView("board/investigation")
        .addObject("sourceProposal", review)
        .addObject("yolo", policy)
        .addObject("windowsJobs", CodexHarness.usesWindowsJobs())
        .addObject("draft", unsaved)
        .addObject("openingQuestion", unsaved && sequential ? SubtaskList.QUESTION : null)
        .addObject("canAddContext", unsaved && (source == null || !tickets.forBoard(board)
            .isYolo(source)))
        .addObject("sourceTicket", source)
        .addObject("sourceCategory", chat.header().sourceCategory().orElse(null))
        .addObject("categoryLabel", chat.header().sourceCategory()
            .map(sourceDraft -> sourceDraft.label(memories.aliases(board))).orElse(""))
        .addObject("sourceDream", dream.orElse(null))
        .addObject("regression", finding.filter(item -> item.review().state() == State.REGRESSION)
            .orElse(null))
        .addObject("chat", chat.header())
        .addObject("categories", chat.header().yolo() ? List.of() : categories(board))
        .addObject("answerCount", chat.turns().stream()
            .filter(turn -> turn.message().kind() == Kind.CHAT && !turn.answer().isEmpty())
            .count())
        .addObject("ticketOrder", TicketOrderForm.from(defaults))
        .addObject("ticketTemplates", chat.header().yolo() ? List.of() : templates.list(board))
        .addObject("harnesses", harnesses.all())
        .addObject("modelsByHarness", harnesses.modelsByHarness())
        .addObject("ticketDefaults", defaults)
        .addObject("engine", chat.turns().isEmpty() ? engine(defaults).orElse(null) : null)
        .addObject("proposalPriority", InvestigationPromotion.PRIORITY)
        .addObject("titleMaxLength", TicketFields.TITLE_MAX_LENGTH)
        .addObject("ticketToken", FormToken.forSession(session));
  }

  private YoloSettingsDbo yoloPolicy(BoardBaseDbo board) {
    try {
      return settings.yolo(board);
    } catch (final IOException unavailable) {
      log.warn("YOLO settings unavailable for board {}", board.id());
      return new YoloSettingsDbo(board.gitPath(), false, true);
    }
  }

  private List<String> categories(BoardBaseDbo board) {
    try {
      return memories.forBoard(board).listCategories();
    } catch (final IOException | UncheckedIOException failure) {
      log.warn("Could not load investigation categories for board {}", board.id(), failure);
      return List.of();
    }
  }

  private Optional<InvestigationEngine> engine(BoardSettingsDbo defaults) {
    return defaults.suggestedInvestigationEngine().filter(choice -> choice.harness() != null)
        .map(choice -> InvestigationEngine.from(choice, harnesses));
  }

  private BoardSettingsDbo ticketDefaults(BoardBaseDbo board) {
    try {
      return settings.loadTicketDefaults(board);
    } catch (final IOException | IllegalStateException e) {
      log.warn("Could not load ticket defaults for board {}", board.id(), e);
      return BoardSettingsDbo.builder().build();
    }
  }

  @GetMapping(value = "/{key}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  SseEmitter events(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      HttpServletRequest request) throws IOException, InterruptedException {
    return stream.open(access.feed(board, key), legacy.forRequest(request));
  }

  private static void validateUploads(List<MultipartFile> attachments) {
    if (attachments != null && (attachments.size() > 20
        || attachments.stream().mapToLong(MultipartFile::getSize).sum() > 50L * 1024 * 1024)) {
      throw new IllegalArgumentException("Attach up to 20 files totaling at most 50 MB.");
    }
  }

  @GetMapping("/{key}/provider/{link}")
  ResponseEntity<Void> provider(@ModelAttribute("board") BoardBaseDbo board,
      @PathVariable UUID key, @PathVariable UUID link) throws IOException {
    final InvestigationRoom room = access.room(board, key);
    room.read();
    return ResponseEntity.status(HttpStatus.FOUND)
        .location(room.providerLink(link).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.GONE, "Temporary download expired.")))
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header("Referrer-Policy", "no-referrer").build();
  }

  enum ToolDecision {
    ALLOW_ONCE, DECLINE
  }

  @PostMapping("/{key}/permission")
  ResponseEntity<Void> permission(@ModelAttribute("board") BoardBaseDbo board,
      @PathVariable UUID key, @RequestParam UUID request, @RequestParam ToolDecision decision)
      throws IOException {
    access.room(board, key).decideTool(request, decision == ToolDecision.ALLOW_ONCE);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{key}/steer")
  ResponseEntity<String> steer(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision, @RequestParam UUID submission,
      @RequestParam(defaultValue = "") String text,
      @RequestParam(required = false) List<MultipartFile> attachments,
      @RequestParam(required = false) String[] attachmentIds) throws IOException {
    validateUploads(attachments);
    return switch (access.room(board, key).steer(revision, submission, text,
        TicketRegistrationChildren.uploads(attachments, attachmentIds))) {
      case ACCEPTED -> ResponseEntity.accepted().build();
      case UNCONFIRMED -> ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
      case UNSUPPORTED -> ResponseEntity.unprocessableEntity()
          .body("This engine does not support live input. Your message was not sent.");
      case REJECTED -> ResponseEntity.status(HttpStatus.CONFLICT)
          .body("The engine rejected this message. Check the current attempt.");
    };
  }

  @PostMapping("/{key}/messages")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void send(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision, @RequestParam(defaultValue = "CHAT") Kind kind,
      @ModelAttribute TicketOrderForm order,
      @RequestParam Optional<UUID> template,
      @RequestParam Optional<InterviewStep> interview,
      @RequestParam MultiValueMap<String, String> fields,
      @RequestParam(defaultValue = "") String text,
      @RequestParam Optional<String> ticket,
      @RequestParam Optional<UUID> dreamRun, @RequestParam Optional<UUID> dreamReview,
      @RequestParam(defaultValue = "false") boolean yolo,
      @RequestParam(defaultValue = "false") boolean leaveWorkOpen,
      @RequestParam(required = false) Boolean planning,
      @RequestParam(required = false) List<String> categories,
      @RequestParam(required = false) String model, @RequestParam(required = false) String effort,
      @RequestParam(required = false) List<MultipartFile> attachments,
      @RequestParam(required = false) String[] attachmentIds) throws IOException {
    validateUploads(attachments);
    final Optional<EngineChoice> selected = model == null && effort == null ? Optional.empty()
        : Optional.of(engine(settings.loadTicketDefaults(board))
            .orElseThrow(() -> new IllegalArgumentException(
                "Choose an investigation engine in settings."))
            .select(model, effort));
    final String category = fields.getFirst("sourceCategory");
    final String context = fields.getFirst("context");
    final String proposal = fields.getFirst("proposalSnapshot");
    if (category != null
        && (ticket.isPresent() || dreamRun.isPresent() || dreamReview.isPresent())) {
      throw new IllegalArgumentException("Choose a single investigation source.");
    }
    if ((context != null || proposal != null || category != null || ticket.isPresent()
        || dreamRun.isPresent() || dreamReview.isPresent())
        && (yolo || !"new".equals(revision) || kind != Kind.CHAT || interview.isPresent())) {
      throw new IllegalArgumentException("Link a source only on the first read-only message.");
    }
    if (yolo) {
      if (kind != Kind.CHAT || interview.isPresent() || planning == null) {
        throw new IllegalArgumentException("Send a message with the current YOLO plan setting.");
      }
      final InvestigationRoom room = "new".equals(revision)
          ? investigations.room(board, key, true) : access.room(board, key);
      room.administer(revision, planning, leaveWorkOpen, text,
          TicketRegistrationChildren.uploads(attachments, attachmentIds), selected);
      return;
    }
    final Optional<List<String>> expertise = categories == null || kind != Kind.CHAT
        ? Optional.empty() : Optional.of(categories.isEmpty() ? List.of()
            : InvestigationMessage.existingCategories(memories.forBoard(board), categories));
    if (interview.filter(InterviewStep.REPLY::equals).isPresent()) {
      if (kind != Kind.CHAT || !text.isEmpty() || selected.isPresent()) {
        throw new IllegalArgumentException("Submit only answers for this interview round.");
      }
      access.room(board, key).answer(revision, fields.getOrDefault("answer", List.of()),
          fields.getOrDefault("comment", List.of()), fields.getOrDefault("skipped", List.of()),
          TicketRegistrationChildren.uploads(attachments, attachmentIds), expertise);
      return;
    }
    final Optional<DreamSnapshot> dream = access.dream(board, dreamRun, dreamReview, ticket)
        .map(DreamInvestigation::snapshot);
    final Optional<InvestigationTicket> source = ticket.isPresent()
        ? Optional.of(access.snapshot(board, ticket.get())) : Optional.empty();
    final InvestigationRoom room = source.filter(InvestigationTicket::privateTicket).isPresent()
        ? investigations.room(board, key, true) : access.room(board, key);
    final String message = "new".equals(revision) && fields.containsKey("sequential")
        ? SubtaskList.discovery(text) : text;
    room.send(revision, new InvestigationMessage(kind, message,
        TicketRegistrationChildren.uploads(attachments, attachmentIds), selected, expertise,
        interview, order.selection(harnesses,
            template.isPresent() ? templates.available(board, template.get()) : null,
            interview.map(InterviewStep::output).orElse(kind)),
        source, dream, category == null ? Optional.empty() : Optional.of(category(board, category,
            fields.getFirst("categoryInstructions"), fields.getFirst("categoryColor"),
            Optional.ofNullable(fields.getFirst("sourceCategoryId")).map(UUID::fromString))),
        Optional.empty(), contexts.capture(board, context, proposal,
            fields.getFirst("proposalId"), source)));
  }

  @PostMapping("/{key}/review")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void review(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision, @RequestParam String digest, @RequestParam Decision decision,
      @RequestParam(defaultValue = "") String feedback,
      @RequestParam(defaultValue = "false") boolean leaveWorkOpen) throws IOException {
    access.room(board, key).review(revision, digest, decision, feedback, leaveWorkOpen);
  }

  @PostMapping("/{key}/end-interview")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void endInterview(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision) throws IOException {
    access.room(board, key).endInterview(revision);
  }

  @PostMapping("/{key}/draft")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void draft(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision) throws IOException {
    access.room(board, key).draft(revision);
  }

  @PostMapping("/{key}/compact")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void compact(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision) throws IOException {
    access.room(board, key).compact(revision);
  }

  @PostMapping("/{key}/retry")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void retry(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision) throws IOException {
    access.room(board, key).retry(revision);
  }

  @PostMapping("/{key}/stop")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void stop(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision) throws IOException {
    access.room(board, key).stop(revision);
  }

  @PostMapping("/{key}/update")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void update(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision, @RequestParam String title, @RequestParam boolean archived)
      throws IOException {
    access.room(board, key).change(revision, title, archived);
  }

  @PostMapping("/{key}/trash")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void trash(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision) throws IOException {
    access.room(board, key).trash(revision);
  }

  @GetMapping("/{key}/creation/{turn}")
  @ResponseBody
  CreationProgress creation(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @PathVariable UUID turn) throws IOException {
    final InvestigationRoom room = access.room(board, key);
    final CreationStateDbo state = room.progress(turn);
    return new CreationProgress(state.revision(), state.status(), state.registered(),
        state.estimate(), state.remaining(), state.editWarning()
            ? ("Independent editing was incomplete. Original drafts were used. " + state.error())
                .strip()
            : state.error(), room.history(turn));
  }

  record CreationProgress(UUID revision, CreationStateDbo.Status status, int registered,
                          int estimate, String remaining, String error,
                          TicketCreation.History history) {
  }

  @PostMapping("/{key}/creation/{turn}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void control(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @PathVariable UUID turn, @RequestParam UUID version,
      @RequestParam InvestigationRoom.Command command,
      @RequestParam(defaultValue = "") String feedback, Principal principal) throws IOException {
    access.room(board, key).control(turn, version, command,
        principal == null ? "System" : principal.getName(), feedback);
  }

  @GetMapping("/{key}/category")
  @ResponseBody
  CategoryDetails details(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam Optional<String> draft) throws IOException {
    final String name = draft.isPresent() ? draft.get()
        : access.room(board, key).read().header().sourceCategory().orElseThrow()
            .reference(memories.forBoard(board).aliases());
    final CategoryDiscussion context = CategoryDiscussion.read(tickets.forBoard(board),
        memories.forBoard(board), !memories.disabled(board));
    final String canonical = context.aliases().canonical(name);
    return new CategoryDetails(context.scan().require(canonical), context.color(canonical));
  }

  record CategoryDetails(CategoryEvidence selected, String color) {
  }

  private CategoryApplication application(BoardBaseDbo board) throws IOException {
    return new CategoryApplication(tickets.forBoard(board), memories.forBoard(board),
        !memories.disabled(board));
  }

  @GetMapping("/{key}/category/{exchange}")
  @ResponseBody
  CategoryPreview categoryPreview(@ModelAttribute("board") BoardBaseDbo board,
      @PathVariable UUID key, @PathVariable UUID exchange) throws IOException {
    final Conversation chat = access.room(board, key).read();
    return application(board).preview(chat.header().sourceCategory().orElseThrow(),
        chat.categoryRequest(exchange).categoryChange().orElseThrow());
  }

  @PostMapping("/{key}/category")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void apply(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam UUID exchange, @RequestParam String expected,
      @RequestParam(defaultValue = "") String survivor,
      @RequestParam(defaultValue = "") String resolution,
      @RequestParam(defaultValue = "") String destination,
      @RequestParam(defaultValue = "false") boolean confirm) throws IOException {
    access.room(board, key).apply(new CategoryDecisionDbo(exchange, expected, survivor,
        resolution, destination, confirm), application(board));
  }

  @GetMapping("/{key}/knowledge/{exchange}")
  @ResponseBody
  List<Target> targets(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @PathVariable UUID exchange) throws IOException {
    final KnowledgeRequest request = access.room(board, key).read().request(exchange)
        .saveRequest().orElseThrow();
    return memories.investigation(board).targets(request.kind());
  }

  @PostMapping("/{key}/knowledge/decision")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void reviewEntry(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam UUID exchange, @RequestParam UUID proposal,
      @RequestParam EntryDecision.Action action, @RequestParam String expected,
      @RequestParam Optional<String> body) throws IOException {
    final EntryDecision decision = new EntryDecision(proposal, action, expected,
        Optional.empty(), Optional.of(exchange), body);
    access.room(board, key).decide(decision, memories.investigation(board));
  }

  @PostMapping("/{key}/knowledge")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void decide(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam UUID exchange,
      @RequestParam KnowledgeDecisionDbo.Action action, @RequestParam Optional<UUID> target,
      @RequestParam(defaultValue = "") String expected) throws IOException {
    final KnowledgeDecisionDbo decision = new KnowledgeDecisionDbo(exchange, action, target,
        expected);
    access.room(board, key).decide(decision, memories.investigation(board));
  }

  @PostMapping("/{key}/reject-suggestion")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void rejectSuggestion(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision, @RequestParam UUID turn, @RequestParam int number)
      throws IOException {
    access.room(board, key).rejectSuggestion(revision, turn, number);
  }

  @PostMapping("/{key}/undo-rejection")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void undoRejection(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestParam String revision, @RequestParam UUID turn, @RequestParam int number)
      throws IOException {
    access.room(board, key).undoRejection(revision, turn, number);
  }

  @PostMapping("/{key}/promote")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void promote(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @RequestBody Review review, Principal principal) throws IOException {
    access.room(board, key).promote(review.revision(), review.turn(), review.selected(),
        principal == null ? "System" : principal.getName());
  }

  record Review(String revision, UUID turn, List<Selection> selected) {
  }

  @GetMapping("/{key}/files/{file}")
  @ResponseBody
  ResponseEntity<?> download(@ModelAttribute("board") BoardBaseDbo board, @PathVariable UUID key,
      @PathVariable UUID file, @RequestParam(defaultValue = "false") boolean inline)
      throws IOException {
    final InvestigationRoom room = access.room(board, key);
    return InvestigationDownloads.download(room, room.read().file(file), inline);
  }

  @ExceptionHandler(NoSuchElementException.class)
  ResponseEntity<String> missing() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Investigation or file unavailable.");
  }

  @ExceptionHandler({IllegalArgumentException.class, InvestigationConflict.class,
      MemoryReviewConflict.class})
  ResponseEntity<String> invalid(RuntimeException failure) {
    final HttpStatus status = failure instanceof InvestigationConflict
        ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST;
    final ResponseEntity.BodyBuilder response = ResponseEntity.status(status)
        .contentType(MediaType.TEXT_PLAIN);
    InvalidSetting.fieldOf(failure).ifPresent(field -> response.header("X-Canai-Field", field));
    return response.body(failure.getMessage());
  }
}
