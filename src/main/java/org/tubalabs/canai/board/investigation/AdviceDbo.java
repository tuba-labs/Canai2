package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;

record AdviceDbo(UUID id, String board, AdviceTopic topic, Instant created) {
}
