package org.tubalabs.canai.http;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardLayoutChanged;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceDbo;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceService;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;

/** Only shared, disk-backed inputs. Session state and live worker activity stay on the request. */
@Component
@RequiredArgsConstructor
@Slf4j
class BoardOverviewCache {
  private final BoardBaseService boards;
  private final BoardActivity activity;
  private final BoardReadiness readiness;
  private final BoardSettingsManager settings;
  private final InvestigationManager investigations;
  private final PromptUpdateNotices prompts;
  private final RestartAdmission admission;
  private final ModelPricingService pricing;
  private final BoardAppearanceService appearance;
  private final Map<String, Overview> published = new ConcurrentHashMap<>();
  private final Set<String> running = ConcurrentHashMap.newKeySet();

  @EventListener(OwnershipAcquired.class)
  void clear() {
    published.clear();
  }

  @EventListener
  void invalidate(BoardLayoutChanged change) {
    published.remove(change.board().id());
  }

  Optional<Overview> cached(String id) {
    return Optional.ofNullable(published.get(id));
  }

  Overview open(BoardBaseDbo board) throws IOException {
    if (activity.paused(board.id())) {
      // History synchronization may have changed existing investigations before their TTL.
      investigations.clearSummaries(board);
    }
    final Overview overview = load(board);
    published.put(board.id(), overview);
    return overview;
  }

  @Scheduled(fixedDelay = 1000, scheduler = "displayScheduler")
  void refresh() {
    published.forEach(this::refreshIfDue);
  }

  Overview live(BoardBaseDbo board) throws IOException {
    final Overview overview = published.get(board.id());
    if (overview == null || !overview.board().equals(board)) {
      return open(board);
    }
    // A read-only server can host subscribers even with the ticket scheduler disabled.
    refreshIfDue(board.id(), overview);
    return overview;
  }

  private void refreshIfDue(String id, Overview previous) {
    if (!activity.paused(id) && !Instant.now().isBefore(previous.loaded().plusSeconds(5))
        && running.add(id)) {
      admission.background().ifPresentOrElse(permit -> start(id, previous, permit),
          () -> running.remove(id));
    }
  }

  private void start(String id, Overview previous, Permit permit) {
    try {
      Thread.startVirtualThread(() -> {
        try (permit) {
          if (activity.paused(id)) {
            return;
          }
          final Optional<BoardBaseDbo> board = boards.find(id);
          if (board.isPresent()) {
            published.replace(id, previous, load(board.get()));
          } else {
            published.remove(id, previous);
          }
        } catch (final IOException | RuntimeException e) {
          log.warn("Could not refresh board overview for {}", id, e);
        } finally {
          running.remove(id);
        }
      });
    } catch (final RuntimeException | Error e) {
      running.remove(id);
      permit.close();
      throw e;
    }
  }

  private Overview load(BoardBaseDbo board) throws IOException {
    final Optional<List<Card>> cards = chats(board);
    if (cards.isEmpty() && (activity.paused(board.id()) || published.containsKey(board.id()))) {
      throw new IOException("Investigations could not be refreshed.");
    }
    final Map<UUID, String> usage = new HashMap<>();
    final Map<UUID, BoardCost> costs = new HashMap<>();
    final InvestigationMetrics metrics = new InvestigationMetrics(pricing);
    for (final Card card : cards.orElse(List.of())) {
      if (!card.item().archived()) {
        costs.put(card.item().id(), metrics.cost(card.usage()));
        card.interviewUsage().ifPresent(value ->
            usage.put(card.item().id(), metrics.interview(value)));
      }
    }
    final Optional<BoardSettingsDbo> preferences = preferences(board);
    final boolean quickYolo = preferences.filter(BoardSettingsDbo::quickRegister).isPresent()
        && yoloEnabled(board);
    return new Overview(board, boards.list(), readiness.problems(board), preferences, quickYolo,
        cards, cards.map(BoardOverviewCache::investigationRevision), Map.copyOf(usage),
        Map.copyOf(costs), prompts.check(board),
        appearance.display(board), Instant.now());
  }

  private static UUID investigationRevision(List<Card> cards) {
    final String revisions = cards.stream().filter(card -> !card.item().archived())
        .map(card -> card.item().id() + "/" + card.revision())
        .sorted().collect(Collectors.joining("\n"));
    return UUID.nameUUIDFromBytes(revisions.getBytes(StandardCharsets.UTF_8));
  }

  private boolean yoloEnabled(BoardBaseDbo board) {
    try {
      return settings.yolo(board).enabled();
    } catch (final IOException e) {
      log.warn("Could not load YOLO settings for {}", board.id(), e);
      return false;
    }
  }

  private Optional<List<Card>> chats(BoardBaseDbo board) {
    try {
      return Optional.of(investigations.list(board));
    } catch (final IOException | IllegalArgumentException e) {
      log.warn("Could not list investigations for {}", board.id(), e);
      return Optional.empty();
    }
  }

  private Optional<BoardSettingsDbo> preferences(BoardBaseDbo board) {
    try {
      return settings.loadActualSettings(board);
    } catch (final IOException e) {
      log.warn("Could not load board settings for {}", board.id(), e);
      return Optional.empty();
    }
  }

  record Overview(BoardBaseDbo board, List<BoardBaseDbo> navigation, List<String> problems,
                  Optional<BoardSettingsDbo> settings, boolean quickYolo, Optional<List<Card>> chats,
                  Optional<UUID> investigationRevision,
                  Map<UUID, String> interviewUsage, Map<UUID, BoardCost> investigationCosts,
                  Map<String, Boolean> notices, BoardAppearanceDbo appearance, Instant loaded) {
  }
}
