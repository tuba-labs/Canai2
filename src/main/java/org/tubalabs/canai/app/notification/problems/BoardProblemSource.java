package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardIssue.Area;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.submission.PromptWarnings;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;
import org.tubalabs.canai.problems.Problem;

/** Only live board checks. Hook history has its own event and delivery faults stay local. */
@Component
final class BoardProblemSource {
  private final BoardTicketProblems tickets;
  private final BoardReadiness branches;
  private final BoardMcpStatus mcp;
  private final Optional<PromptWarnings> prompts;

  BoardProblemSource(BoardTicketProblems tickets, BoardReadiness branches, BoardMcpStatus mcp) {
    this(tickets, branches, mcp, Optional.empty());
  }

  @Autowired
  BoardProblemSource(BoardTicketProblems tickets, BoardReadiness branches, BoardMcpStatus mcp,
      Optional<PromptWarnings> prompts) {
    this.tickets = tickets;
    this.branches = branches;
    this.mcp = mcp;
    this.prompts = prompts;
  }

  Snapshot read(BoardBaseDbo board) {
    final List<BoardIssue> issues = new ArrayList<>();
    final Set<Area> unknown = EnumSet.noneOf(Area.class);
    if (!tickets.historyChecked(board)) {
      unknown.add(Area.HISTORY);
    }
    List<Problem> details = List.of();
    try {
      details = tickets.forBoard(board);
      for (final Problem problem : details) {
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
    if (prompts.isPresent()) {
      try {
        prompts.get().list(board).forEach(item -> issues.add(new BoardIssue(Area.PROMPT,
            item.key().toString(), item.subject(), item.summary())));
      } catch (final IOException unavailable) {
        unknown.add(Area.PROMPT);
      }
    }
    return new Snapshot(issues, unknown, details);
  }

  record Snapshot(List<BoardIssue> issues, Set<Area> unknown, List<Problem> details) {
    Snapshot {
      issues = List.copyOf(issues);
      unknown = Set.copyOf(unknown);
      details = List.copyOf(details);
    }
  }
}
