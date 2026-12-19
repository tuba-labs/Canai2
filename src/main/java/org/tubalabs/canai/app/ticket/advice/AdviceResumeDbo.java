package org.tubalabs.canai.app.ticket.advice;

import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Local, single-use evidence of the last validated turn in an independent conversation. */
@Builder(toBuilder = true)
record AdviceResumeDbo(String board, AdviceTopic topic, UUID exchange, EngineChoice engine,
                       UUID thread) {
}
