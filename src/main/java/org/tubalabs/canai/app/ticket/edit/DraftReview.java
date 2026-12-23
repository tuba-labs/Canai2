package org.tubalabs.canai.app.ticket.edit;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.edit.EditBrief.Verdict;
import org.tubalabs.canai.integration.ai.EngineChoice;

record DraftReview(BoardBaseDbo board, EngineChoice engine, Optional<UUID> investigator,
                   EditCalls calls, EditHistory.Session history) {
  List<DraftText> run(EditBrief brief) throws IOException {
    final StringBuilder evidence = new StringBuilder(brief.instructions(investigator.isEmpty()));
    for (int round = 1; round <= 3; round++) {
      final String edit = round + "-edit";
      final List<DraftText> revision = brief.drafts(calls.ask(board, engine,
          history.path().resolve(edit), brief.edit() + evidence, Optional.empty()));
      if (investigator.isEmpty()
          && revision.getFirst().goals().size() > brief.original().getFirst().goals().size()) {
        throw new IllegalArgumentException("A standalone edit cannot add goals.");
      }
      history.save(edit, revision);
      if (investigator.isEmpty()) {
        return revision;
      }
      evidence.append("Edit ").append(round).append(": ").append(AgentJson.encode(revision))
          .append('\n');
      final String review = round + "-review";
      final Verdict verdict = Verdict.parse(calls.ask(board, engine, history.path().resolve(review),
          brief.review() + evidence, investigator));
      history.save(review, verdict);
      if (verdict.accepted()) {
        return revision;
      }
      evidence.append("Review ").append(round).append(": ").append(AgentJson.encode(verdict))
          .append('\n');
    }
    return brief.drafts(calls.ask(board, engine, history.path().resolve("resolution"),
        brief.resolve() + evidence, investigator));
  }
}
