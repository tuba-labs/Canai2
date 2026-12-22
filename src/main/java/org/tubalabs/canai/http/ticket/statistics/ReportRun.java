package org.tubalabs.canai.http.ticket.statistics;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Request;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.http.TokenBreakdown;
import org.tubalabs.canai.http.ticket.TimingBreakdown;

record ReportRun(String stage, OffsetDateTime started, TokenBreakdown usage,
                 Optional<TimingBreakdown> timing) {
  static ReportRun from(TicketRunEstimate estimate) {
    final Request request = estimate.exchange().request();
    final Optional<Response> response = estimate.exchange().response();
    final String stage = StatisticsRun.stage(request.type());
    final String suffix = response.map(item -> item.successfullyCalled() ? "" : " · Failed")
        .orElse(" · No response");
    return new ReportRun(stage + suffix, request.timestamp(),
        TokenBreakdown.from(TicketUsage.summarize(List.of(estimate))),
        response.flatMap(Response::timing).map(TimingBreakdown::of));
  }
}
