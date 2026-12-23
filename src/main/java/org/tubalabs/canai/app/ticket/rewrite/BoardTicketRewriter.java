package org.tubalabs.canai.app.ticket.rewrite;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.ticket.edit.DraftEditing;
import org.tubalabs.canai.app.ticket.edit.DraftText;
import org.tubalabs.canai.app.ticket.execution.TicketHarnessRunner;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.prompts.BoardPromptService;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.prompts.TicketRewriteInput;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Service
@RequiredArgsConstructor
public class BoardTicketRewriter {
  private final BoardPromptManager prompts;
  private final BoardTicketManager tickets;
  private final TicketHarnessRunner runner;
  private final DraftEditing editing;

  public record Suggestion(@JsonUnwrapped PromptReply.Rewrite draft,
                           @JsonInclude(JsonInclude.Include.NON_EMPTY) String warning) {
  }

  private Suggestion edit(BoardBaseDbo board, TicketRewriteInput input, PromptReply.Rewrite draft) {
    final DraftEditing.Result result = editing.rewrite(board, input, draft);
    final DraftText copy = result.drafts().getFirst();
    return new Suggestion(draft.toBuilder().title(copy.title()).text(copy.text())
        .proposedTestableGoals(copy.goals()).build(), result.failed() ? DraftEditing.WARNING : "");
  }

  public Suggestion suggest(BoardBaseDbo board, TicketRewriteDraft draft,
      TicketRewriteInput input, Consumer<HarnessProgress> updates) throws IOException {
    final TicketPromptResponseService responses = tickets.forBoard(board).promptResponses();
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.TICKET_REWRITE,
        input.prompt(draft.candidate(), List.of(), false));
    final TicketPromptRequestDbo request = draft.begin(prompt, input.ticket().designEngine());
    final PromptReply.Rewrite suggestion = (PromptReply.Rewrite) runner.run(board, prompt, request,
        Access.READ_ONLY,
        response -> draft.finish(responses.priced(request.requestedEngine(), response))
            .ifPresent(responses::record), updates, Attempt.interactive(board.id(), request.id(),
                request.requestedEngine(), request.type().name(), input.categories()));
    if (draft.registered().isPresent()) {
      return new Suggestion(suggestion, "");
    }
    final Suggestion reviewed = edit(board, input, suggestion);
    return draft.registered().isPresent() ? new Suggestion(suggestion, "") : reviewed;
  }

  public Suggestion suggest(BoardBaseDbo board, TicketId id, long version,
      String childrenRevision, TicketRewriteInput input, Consumer<HarnessProgress> updates)
      throws IOException {
    final BoardPromptService service = prompts.forBoard(board);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Exchange exchange = store.readConsistently(id, () -> {
      final TicketMetadata metadata = store.metadata(id);
      if (store.batches().pending(id).isPresent()
          || metadata.status() != TicketStatus.TODO || metadata.version() != version
          || !store.children(id).revision().equals(childrenRevision)) {
        throw new TicketOptimisticLockingException(
            "Reopen the ticket to rewrite the latest draft.");
      }
      final List<String> paths = store.attachments()
          .repositoryPaths(id, input.retained()::contains).stream()
          .map(path -> store.checkout().resolve(path).toString()).toList();
      if (paths.size() != input.retained().size()) {
        throw new TicketOptimisticLockingException("Reopen the ticket to review its attachments.");
      }
      final RenderedPrompt prompt = service.render(PromptType.TICKET_REWRITE,
          input.prompt(id, paths, true));
      return new Exchange(prompt, store.prompts().create(id, prompt.type(),
          input.ticket().designEngine(), prompt.text(), prompt.contextRevision()));
    });
    final PromptReply.Rewrite suggestion = (PromptReply.Rewrite) runner.run(board,
        exchange.prompt(), exchange.request(), Access.READ_ONLY, store.promptResponses()::record,
        updates);
    return new Suggestion(suggestion, "");
  }

  private record Exchange(RenderedPrompt prompt, TicketPromptRequestDbo request) {
  }
}
