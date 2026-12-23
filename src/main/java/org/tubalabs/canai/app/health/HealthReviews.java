package org.tubalabs.canai.app.health;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamMaintenance;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HealthSettingsDbo;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Component
@RequiredArgsConstructor
public final class HealthReviews {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;
  private final GitInvestigation git;

  public Optional<TicketMetadata> displayed(BoardBaseDbo board) throws IOException {
    return active(tickets.display(board));
  }

  public Optional<TicketMetadata> active(BoardBaseDbo board) throws IOException {
    return active(tickets.forBoard(board));
  }

  private static Optional<TicketMetadata> active(TicketGitRepoStorage store) {
    return store.tickets().listActive().stream()
        .filter(ticket -> ticket.type() == TicketType.CODE_HEALTH).findFirst();
  }

  public synchronized TicketId start(BoardBaseDbo board, Optional<Long> resume)
      throws IOException {
    memories.requireEnabled(board);
    final Optional<TicketMetadata> current = active(board);
    final HealthSettingsDbo policy = settings.health(board);
    if (resume.isPresent()) {
      final TicketMetadata ticket = current.filter(item -> item.version() == resume.get())
          .filter(item -> item.health().orElseThrow().paused()).orElseThrow(() ->
              new IllegalArgumentException("Review changed. Reopen Code health."));
      return renew(board, ticket, policy, Instant.now());
    }
    return current.isPresent() ? current.get().id() : queue(board, policy, Instant.now());
  }

  public synchronized void maintain(BoardBaseDbo board, Clock clock) throws IOException {
    final HealthSettingsDbo policy = settings.health(board);
    final ZonedDateTime now = ZonedDateTime.now(clock);
    if (!policy.schedule().open(now) || memories.disabled(board)) {
      return;
    }
    final Instant window = DreamMaintenance.windowStart(policy.schedule(), now).toInstant();
    final Optional<TicketMetadata> current = active(board);
    if (current.isPresent()) {
      final CodeHealthDbo state = current.get().health().orElseThrow();
      if (state.paused() && state.window().isBefore(window)) {
        renew(board, current.get(), policy, now.toInstant());
      }
      return;
    }
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final boolean used = Stream.of(window, now.toInstant())
        .map(time -> YearMonth.from(time.atZone(ZoneOffset.UTC))).distinct()
        .flatMap(month -> store.history().listArchived(month).stream())
        .flatMap(ticket -> ticket.health().stream())
        .anyMatch(state -> !state.window().isBefore(window));
    if (!used && !Thread.currentThread().isInterrupted()) {
      queue(board, policy, now.toInstant());
    }
  }

  private TicketId renew(BoardBaseDbo board, TicketMetadata ticket, HealthSettingsDbo policy,
      Instant now) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final CodeHealthDbo state = ticket.health().orElseThrow();
    final CodeHealthDbo next = state.toBuilder().phase(Phase.REVIEW).window(now)
        .allowance(Math.addExact(state.consumed(), policy.budget())).build();
    final TicketDbo saved = store.tickets().find(ticket.id()).orElseThrow();
    if (saved.version() != ticket.version()) {
      throw new IllegalArgumentException("Review changed. Reopen Code health.");
    }
    return store.tickets().saveTicket(saved.toBuilder().health(Optional.of(next))
        .text(saved.text().replaceFirst("^[^\n]+", HealthReport.heading(next)))
        .ready(true).build()).id();
  }

  private TicketId queue(BoardBaseDbo board, HealthSettingsDbo policy, Instant now)
      throws IOException {
    final BoardSettingsDbo defaults = settings.loadTicketDefaults(board);
    final EngineChoice investigation = defaults.suggestedInvestigationEngine()
        .filter(choice -> harnesses.find(choice.harness()).filter(Harness::enabled)
            .filter(Harness::supportsBoardMcp).isPresent())
        .orElseThrow(() -> new IllegalArgumentException(
            "Choose an enabled investigation engine with board tools."));
    final EngineChoice implementation = defaults.suggestedImplementationEngine().orElseThrow(
        () -> new IllegalArgumentException("Choose an implementation engine."));
    final String branch = settings.loadBranches(board).testingBranch()
        .orElseThrow(() -> new IllegalArgumentException("Choose a testing branch."));
    final String testing = git.refresh(boards.sourceCheckoutDirectory(board),
        boards.remote(board), branch);
    memories.requireEnabled(board);
    final CodeHealthDbo state = CodeHealthDbo.builder().testing(testing)
        .knowledge(memories.current(board).revision()).checks(policy.checks()).window(now)
        .allowance(policy.budget()).phase(Phase.REVIEW).build();
    final TicketDraft draft = TicketDraft.builder().type(TicketType.CODE_HEALTH)
        .health(Optional.of(state)).title("Code health").priority(TicketPriority.LOW)
        .text(new HealthReport(state, List.of()).description()).branchSuffix("")
        .designEngine(investigation).implementationEngine(implementation)
        .aiTests(defaults.aiTestsByDefault()).skipDesign(true).ready(true).build();
    return tickets.forBoard(board).register(draft, List.of(), List.of("Full regression test"),
        List.of(), "Canai").id();
  }
}
