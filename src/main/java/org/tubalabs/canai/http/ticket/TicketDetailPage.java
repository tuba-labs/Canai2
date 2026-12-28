package org.tubalabs.canai.http.ticket;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval;
import org.tubalabs.canai.app.ticket.execution.TicketPauses;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.board.investigation.LegacyDependencies;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.diagnostic.TicketExplanation;
import org.tubalabs.canai.board.ticket.history.AgentAttempt;
import org.tubalabs.canai.board.ticket.history.TicketPreparationDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Round;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Children;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.http.TicketAttentionView;
import org.tubalabs.canai.http.TicketRepairView;
import org.tubalabs.canai.http.knowledge.ReviewPage;
import org.tubalabs.canai.http.preparation.PreparationView;
import org.tubalabs.canai.http.ticket.statistics.TicketStatistics;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Component
@RequiredArgsConstructor
class TicketDetailPage {
  private final TicketRegistrationPage page;
  private final TicketWorkReports reports;
  private final ReviewPage reviews;
  private final InvestigationManager investigations;
  private final ModelPricingService pricing;
  private final TicketProgress progress;
  private final TicketPauses pauses;
  private final BoardHookSettings hooks;

  ModelAndView view(BoardBaseDbo board, HttpSession session, TicketGitRepoStorage store,
      TicketId key) throws IOException {
    final Snapshot snapshot;
    try {
      snapshot = store.readSnapshot(key, () ->
          Snapshot.read(store, key, reports, progress, board.id()));
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket", e);
    }
    final TicketDbo ticket = snapshot.ticket();
    final ModelAndView view = ticket.releaseCandidate().isPresent()
        ? ReleaseCandidatePage.existing(board, session, ticket,
            ReleaseCandidateForm.from(ticket.releaseCandidate().orElseThrow()),
            HttpStatus.OK, store)
        : page.existing(board, session, ticket, snapshot.children(), store);
    if (ticket.releaseCandidate().isPresent()) {
      final List<String> see = SeeFields.selected(store, key);
      view.addObject("originalSee", see);
      SeeFields.populate(view, store, see);
    }
    view.addObject("gitLinks", TicketGitLinks.from(board.gitPath()));
    view.addObject("exchangeCount", snapshot.history().size());
    if (ticket.status() == TicketStatus.RUNNING && snapshot.feedback() != null) {
      view.addObject("runControl", pauses.controls(board.id()).get(key));
      view.addObject("pausedExchange", store.pausedExchange(key).orElse(null));
    }
    if (ticket.type().implementation() && ticket.responseVersion() > 0) {
      view.addObject("releaseHistory", store.releases().history(key));
    }
    new TicketRecoveryPanel(store, ticket).show(view);
    store.origins().list(key).stream().findFirst()
        .filter(origin -> investigations.exists(board, origin.investigationId()))
        .ifPresent(origin -> {
          view.addObject("sourceInvestigation", origin.investigationId());
          if (origin.batch().isEmpty() && snapshot.children().dependsOn().isEmpty()
              && ticket.status() == TicketStatus.TODO) {
            try {
              view.addObject("legacyLinks", LegacyDependencies.review(store, origin,
                  investigations.room(board, origin.investigationId()).read()));
            } catch (final IOException | IllegalArgumentException | NoSuchElementException e) {
              // Unavailable historical evidence never changes scheduling.
              view.addObject("legacyLinks", List.of());
            }
          }
        });
    if (ticket.type() == TicketType.YOLO && snapshot.feedback() != null) {
      final Round round = snapshot.feedback().current();
      if (round != null && round.header().yoloReview()) {
        view.addObject("yoloDigest",
            MaintenanceApproval.digest(round.questions().getFirst().question()));
      }
      view.addObject("canAcceptYolo", !snapshot.feedback().goals().isEmpty()
          && snapshot.feedback().goals().stream().allMatch(TestGoal::passed));
      view.addObject("priorExecution", snapshot.history().stream()
          .anyMatch(exchange -> exchange.request().type() == PromptType.YOLO_EXECUTE));
    }
    if (ticket.maintenance().isPresent() && snapshot.feedback() != null) {
      final Round round = snapshot.feedback().current();
      if (round != null && round.header().maintenanceReview()) {
        view.addObject("reviewScope", round.header().maintenanceScope().orElseThrow().name());
        view.addObject("planDigest",
            MaintenanceApproval.digest(round.questions().getFirst().question()));
      }
      view.addObject("maintenanceEvents", store.maintenanceEvents().list(key).stream()
          .sorted(Comparator.comparingLong(MaintenanceEventDbo::version)).toList());
      view.addObject("canAcceptMaintenance", !snapshot.feedback().goals().isEmpty()
          && snapshot.feedback().goals().stream().allMatch(TestGoal::passed));
    }
    if (ticket.status() == TicketStatus.TEST) {
      if (ticket.type().implementation()) {
        reviews.ticketReviews(view, board, key);
        store.tested(key, ticket.responseVersion()).flatMap(TicketMergeDbo::knowledgeNotice)
            .ifPresent(notice -> view.addObject("knowledgeNotice", notice));
      }
      view.addObject("canAcceptFeature", ticket.type() == TicketType.TEST_FEATURE
          && snapshot.feedback() != null && snapshot.feedback().goals().stream()
              .allMatch(TestGoal::passed));
      view.addObject("reviewOnly", ticket.type().implementation()
          && store.reviewOnly(key, ticket.responseVersion()));
      view.addObject("noHealthChanges", ticket.health().filter(state -> state.noChanges())
          .isPresent());
      view.addObject("canAcceptHealth", snapshot.feedback() != null
          && (snapshot.feedback().aiOnly() || !snapshot.feedback().goals().isEmpty()
          && snapshot.feedback().goals().stream().allMatch(TestGoal::passed)));
      view.addObject("failedTest", snapshot.feedback() != null && !snapshot.feedback().aiOnly()
          && snapshot.feedback().goals().stream().anyMatch(TestGoal::failed));
      if (snapshot.feedback() != null) {
        snapshot.feedback().git().current().filter(merge -> merge.verified().isPresent())
            .ifPresent(merge -> view.addObject("testMerge", merge));
      }
    }
    if (snapshot.feedback() == null) {
      return view.addObject("ticketActionError", "Ticket feedback could not be read. See Problems.");
    }
    if (snapshot.feedback().repair().build()) {
      try {
        view.addObject("buildRepairEnabled", hooks.buildVerifier(board).isPresent());
      } catch (final IOException unavailable) {
        view.addObject("buildRepairEnabled", false);
      }
    }
    return view.addObject("feedback", snapshot.feedback())
        .addObject("workReports", snapshot.reports())
        .addObject("preparations", snapshot.preparations())
        .addObject("hookTimes", snapshot.hooks())
        .addObject("statistics", snapshot.statistics().summarize(
            new TicketCostEstimator(pricing).estimateRuns(snapshot.history())));
  }

  private record Snapshot(TicketDbo ticket, Children children, Feedback feedback,
                          List<TicketWorkReports.Report> reports,
                          List<TicketPromptExchange> history,
                          TicketStatistics.History statistics, List<HookView> hooks,
                          List<PreparationView> preparations) {
    static Snapshot read(TicketGitRepoStorage store, TicketId key, TicketWorkReports reports,
        TicketProgress progress, String board) {
      final TicketDbo ticket = store.tickets().find(key).orElseThrow();
      final Children children = store.children(key);
      final List<TicketPromptExchange> history = store.prompts().history(key);
      try {
        final List<TicketTransitionDbo> changes = store.history().transitions(key);
        final WorkflowHistory workflow = new WorkflowHistory(ticket.responseVersion(), changes);
        final List<TicketTimeDbo> events = store.timeLog().history(key);
        final List<AgentAttempt> attempts = AgentAttempt.collect(history,
            store.activities().list(key), workflow, id -> progress.measurement(board, key, id));
        final OffsetDateTime now = store.timeLog().now();
        final TicketStatistics.History statistics = new TicketStatistics.History(ticket, events,
            changes, workflow, attempts, progress.running(board, key), now);
        final TicketGitHistory git = TicketGitHistory.read(store, ticket.metadata(), workflow);
        return new Snapshot(ticket, children, Feedback.read(store, ticket, children, changes, git),
            reports.read(store, ticket, history), history, statistics,
            HookView.from(ticket.responseVersion(), events, workflow, store.manualHooks().list(key)),
            store.preparations().list(key).stream().map(TicketPreparationDbo::timing)
                .sorted(Comparator.comparing(Preparation::started)
                    .thenComparing(timing -> !timing.operation().equals("TICKET_CLASSIFICATION")))
                .map(PreparationView::from).toList());
      } catch (final TicketDataException e) {
        return new Snapshot(ticket, children, null, List.of(), history, null, List.of(), List.of());
      }
    }
  }

  record Feedback(Round current, List<Round> previous, TicketInvalidReplyView invalidReply,
                  TicketAttentionView attention, TicketCancellationView cancellation,
                  UUID executionError, String workFailure, TicketExplanation diagnostic,
                  TicketRepairView repair, boolean implementationRetry,
                  List<TicketCommentDbo> comments, boolean canComment, String design, String stage,
                  boolean aiOnly,
                  List<AiTestDbo> evidence, List<AiReviewDbo> decisions,
                  List<TestGoal> goals, List<TicketTimeline.Entry> timeline, TicketGitHistory git,
                  Map<TicketAttachmentTarget, List<TicketAttachmentDbo>> files) {
    static Feedback read(TicketGitRepoStorage store, TicketDbo ticket, Children children,
        List<TicketTransitionDbo> changes, TicketGitHistory git) {
      final TicketId key = ticket.id();
      final List<Round> rounds = store.input().transcript(key);
      final Round current = store.input().current(key).flatMap(header -> rounds.stream()
          .filter(round -> round.header().id().equals(header.id())).findFirst()).orElse(null);
      final TicketInvalidReplyView invalid = current == null
          ? TicketInvalidReplyView.find(store, ticket, changes).orElse(null) : null;
      final TicketAttentionView attention = TicketAttentionView.read(store, ticket.metadata())
          .orElse(null);
      final TicketCancellationView cancellation = TicketCancellationView.find(store, key)
          .orElse(null);
      final Optional<TicketBlocker> blocker = cancellation == null
          ? store.blocker(key) : Optional.empty();
      final Optional<UUID> executionError = blocker
          .filter(item -> item.kind() == TicketBlocker.Kind.EXECUTION_ERROR)
          .map(TicketBlocker::reference);
      final String workFailure = executionError.flatMap(id -> store.prompts().workFailure(key, id))
          .map(TicketWorkFailureDbo::explanation).orElse(null);
      final TicketDiagnostics diagnostics = new TicketDiagnostics(store);
      final TicketExplanation diagnostic = cancellation == null
          ? blocker.flatMap(item -> diagnostics.explain(ticket.metadata(), item)).orElse(null)
          : diagnostics.cleanup(cancellation.job()).orElse(null);
      final boolean canceled = cancellation != null && cancellation.canceled();
      final String stage = displayStage(store, ticket, attention, canceled, invalid);
      return new Feedback(current, rounds.stream().filter(round -> !round.equals(current)).toList(),
          invalid, attention, cancellation,
          executionError.map(id -> store.publications().exchange(key, id)).orElse(null),
          workFailure, diagnostic,
          TicketRepairView.read(store, ticket.metadata(), executionError),
          blocker.filter(item -> item.kind() == TicketBlocker.Kind.INVALID_REPLY
              || item.kind() == TicketBlocker.Kind.EXECUTION_ERROR)
              .filter(item -> store.canRetryImplementation(ticket.metadata(), item.reference()))
              .isPresent(),
          store.comments().list(key), store.humanCommentsAllowed(key),
          store.design().getDesignDocument(key).orElse(""),
          stage, ticket.status() == TicketStatus.TEST && store.testing().aiOnly(ticket.metadata()),
          store.aiTests().history(key), store.aiTests().decisions(key),
          testGoals(store, ticket, children.goals()),
          TicketTimeline.build(ticket, changes, rounds.stream().map(Round::header).toList(),
              canceled, store.refreshes().history(key), git.tests()), git,
          store.attachments().list(key).stream().filter(file -> file.target().isPresent())
              .collect(groupingBy(file -> file.target().orElseThrow())));
    }

    public boolean aiFailure() {
      return attention != null && attention.anchor().equals("ai-tests-failed");
    }

    public List<AiTestDbo> reviewed() {
      return evidence.stream().filter(item -> attention.cancelReference()
          .filter(item.implementation().exchange()::equals).isPresent()).toList();
    }

    private static String displayStage(TicketGitRepoStorage store, TicketDbo ticket,
        TicketAttentionView attention, boolean canceled, TicketInvalidReplyView invalid) {
      if (canceled || (invalid != null && invalid.archived())) {
        return "History";
      }
      if (attention != null) {
        return "";
      }
      return new MergeRetries(store).progress(ticket.metadata()).map(label -> "Running · " + label)
          .orElseGet(() -> TicketTimeline.stage(ticket.status(), ticket.ticketSubState()));
    }

    public List<TicketAttachmentDbo> commentFiles(UUID id) {
      return files.getOrDefault(TicketAttachmentTarget.comment(id), List.of());
    }

    public List<TicketAttachmentDbo> answerFiles(UUID id) {
      return files.getOrDefault(TicketAttachmentTarget.answer(id), List.of());
    }

    public List<TicketAttachmentDbo> testFiles(UUID id, int iteration) {
      return files.getOrDefault(TicketAttachmentTarget.testResponse(id, iteration), List.of());
    }
  }

  private static List<TestGoal> testGoals(TicketGitRepoStorage store, TicketDbo ticket,
      List<TicketTestableGoalDbo> goals) {
    final boolean manual = ticket.responseVersion() > 0
        && (ticket.status() == TicketStatus.TEST || ticket.status() == TicketStatus.DONE);
    if (!manual && (!ticket.type().implementation()
        || ticket.status() == TicketStatus.TODO)) {
      return List.of();
    }
    final List<UUID> ids = goals.stream().map(TicketTestableGoalDbo::id).toList();
    final Map<UUID, TicketTestableGoalTestDbo> results = !manual ? Map.of() : store.testResponses()
        .forIteration(ticket.id(), ids, ticket.responseVersion()).stream()
        .collect(toMap(TicketTestableGoalTestDbo::goalId, Function.identity()));
    final Map<UUID, AiTestDbo> ai = store.aiTests().current(ticket.metadata(), goals)
        .stream()
        .collect(toMap(AiTestDbo::goalId, Function.identity()));
    return goals.stream().map(goal -> new TestGoal(goal, results.get(goal.id()), ai.get(goal.id())))
        .toList();
  }

  record TestGoal(TicketTestableGoalDbo goal, TicketTestableGoalTestDbo result, AiTestDbo ai) {
    boolean passed() {
      return result != null && result.result() == TicketTestableGoalTestDbo.TestResult.PASSED
          && goal.text().equals(result.testedGoalText());
    }

    boolean failed() {
      return result != null && result.result() == TicketTestableGoalTestDbo.TestResult.FAILED
          && goal.text().equals(result.testedGoalText());
    }

    public String verdict() {
      return result == null ? "Not tested" : switch (result.result()) {
        case PASSED -> "Yes";
        case FAILED -> "No";
        case NOT_TESTED -> "Not tested";
        case BLOCKED -> "Blocked";
      };
    }
  }
}
