package org.tubalabs.canai.app.ticket.edit;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationExchanges;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TicketOrder;
import org.tubalabs.canai.board.prompts.TicketRewriteInput;
import org.tubalabs.canai.board.prompts.context.InvestigationContext;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Rewrite;

@Service
@Slf4j
@RequiredArgsConstructor
public class DraftEditing {
  public static final String WARNING = InvestigationExchanges.REVIEW_WARNING;
  private final BoardSettingsManager settings;
  private final EditHistory history;
  private final EditCalls calls;

  public record Result(List<DraftText> drafts, boolean failed) {
  }

  public Result rewrite(BoardBaseDbo board, TicketRewriteInput input, Rewrite draft) {
    final DraftText original = new DraftText(1, draft.title(), draft.text(),
        draft.proposedTestableGoals());
    return edit(board, input.ticket().designEngine(), List.of(original), Optional.empty(),
        () -> new EditBrief("Original standalone input (goals are human and read-only):\n"
            + AgentJson.encode(input) + "\nGenerated draft:\n" + AgentJson.encode(draft),
            List.of(original), null, false, Set.of()));
  }

  public Result investigation(BoardBaseDbo board, InvestigationStore store, Conversation chat,
      EngineChoice engine, Optional<UUID> investigator, String response, List<DraftText> original,
      List<?> drafts) {
    if (investigator.isEmpty()) {
      return new Result(original, true);
    }
    final Turn turn = chat.latest().orElseThrow();
    return edit(board, engine, original, investigator, () -> {
      final TicketTemplate template = turn.message().order().map(TicketOrder::template)
          .orElse(null);
      // Re-read accepted live messages that arrived while the drafting turn was running.
      final Conversation discussion = turn.message().automatic() ? chat
          : store.read(chat.header().id());
      final String context = store.sourceContext(chat.header())
          + "\n" + InvestigationContext.editTranscript(discussion)
          + "\nAttachments: " + AgentJson.encode(discussion.files().toList())
          + "\nDrafting response: " + response
          + "\nTemplate: " + AgentJson.encode(template)
          + "\nFull drafts (other fields are fixed): " + AgentJson.encode(drafts);
      return new EditBrief(context, original, template,
          turn.message().automatic(), turn.assignments().stream().map(Assignment::number)
              .collect(Collectors.toSet()));
    });
  }

  private Result edit(BoardBaseDbo board, EngineChoice engine, List<DraftText> originals,
      Optional<UUID> investigator, Source source) {
    try {
      if (!settings.boardOverrides(board).editTicketDrafts()) {
        // A staged investigation that requires review cannot count a skipped call as approval.
        return new Result(originals, investigator.isPresent());
      }
      final EditHistory.Session session = history.begin(board);
      session.save("original", originals);
      try {
        final DraftReview review = new DraftReview(board, engine, investigator, calls, session);
        final List<DraftText> edited = review.run(source.load());
        session.save("final", edited);
        return new Result(edited, false);
      } catch (final RuntimeException | IOException failure) {
        session.save("fallback", WARNING);
        session.save("final", originals);
        throw failure;
      }
    } catch (final RuntimeException | IOException failure) {
      log.warn("Independent ticket editing failed on board {}", board.id(), failure);
      return new Result(originals, true);
    }
  }

  @FunctionalInterface
  private interface Source {
    EditBrief load() throws IOException;
  }
}
