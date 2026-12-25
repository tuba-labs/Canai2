package org.tubalabs.canai.app.investigation;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Continuation;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;

/** Application-owned data needed to collect one turn without refreshing Git or rendering again. */
record InvestigationResume(String board, String registration, UUID chat, boolean local,
                           UUID attempt, EngineChoice choice, Optional<HarnessThread> thread,
                           Optional<PromptType> type, Optional<ResponseContract.Snapshot> contract,
                           Optional<String> revision, Set<UUID> references) {
  static InvestigationResume capture(BoardBaseDbo board, Conversation chat, boolean local,
      HarnessRequest request, Optional<RenderedPrompt> prompt, Optional<String> revision,
      Set<UUID> references) {
    return new InvestigationResume(board.id(), BoardMcpAccess.registration(board),
        chat.header().id(), local, chat.latest().orElseThrow().attempt().id(), request.choice(),
        request.thread(), prompt.map(RenderedPrompt::type),
        prompt.map(value -> value.contract().snapshot()), revision, references);
  }

  HarnessRequest bind(HarnessRequest request, boolean attach) {
    return request.toBuilder()
        .continuation(new Continuation(attempt, AgentJson.encode(this), attach)).build();
  }
}
