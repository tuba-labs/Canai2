package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache.Summary;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.app.ticket.execution.TicketProgress.Estimate;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

@Component
@RequiredArgsConstructor
final class BoardStatusTools implements BoardToolSet {
  static final Tool STATUS = definition("get_board_status",
      "Active tickets by ID. Read priority, readiness, prerequisite checks, workers and resource "
          + "waits. Follow nextOffset until null. Omitted links are unavailable.");
  static final Tool PROBLEMS = definition("get_board_problems",
      "Latest completed background Problems check. UNAVAILABLE before the first result. "
          + "Unavailable checks do not indicate a clean board. Follow nextOffset.");
  private final BoardTicketManager boards;
  private final DependencyGate dependencies;
  private final Optional<TicketWorkerActivity> workers;
  private final TicketProgress progress;
  private final BoardProblemCache problems;

  private static Tool definition(String name, String help) {
    return Tool.builder(name, Map.of("type", "object", "additionalProperties", false,
        "properties", Map.of("offset", Map.of("type", "integer", "minimum", 0),
            "limit", Map.of("type", "integer", "minimum", 1, "maximum", 50))))
        .description(help).annotations(ToolAnnotations.builder().readOnlyHint(true)
            .destructiveHint(false).openWorldHint(false).build()).build();
  }

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    return List.of(STATUS, PROBLEMS).stream().map(tool -> new BoardTool(tool,
        BoardTool.Access.AUTHENTICATED, (context, request) ->
            call(board, tool.name(), request.arguments()))).toList();
  }

  CallToolResult call(BoardBaseDbo board, String name, Map<String, Object> args) {
    try {
      final int offset = Integer.parseInt(args.getOrDefault("offset", 0).toString());
      final int limit = Integer.parseInt(args.getOrDefault("limit", 20).toString());
      if (offset < 0 || limit < 1 || limit > 50) {
        return error("INVALID_INPUT");
      }
      final Page page;
      if (name.equals(PROBLEMS.name())) {
        final Optional<List<Summary>> cached = problems.latest(board);
        if (cached.isEmpty()) {
          return error("UNAVAILABLE");
        }
        final TicketGitRepoStorage store = boards.display(board);
        final List<Summary> items = cached.get().stream()
            .filter(item -> item.visible(id -> visible(store, id))).toList();
        page = new Page(items.stream().skip(offset).limit(limit).toList(),
            next(items, offset, limit));
      } else {
        final TicketGitRepoStorage store = boards.display(board);
        final List<TicketMetadata> tickets = store.tickets().listActive().stream()
            .filter(ticket -> ticket.type() != TicketType.YOLO)
            .sorted(Comparator.comparing(ticket -> ticket.id().value())).toList();
        final Set<TicketId> active = workers.map(engine -> engine.activeTickets(board.id()))
            .orElseGet(Set::of);
        final DependencyGate.Snapshot gate = dependencies.display(board, store);
        final Map<String, Estimate> live = progress.observe(board.id());
        page = new Page(tickets.stream().skip(offset).limit(limit).map(ticket ->
            row(store, ticket, gate.forCard(ticket), active.contains(ticket.id()),
                live.get(ticket.id().value()))).toList(), next(tickets, offset, limit));
      }
      return CallToolResult.builder().addTextContent(AgentJson.encode(page)).build();
    } catch (final NumberFormatException invalid) {
      return error("INVALID_INPUT");
    } catch (final IOException | RuntimeException unavailable) {
      return error("UNAVAILABLE");
    }
  }

  private static Integer next(List<?> items, int offset, int limit) {
    return items.size() - offset > limit ? offset + limit : null;
  }

  private static CallToolResult error(String code) {
    return CallToolResult.builder().isError(true).addTextContent(code).build();
  }

  private static boolean visible(TicketGitRepoStorage store, TicketId id) {
    try {
      return store.metadata(id).type() != TicketType.YOLO;
    } catch (final TicketStorageException | NoSuchElementException missing) {
      return false;
    }
  }

  private static Row row(TicketGitRepoStorage store, TicketMetadata ticket,
      DependencyGate.Decision gate, boolean active, Estimate progress) {
    final List<TicketId> links = store.dependencies().list(ticket.id()).stream()
        .filter(id -> visible(store, id)).toList();
    final List<TicketId> blockers = gate.blockers().stream().map(DependencyGate.Blocker::id)
        .filter(links::contains).toList();
    return new Row(ticket.id(), EvidenceText.safe(ticket.title()), ticket.status(),
        ticket.ticketSubState(), ticket.priority(), ticket.ready(), links, gate.state(), blockers,
        active, !active && ticket.status() == TicketStatus.RUNNING && gate.allowed(),
        progress == null ? null : progress.queuePosition(),
        progress == null ? null : progress.percent(),
        progress == null || progress.activity() == null ? null : progress.activity().label());
  }

  private record Page(List<?> items, Integer nextOffset) {
  }

  private record Row(TicketId id, String title, TicketStatus status, Optional<TicketSubState> step,
                     TicketPriority priority, boolean ready, List<TicketId> dependsOn,
                     DependencyGate.Decision.State prerequisites, List<TicketId> blockers,
                     boolean workerActive, boolean waitingForWorker, Integer resourcePosition,
                     Integer progress, String activity) {
  }
}
