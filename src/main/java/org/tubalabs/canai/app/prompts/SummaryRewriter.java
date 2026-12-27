package org.tubalabs.canai.app.prompts;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.memories.SummaryReview.Entry;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Service
@RequiredArgsConstructor
public class SummaryRewriter {
  private final TextOnlyDesign design;
  private final ObjectMapper json;
  private final Set<Request> running = ConcurrentHashMap.newKeySet();

  public PromptReply.Summary suggest(BoardBaseDbo board, Entry entry, String text)
      throws IOException {
    final Request request = new Request(board.id(), entry.id());
    if (!running.add(request)) {
      throw new KnowledgeConflict("A suggestion for this entry is already in progress.");
    }
    try {
      final String data = json.writeValueAsString(Map.of("summary", entry.summary(), "text", text));
      final PromptReply.Summary reply = (PromptReply.Summary) design.run(board,
          PromptType.SUMMARY_REWRITE, new PromptInput.Summary(data, entry.length()));
      entry.validate(reply.summary());
      return reply;
    } finally {
      running.remove(request);
    }
  }

  private record Request(String board, UUID entry) {
  }
}
