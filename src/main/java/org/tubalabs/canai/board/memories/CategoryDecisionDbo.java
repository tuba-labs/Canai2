package org.tubalabs.canai.board.memories;

import java.util.UUID;

/** The exchange fixes the proposal. The human supplies only review choices. */
public record CategoryDecisionDbo(UUID exchange, String expected, String survivor,
                                  String resolution, String destination, boolean confirm) {
}
