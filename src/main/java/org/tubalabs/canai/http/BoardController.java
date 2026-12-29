package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.ManualTestHookCoverage;
import org.tubalabs.canai.app.board.data.TicketTemplates;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.TestDeployment;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketPauses;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.app.ticket.execution.TicketProgress.Estimate;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.RunningPlacement;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Counts;
import org.tubalabs.canai.board.memories.MemorySuggestionService.ReviewCounts;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.actions.TicketActionManager;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.ReleaseReview;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.http.BoardOverviewCache.Overview;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@Controller
@RequiredArgsConstructor
@Slf4j
class BoardController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager memories;
  private final StartupChecks startup;
  private final TicketActionManager actions;
  private final BoardOverviewCache overviews;
  private final BoardOpens opens;
  private final TicketProgress progress;
  private final TicketPauses pauses;
  private final DependencyGate dependencies;
  private final ManualTestHookCoverage hooks;
  private final TestDeployment deployments;
  private final Optional<TicketWorkerActivity> activity;
  private final BoardCardCache cache;
  private final InvestigationManager investigations;
  private final TicketTemplates templates;

  @GetMapping("/")
  String home(Model model) throws IOException {
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final List<BoardBaseDbo> registered = boards.list();
    if (!registered.isEmpty()) {
      return "redirect:/r/" + registered.getFirst().id() + "/";
    }
    model.addAttribute("boards", registered);
    return "board/index";
  }

  @GetMapping("/r/{id}/")
  String board(@PathVariable("id") String id, HttpSession session, Model model,
      @RequestParam Optional<UUID> creation, HttpServletRequest request,
      HttpServletResponse response) throws IOException {
    final boolean poll = BoardRequests.polling(request);
    final boolean resume = !poll && BoardRequests.reconnect(request);
    final Optional<Overview> cached = overviews.cached(id);
    if ((!poll || cached.isEmpty()) && !startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = poll && cached.isPresent() ? cached.get().board() : boards.find(id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final boolean opening = !poll && !resume;
    final boolean paused = opening && opens.paused(id);
    final boolean document = "document".equals(request.getHeader("Sec-Fetch-Dest"));
    // Send browser navigation a usable page before its background GET starts slow work.
    if (opening && (paused || document) && (cached.filter(item -> item.board().equals(board))
        .isEmpty() || tickets.displayRevision(board).isEmpty())) {
      return loading(board, model, creation, session);
    }
    final Overview overview;
    try {
      if (resume) {
        overview = opens.resume(board);
      } else if (paused) {
        model.addAttribute("resumeBoard", true);
        overview = cached.orElseThrow();
      } else if (poll || document) {
        overview = overviews.live(board);
      } else {
        overview = overviews.open(board);
      }
    } catch (final IOException failure) {
      log.warn("Could not refresh board {}", id, failure);
      if (poll || resume) {
        response.setHeader("Cache-Control", "no-store");
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
      }
      return loading(board, model, creation, session);
    }
    describe(overview, model, creation);
    model.addAttribute("boards", overview.navigation());
    try {
      final BoardPlacement placement = placement(board);
      final Optional<BoardSettingsDbo> preferences = overview.settings();
      showTickets(board, placement, model, creation,
          hooks.display(board, preferences.flatMap(BoardSettingsDbo::testingBranch)),
          preferences.map(BoardSettingsDbo::aiOnlyTesting).orElse(false),
          progress.forBoard(id), pauses.controls(id), reviewCounts(board, model),
          memories.categoryColors(board));
      model.addAttribute("ticketToken", FormToken.forSession(session));
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not list tickets for board {}", id, e);
      return loading(board, model, creation, session);
    }
    return "board/index";
  }

  private String loading(BoardBaseDbo board, Model model, Optional<UUID> creation,
      HttpSession session) {
    model.addAttribute("board", board);
    model.addAttribute("ticketToken", FormToken.forSession(session));
    creation.ifPresent(value -> model.addAttribute("creation", value));
    model.addAttribute("resumeBoard", true);
    model.addAttribute("ticketLoadError", true);
    if (!model.containsAttribute("ticketTemplates")) {
      addTemplates(board, model);
    }
    return "board/index";
  }

  boolean current(BoardBaseDbo board, BoardPlacement.Revision revision) {
    return tickets.displayRevision(board).filter(revision.tickets()::equals).isPresent()
        && dependencies.displayRevision(revision.checkout()).equals(revision.proofs())
        && workers(board).equals(revision.workers());
  }

  private Set<TicketId> workers(BoardBaseDbo board) {
    return activity.map(engine -> engine.activeTickets(board.id())).orElseGet(Set::of);
  }

  BoardPlacement placement(BoardBaseDbo board) throws IOException {
    final TicketGitRepoStorage store = tickets.display(board);
    return new BoardPlacement(store, dependencies.display(board, store), workers(board));
  }

  // Registration-local templates remain available while the ticket checkout is loading.
  private void addTemplates(BoardBaseDbo board, Model model) {
    try {
      model.addAttribute("ticketTemplates", templates.list(board));
    } catch (final IOException error) {
      log.warn("Could not list ticket templates for {}", board.id(), error);
      model.addAttribute("ticketTemplates", List.of());
    }
  }

  private void describe(Overview overview, Model model, Optional<UUID> creation) {
    final BoardBaseDbo board = overview.board();
    final String id = board.id();
    model.addAttribute("board", board);
    addTemplates(board, model);
    model.addAttribute("boardAppearance", overview.appearance());
    model.addAllAttributes(overview.notices());
    model.addAttribute("branchProblems", overview.problems());
    if (creation.isPresent()) {
      model.addAttribute("creation", creation.get());
      model.addAttribute("investigations", List.of());
      model.addAttribute("investigationProgress", Map.of());
    } else if (overview.chats().isPresent()) {
      final List<Card> chats = overview.chats().get();
      final Map<UUID, HarnessProgress> activity = new HashMap<>();
      for (final Card chat : chats) {
        final UUID key = chat.item().id();
        investigations.progress(board, key, chat.item().privateChat())
            .ifPresent(value -> activity.put(key, value));
      }
      model.addAttribute("investigations", chats);
      model.addAttribute("interviewUsage", overview.interviewUsage());
      model.addAttribute("investigationCosts", overview.investigationCosts());
      model.addAttribute("investigationProgress", activity);
    } else {
      model.addAttribute("investigationError", true);
    }
    final Optional<BoardSettingsDbo> preferences = overview.settings();
    deployments.display(board, preferences.flatMap(BoardSettingsDbo::testingBranch))
        .ifPresent(status -> model.addAttribute("deployment", status));
    model.addAttribute("openTestUrl", deployments.openTestUrl(board).orElse(null));
    model.addAttribute("showDeployNow", deployments.showDeployNow(board));
    model.addAttribute("showWhip", preferences.map(BoardSettingsDbo::showWhip).orElse(true));
    model.addAttribute("quickRegister", preferences.map(BoardSettingsDbo::quickRegister)
        .orElse(false));
    model.addAttribute("quickYolo", overview.quickYolo());
    model.addAttribute("quickReady", preferences.map(BoardSettingsDbo::markReadyByDefault)
        .orElse(false));
    model.addAttribute("quickTitleLength", TicketFields.QUICK_TITLE_LENGTH);
    model.addAttribute("runningPlacement", preferences.flatMap(BoardSettingsDbo::runningPlacement)
        .orElse(RunningPlacement.SWIMLANE));
    model.addAttribute("testingBranch", preferences.flatMap(BoardSettingsDbo::testingBranch)
        .orElse("testing"));
    model.addAttribute("intellijUrl", "jetbrains://open/project?git_url="
        + URLEncoder.encode(board.gitPath(), StandardCharsets.UTF_8));
  }

  record Inputs(BoardPlacement.Revision placement, Map<String, Object> overview,
                ManualTestHookCoverage.Display coverage, Map<String, Estimate> estimates,
                Map<TicketId, TicketPauses.Control> controls, Map<String, CardTint> colors,
                boolean aiOnly, long pricing) {
  }

  Inputs live(Overview overview, BoardPlacement placement, Model model, Optional<UUID> creation,
      Inputs previous) {
    final BoardBaseDbo board = overview.board();
    describe(overview, model, creation);
    model.addAttribute("autoHideNeedsInput", overview.appearance().autoHideNeedsInput());
    model.addAttribute("autoHideRunning", overview.appearance().autoHideRunning());
    model.addAttribute("ticketDataStale", placement.store().displayStale());
    final Map<TicketId, Counts> reviews = reviewCounts(board, model);
    final Optional<BoardSettingsDbo> preferences = overview.settings();
    final Inputs inputs = new Inputs(placement.revision(), new HashMap<>(model.asMap()),
        hooks.display(board, preferences.flatMap(BoardSettingsDbo::testingBranch)),
        progress.observe(board.id()), pauses.controls(board.id()), memories.categoryColors(board),
        preferences.map(BoardSettingsDbo::aiOnlyTesting).orElse(false), cache.pricingRevision());
    if (!inputs.equals(previous)) {
      showTickets(board, placement, model, creation, inputs.coverage(), inputs.aiOnly(),
          inputs.estimates(), inputs.controls(), reviews, inputs.colors());
    }
    return inputs;
  }

  private void showTickets(BoardBaseDbo board, BoardPlacement placement, Model model,
      Optional<UUID> creation, ManualTestHookCoverage.Display covered, boolean aiOnlyTesting,
      Map<String, Estimate> estimates, Map<TicketId, TicketPauses.Control> controls,
      Map<TicketId, Counts> reviews,
      Map<String, CardTint> colors) {
    final TicketGitRepoStorage repository = placement.store();
    model.addAttribute("ticketDataStale", repository.displayStale());
    model.addAttribute("ticketActions", actions);
    model.addAttribute("priorities", TicketPriority.values());
    model.addAttribute("deployed", covered.deployed());
    final List<BoardCard> cards = cache.active(repository).stream()
        .filter(card -> creation.isEmpty() || creation.equals(card.dependencies().creation()))
        .toList();
    final List<TicketMetadata> active = cards.stream()
        .sorted(Comparator.comparing(BoardCard::activity).reversed()
            .thenComparing(card -> card.ticket().id().value()))
        .map(BoardCard::ticket).toList();
    model.addAttribute("ticketCategories", cards.stream().collect(Collectors.toMap(
        card -> card.ticket().id(), BoardCard::categories)));
    final Map<TicketId, DependencyGate.Decision> waiting = new HashMap<>();
    final Map<TicketId, String> titles = new HashMap<>();
    active.forEach(ticket -> titles.put(ticket.id(), ticket.title()));
    final List<TicketId> promoting = new ArrayList<>();
    final Map<TicketId, TicketAttentionView> attention = new HashMap<>();
    final Set<TicketId> workers = placement.workers();
    final Map<TicketId, ManualTestCard> manual = new HashMap<>();
    final Set<TicketId> hookSucceeded = new HashSet<>();
    final Map<TicketId, String> mergeRetries = new HashMap<>();
    final Map<TicketId, String> retries = new HashMap<>();
    final Set<TicketId> busy = new HashSet<>(workers);
    final Set<TicketId> paused = new HashSet<>();
    final Map<TicketId, TicketRecoveryView> recoveries = new HashMap<>();
    final BoardAction.Latest latest = new BoardAction.Latest(repository);
    for (final BoardCard card : cards) {
      final TicketMetadata ticket = card.ticket();
      TicketRecoveryView.onBoard(repository, card)
          .ifPresent(recovery -> recoveries.put(ticket.id(), recovery));
      card.mergeRetry().ifPresent(label -> mergeRetries.put(ticket.id(), label));
      final Optional<DependencyGate.Decision> blocked = placement.blocked(card);
      BoardPlacement.attention(card, blocked).ifPresent(view -> attention.put(ticket.id(), view));
      latest.includeDependency(card, attention.containsKey(ticket.id()));
      card.manual().ifPresent(summary -> manual.put(ticket.id(), summary));
      if (card.tested().filter(covered).isPresent()) {
        hookSucceeded.add(ticket.id());
      }
      if (card.paused().isPresent()) {
        paused.add(ticket.id());
      }
      if (workers.contains(ticket.id())) {
        continue;
      }
      if (card.retry().isPresent()) {
        final RetrySelection retry = card.retry().orElseThrow();
        final TicketRecoveryView recovery = recoveries.get(ticket.id());
        if (repository.leases().current(ticket.id()).isPresent()) {
          busy.add(ticket.id());
        } else if (card.batchEligible() && recovery != null && recovery.status().isEmpty()) {
          retries.put(ticket.id(), retry.value());
        }
      }
      if (blocked.isPresent()) {
        final DependencyGate.Decision decision = blocked.orElseThrow();
        retries.remove(ticket.id());
        waiting.put(ticket.id(), decision);
        for (final DependencyGate.Blocker blocker : decision.blockers()) {
          try {
            titles.computeIfAbsent(blocker.id(), key -> repository.metadata(key).title());
          } catch (final TicketStorageException | NoSuchElementException unavailable) {
            // Keep the ID and reason visible without a broken link.
          }
        }
        if (ticket.status() == TicketStatus.TODO
            && repository.batches().pending(ticket.id()).isPresent()) {
          promoting.add(ticket.id());
        }
      }
    }
    model.addAttribute("ticketRepairs", cards.stream().collect(Collectors.toMap(
        card -> card.ticket().id(), BoardCard::repair)));
    model.addAttribute("ticketAttention", attention);
    model.addAttribute("boardEvents", latest.snapshot().key());
    model.addAttribute("retryCount", retries.size());
    model.addAttribute("mergeRetries", mergeRetries);
    model.addAttribute("dependencyBlocks", waiting);
    model.addAttribute("prerequisiteTitles", titles);
    model.addAttribute("promoting", promoting);
    model.addAttribute("manualTests", manual);
    model.addAttribute("hookSucceeded", hookSucceeded);
    model.addAttribute("estimates", estimates);
    final TicketMetadata release = creation.isPresent()
        ? null : repository.releases().active().orElse(null);
    final Set<TicketId> included = creation.isPresent()
        ? Set.of() : showRelease(repository, active, release, model);
    model.addAttribute("releaseRunning", release != null && workers.contains(release.id()));
    final Map<String, List<TicketMetadata>> lanes = active.stream()
        .filter(ticket -> release == null || !ticket.id().equals(release.id()))
        .collect(Collectors.groupingBy(ticket ->
            BoardPlacement.lane(ticket, attention.containsKey(ticket.id()))));
    final RunningTickets running = RunningTickets.forLane(
        lanes.getOrDefault("RUNNING", List.of()), workers, waiting, paused);
    model.addAttribute("runningTickets", running);
    model.addAttribute("boardRows", BoardRows.from(cards, running, estimates, controls, reviews,
        waiting, titles, promoting, hookSucceeded, included, colors,
        retries, recoveries, busy, aiOnlyTesting));
    model.addAttribute("ticketsByStatus", lanes);
  }

  private Map<TicketId, Counts> reviewCounts(BoardBaseDbo board, Model model) {
    try {
      final ReviewCounts counts = memories.suggestionsForBoard(board).reviewCounts();
      model.addAttribute("pendingCount", counts.pending());
      model.addAttribute("reviewCounts", counts.byTicket());
      return counts.byTicket();
    } catch (final IOException | UncheckedIOException e) {
      log.warn("Could not load Product knowledge review counts for {}", board.id(), e);
      return Map.of();
    }
  }

  private Set<TicketId> showRelease(TicketGitRepoStorage store, List<TicketMetadata> active,
      TicketMetadata release, Model model) {
    model.addAttribute("activeRelease", release);
    final ReleaseReview review = new ReleaseReview(store);
    if (release == null) {
      if (active.stream().anyMatch(ticket -> ticket.type() == TicketType.RELEASE_CANDIDATE)) {
        model.addAttribute("releaseReview", review.pending());
      }
      return Set.of();
    }
    final List<ReleaseMemberDbo> members = store.releases().members(release.id());
    model.addAttribute("releaseMessage", store.description(release.id()));
    model.addAttribute("releaseRecovery", store.recoveries().history(release.id()).stream()
        .anyMatch(link -> link.request().version() == release.version()));
    final Map<TicketId, TicketMetadata> known = active.stream()
        .collect(Collectors.toMap(TicketMetadata::id, ticket -> ticket));
    model.addAttribute("includedTickets", members.stream()
        .filter(member -> store.historyLoaded() || known.containsKey(member.included()))
        .map(member -> store.metadata(member.included())).toList());
    review.active(release, members)
        .ifPresent(result -> model.addAttribute("releaseReview", result));
    return BoardPlacement.members(members);
  }
}
