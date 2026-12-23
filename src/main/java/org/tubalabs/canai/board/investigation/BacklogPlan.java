package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;

/** A review snapshot. The execution only sees these candidates, even for an open selection. */
public record BacklogPlan(UUID exchange, UUID investigation, UUID turn, String board,
                          PlanScope scope, TicketOrder order,
                          List<PlanTargetDbo> candidates, List<Assignment> assignments) {
  public BacklogPlan {
    assignments = List.copyOf(assignments);
    candidates = candidates.stream().sorted(Comparator.comparing(item -> item.id().value())).toList();
    if (candidates.stream().anyMatch(item -> !exchange.equals(item.plan()))) {
      throw new IllegalArgumentException("Mismatched plan target.");
    }
  }

  public static BacklogPlan prepare(String board, Conversation chat, PlanScope scope,
      List<Assignment> assignments, TicketGitRepoStorage view, BoardSettingsDbo defaults,
      EngineChoice engine, List<String> categories, boolean yolo) throws IOException {
    final Conversation.Turn turn = chat.latest().orElseThrow();
    final UUID exchange = turn.attempt().id();
    final TicketOrder order = turn.message().order().orElseGet(() ->
        new TicketOrder(true, scope.maximum(), false, defaults.skipDesignByDefault(),
            defaults.aiTestsByDefault(), defaults.suggestedDesignEngine().orElse(engine),
            defaults.suggestedImplementationEngine().orElse(engine)));
    final Optional<TicketType> fixed = Optional.ofNullable(order.template())
        .map(template -> template.fields().ticketType());
    if (!order.automatic() || scope.maximum() != order.maximum()
        || turn.message().automatic() && scope.edits()
        || !scope.edits() && !scope.targets().isEmpty()
        || scope.create().isEmpty() && !assignments.isEmpty()
        || !categories.containsAll(scope.categories())
        || scope.create().stream().anyMatch(type -> !TicketWork.supported(type)
            || fixed.isPresent() && fixed.get() != type
            || type == TicketType.YOLO && (!yolo
                || !"codex".equals(order.implementation().harness()))
            || !turn.message().automatic() && !type.implementation()
                && type != TicketType.TEST_FEATURE)) {
      throw new IllegalArgumentException("Scope conflicts with the order or available values.");
    }
    for (final Assignment assignment : assignments) {
      if (assignment.dependsOnTicketIds().stream().anyMatch(view::isYolo)) {
        throw new IllegalArgumentException("Unavailable prerequisite.");
      }
    }
    for (final TicketId link : scope.dependencies()) {
      if (view.metadata(link).type() == TicketType.YOLO) {
        throw new IllegalArgumentException("Unavailable prerequisite.");
      }
    }
    final List<PlanTargetDbo> targets = new ArrayList<>();
    if (scope.edits()) {
      for (final TicketMetadata ticket : view.tickets().listActive()) {
        final TicketId id = ticket.id();
        if (eligible(ticket) && (scope.targets().isEmpty() || scope.targets().contains(id))
            && view.batches().pending(id).isEmpty()) {
          targets.add(new PlanTargetDbo(exchange, id, ticket.version(),
              view.children(id).revision(), EvidenceText.safe(ticket.title()), ticket.priority()));
        }
      }
      if (targets.isEmpty() || !scope.targets().isEmpty()
          && targets.size() != scope.targets().size()) {
        throw new IllegalArgumentException("Choose eligible To do tickets.");
      }
    }
    return new BacklogPlan(exchange, chat.header().id(), turn.message().id(), board, scope,
        order, targets, assignments);
  }

  static boolean eligible(TicketMetadata ticket) {
    return ticket.status() == TicketStatus.TODO && (ticket.type() == TicketType.IMPLEMENTATION
        || ticket.type() == TicketType.MICRO_IMPLEMENTATION
        || ticket.type() == TicketType.TEST_FEATURE
        || ticket.type() == TicketType.MAINTENANCE);
  }

  @JsonProperty("revision")
  public UUID revision() {
    return UUID.nameUUIDFromBytes(toString().getBytes(StandardCharsets.UTF_8));
  }
}
