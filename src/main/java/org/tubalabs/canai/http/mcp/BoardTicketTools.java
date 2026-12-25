package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.evidence.TicketQueries;
import org.tubalabs.canai.board.ticket.evidence.TicketSearch;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@Component
@RequiredArgsConstructor
final class BoardTicketTools implements BoardToolSet {
  private final BoardTicketManager boards;

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    return Arrays.stream(TicketTool.values()).map(tool ->
        new BoardTool(tool.definition(), BoardTool.Access.AUTHENTICATED,
            (context, request) -> call(board, tool, request.arguments()))).toList();
  }

  CallToolResult call(BoardBaseDbo board, TicketTool tool, Map<String, Object> arguments) {
    final TicketArguments args;
    try {
      args = TicketArguments.parse(tool, arguments);
    } catch (final IllegalArgumentException e) {
      return error("INVALID_INPUT");
    }
    try {
      final TicketPages pages = new TicketPages(board.id(), tool, args);
      if (tool == TicketTool.SEARCH_TICKETS) {
        final Optional<TicketGitRepoStorage> display = boards.cachedDisplay(board);
        return display.isEmpty() ? error("UNAVAILABLE")
            : pages.search(new TicketSearch(display.orElseThrow()));
      }
      final TicketQueries queries = new TicketQueries(boards.forBoard(board));
      final TicketId id = args.id().orElseThrow();
      return pages.detail(switch (tool) {
        case GET_TICKET -> queries.ticket(id);
        case GET_TICKET_DESIGN -> queries.design(id);
        case GET_TICKET_COMMENTS -> queries.comments(id);
        case GET_TICKET_TESTS -> queries.tests(id);
        case GET_TICKET_HISTORY -> queries.history(id);
        case SEARCH_TICKETS -> throw new IllegalStateException();
      });
    } catch (final TicketCursor.InvalidCursor e) {
      return error("INVALID_INPUT");
    } catch (final NoSuchElementException e) {
      return error("MISSING");
    } catch (final TicketOptimisticLockingException e) {
      return error("RETRY_WITHOUT_CURSOR");
    } catch (final IOException | RuntimeException e) {
      // Repository messages may contain checkout paths, private fields or malformed YAML.
      return error("UNAVAILABLE");
    }
  }

  private static CallToolResult error(String code) {
    return CallToolResult.builder().isError(true).addTextContent(code).build();
  }
}
