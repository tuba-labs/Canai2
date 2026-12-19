package org.tubalabs.canai.app.report;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

record ReportedGoalDbo(TicketId ticket, int revision, int position, String text, TestResult result,
                       Optional<OffsetDateTime> tested) {
}
