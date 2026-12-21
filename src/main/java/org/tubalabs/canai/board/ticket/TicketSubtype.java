package org.tubalabs.canai.board.ticket;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Registration provenance for statistics. TicketType alone selects the workflow. */
public enum TicketSubtype {
  @JsonProperty("dreaming-followup")
  DREAMING_FOLLOWUP
}
