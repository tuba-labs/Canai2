package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentService;
import org.tubalabs.canai.board.ticket.comments.TicketCommentService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryService;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemProvider;

/**
 * Repository operations for one source checkout. The board runtime owns this instance.
 */
@Getter
@Accessors(fluent = true)
public final class TicketGitRepoStorage implements ProblemProvider {
  @Getter(AccessLevel.NONE)
  private final TicketBoard board;
  private final TicketService tickets;
  private final TicketHistoryService history;
  private final TicketAttachmentService attachments;
  private final TicketCommentService comments;
  private final TicketPromptService prompts;
  private final TicketPromptResponseService promptResponses;
  private final TicketMemoryCategoryService categories;
  private final TicketMemoryService memories;
  private final TicketGoalService goals;
  private final TicketTestResponseService testResponses;

  public TicketGitRepoStorage(Path sourceCheckout, TicketIdGenerator ids, Clock clock)
      throws IOException {
    board = new TicketBoard(sourceCheckout, clock);
    final FileTickets core = new FileTickets(board, ids);
    tickets = core;
    history = core;
    attachments = new FileAttachments(board);
    comments = new FileComments(board);
    prompts = new FilePromptRequests(board);
    promptResponses = new FilePromptResponses(board);
    categories = new FileMemoryCategories(board);
    memories = new FileConnectedMemories(board);
    final FileGoals goalRecords = new FileGoals(board);
    goals = goalRecords;
    testResponses = new FileTestResponses(board, goalRecords);
  }

  /**
   * Rebuilds the location index after an external checkout, merge or manual recovery.
   */
  public void refresh() {
    board.refresh();
  }

  @Override
  public List<Problem> problems() {
    return new TicketIntegrity(this, board).inspect();
  }

  public List<Problem> unresolvedMemories(MemoryService catalog) {
    return new TicketIntegrity(this, board).unresolved(catalog);
  }
}
