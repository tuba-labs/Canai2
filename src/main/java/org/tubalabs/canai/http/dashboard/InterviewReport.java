package org.tubalabs.canai.http.dashboard;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.tubalabs.canai.board.ticket.input.InterviewResults;

record InterviewReport(InterviewResults investigation, InterviewResults needsInput) {
  @JsonProperty
  public InterviewResults total() {
    return investigation.plus(needsInput);
  }
}
