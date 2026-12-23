package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardIssue.Area;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;
import org.tubalabs.canai.problems.Problem;

/** Only live board checks. Hook history has its own event and delivery faults stay local. */
@Component
@RequiredArgsConstructor
public final class BoardProblemSource {
  private final BoardTicketProblems tickets;
  private final BoardReadiness branches;
  private final BoardMcpStatus mcp;

  public record Summary(String area, String subject, String description) {
  }

  /** Exclude raw diagnostics, paths and references to inaccessible tickets. */
  public List<Summary> visible(BoardBaseDbo board, Predicate<TicketId> visible) {
    final Snapshot snapshot = read(board);
    final List<Summary> result = new ArrayList<>();
    for (final BoardIssue issue : snapshot.issues()) {
      if (!issue.subject().startsWith("CA-") || visible.test(new TicketId(issue.subject()))) {
        result.add(new Summary(issue.area().name(), issue.subject(), issue.description()));
      }
    }
    snapshot.unknown().forEach(area -> result.add(
        new Summary(area.name(), "Board checks", "Current status unavailable")));
    return List.copyOf(result);
  }

  Snapshot read(BoardBaseDbo board) {
    final List<BoardIssue> issues = new ArrayList<>();
    final Set<Area> unknown = EnumSet.noneOf(Area.class);
    if (!tickets.historyChecked(board)) {
      unknown.add(Area.HISTORY);
    }
    try {
      for (final Problem problem : tickets.forBoard(board)) {
        if (BoardTicketProblems.KNOWLEDGE_UNAVAILABLE.equals(problem.problemId())) {
          unknown.add(Area.KNOWLEDGE_LINKS);
        }
        if (!problem.problemId().startsWith("notification/")
            && !problem.problemId().startsWith("notifications/")) {
          issues.add(BoardIssue.ticket(problem));
        }
      }
    } catch (final IOException | TicketStorageException failure) {
      unknown.add(Area.TICKETS);
      unknown.add(Area.KNOWLEDGE_LINKS);
      unknown.add(Area.HISTORY);
      issues.add(new BoardIssue(Area.STORAGE, "unavailable", "Board data",
          "Cannot read tickets and knowledge"));
    }
    if (!branches.checked(board)) {
      unknown.add(Area.BRANCHES);
    }
    for (final String problem : branches.problems(board)) {
      issues.add(new BoardIssue(Area.BRANCHES, problem, "Git branches",
          "Ticket starts paused · check branch settings and access"));
    }
    final State state = mcp.cached(board).result().state();
    if (state != State.CURRENT) {
      issues.add(new BoardIssue(Area.MCP, "installation", "Codex MCP", state == State.MISSING
          ? "Repository configuration missing" : "Could not verify repository configuration"));
    }
    return new Snapshot(issues, unknown);
  }

  record Snapshot(List<BoardIssue> issues, Set<Area> unknown) {
  }
}
