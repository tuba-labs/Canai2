package org.tubalabs.canai.http;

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
import org.springframework.web.bind.annotation.RequestHeader;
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
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.app.ticket.execution.TicketProgress.Estimate;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;
import org.tubalabs.canai.board.BoardSettingsDbo;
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
  private final TicketProgress progress;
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
      @RequestParam Optional<UUID> creation,
      @RequestHeader(name = "X-Canai-Board-Revision", required = false) String revision)
      throws IOException {
    final Optional<Overview> cached = revision == null ? Optional.empty() : overviews.cached(id);
    if (cached.isEmpty() && !startup.ready()) {
      return "redirect:/setup";
    }
    final Overview overview = cached.isPresent() ? cached.get() : overviews.open(
        boards.find(id).orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board")));
    final BoardBaseDbo board = overview.board();
    model.addAttribute("board", board);
    try {
      model.addAttribute("ticketTemplates", templates.list(board));
    } catch (final IOException error) {
      log.warn("Could not list ticket templates for {}", id, error);
      model.addAttribute("ticketTemplates", List.of());
    }
    model.addAttribute("boards", overview.navigation());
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
    model.addAttribute("showWhip", preferences.map(BoardSettingsDbo::showWhip).orElse(true));
    model.addAttribute("quickRegister", preferences.map(BoardSettingsDbo::quickRegister)
        .orElse(false));
    model.addAttribute("quickYolo", overview.quickYolo());
    model.addAttribute("quickReady", preferences.map(BoardSettingsDbo::markReadyByDefault)
        .orElse(false));
    model.addAttribute("titleMaxLength", TicketFields.TITLE_MAX_LENGTH);
    model.addAttribute("runningPlacement", preferences.flatMap(BoardSettingsDbo::runningPlacement)
        .orElse(RunningPlacement.SWIMLANE));
    model.addAttribute("testingBranch", preferences.flatMap(BoardSettingsDbo::testingBranch)
        .orElse("testing"));
    model.addAttribute("intellijUrl", "jetbrains://open/project?git_url="
        + URLEncoder.encode(board.gitPath(), StandardCharsets.UTF_8));
    try {
      final TicketGitRepoStorage repository = tickets.display(board);
      model.addAttribute("ticketDataStale", repository.displayStale());
      showTickets(board, repository, model, creation,
          hooks.display(board, preferences.flatMap(BoardSettingsDbo::testingBranch)),
          preferences.map(BoardSettingsDbo::aiOnlyTesting).orElse(false));
      model.addAttribute("ticketActions", actions);
      model.addAttribute("ticketToken", FormToken.forSession(session));
      model.addAttribute("priorities", TicketPriority.values());
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not list tickets for board {}", id, e);
      model.addAttribute("ticketLoadError", true);
    }
    return "board/index";
  }

  private void showTickets(BoardBaseDbo board, TicketGitRepoStorage repository, Model model,
      Optional<UUID> creation, ManualTestHookCoverage.Display covered, boolean aiOnlyTesting) {
    model.addAttribute("deployed", covered.deployed());
    final String id = board.id();
    final List<BoardCard> cards = cache.active(repository).stream()
        .filter(card -> creation.isEmpty() || creation.equals(card.dependencies().creation()))
        .toList();
    final List<TicketMetadata> active = cards.stream()
        .sorted(Comparator.comparing(BoardCard::activity).reversed()
            .thenComparing(card -> card.ticket().id().value()))
        .map(BoardCard::ticket).toList();
    model.addAttribute("ticketCategories", cards.stream().collect(Collectors.toMap(
        card -> card.ticket().id(), BoardCard::categories)));
    final DependencyGate.Snapshot snapshot = dependencies.display(board, repository);
    final Map<TicketId, DependencyGate.Decision> waiting = new HashMap<>();
    final Map<TicketId, String> titles = new HashMap<>();
    active.forEach(ticket -> titles.put(ticket.id(), ticket.title()));
    final List<TicketId> promoting = new ArrayList<>();
    final Map<TicketId, TicketAttentionView> attention = new HashMap<>();
    final Set<TicketId> workers = activity.map(engine -> engine.activeTickets(id))
        .orElseGet(Set::of);
    final Map<TicketId, ManualTestCard> manual = new HashMap<>();
    final Set<TicketId> hookSucceeded = new HashSet<>();
    final Map<TicketId, String> mergeRetries = new HashMap<>();
    final Map<TicketId, String> retries = new HashMap<>();
    final Set<TicketId> busy = new HashSet<>(workers);
    final Map<TicketId, TicketRecoveryView> recoveries = new HashMap<>();
    for (final BoardCard card : cards) {
      final TicketMetadata ticket = card.ticket();
      TicketRecoveryView.onBoard(repository, card)
          .ifPresent(recovery -> recoveries.put(ticket.id(), recovery));
      card.mergeRetry().ifPresent(label -> mergeRetries.put(ticket.id(), label));
      card.attention().ifPresent(view -> attention.put(ticket.id(), view));
      card.manual().ifPresent(summary -> manual.put(ticket.id(), summary));
      if (card.tested().filter(covered).isPresent()) {
        hookSucceeded.add(ticket.id());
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
      if (!card.dependencies().needsCheck()) {
        continue;
      }
      final DependencyGate.Decision decision = snapshot.forCard(ticket);
      if (!decision.allowed()) {
        retries.remove(ticket.id());
        waiting.put(ticket.id(), decision);
        if (ticket.status() == TicketStatus.RUNNING && decision.needsInput()) {
          attention.putIfAbsent(ticket.id(), TicketAttentionView.dependency(ticket));
        }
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
    model.addAttribute("retryCount", retries.size());
    model.addAttribute("mergeRetries", mergeRetries);
    model.addAttribute("dependencyBlocks", waiting);
    model.addAttribute("prerequisiteTitles", titles);
    model.addAttribute("promoting", promoting);
    model.addAttribute("manualTests", manual);
    model.addAttribute("hookSucceeded", hookSucceeded);
    final Map<TicketId, Counts> reviews = reviewCounts(board, model);
    final Map<String, Estimate> estimates = progress.forBoard(id);
    model.addAttribute("estimates", estimates);
    final TicketMetadata release = creation.isPresent()
        ? null : repository.releases().active().orElse(null);
    final Set<TicketId> included = creation.isPresent()
        ? Set.of() : showRelease(repository, active, release, model);
    model.addAttribute("releaseRunning", release != null && workers.contains(release.id()));
    final Map<String, List<TicketMetadata>> lanes = active.stream()
        .filter(ticket -> release == null || !ticket.id().equals(release.id()))
        .collect(Collectors.groupingBy(ticket ->
            attention.containsKey(ticket.id()) ? "NEEDS_INPUT" : ticket.status().name()));
    final RunningTickets running = RunningTickets.forLane(
        lanes.getOrDefault("RUNNING", List.of()), workers, waiting);
    model.addAttribute("runningTickets", running);
    model.addAttribute("boardRows", BoardRows.from(cards, running, estimates, reviews,
        waiting, titles, promoting, hookSucceeded, included, memories.categoryColors(board),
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
    return members.stream().map(ReleaseMemberDbo::included).collect(Collectors.toSet());
  }
}
