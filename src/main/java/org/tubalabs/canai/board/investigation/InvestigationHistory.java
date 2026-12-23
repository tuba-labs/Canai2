package org.tubalabs.canai.board.investigation;

import java.util.List;

/** A report snapshot without prompts, replies, files or live discussion. */
public record InvestigationHistory(InvestigationDbo header, List<String> categories,
                                   List<Turn> turns) {
  public record Turn(TurnDbo message, List<ExchangeDbo> attempts) {
  }
}
