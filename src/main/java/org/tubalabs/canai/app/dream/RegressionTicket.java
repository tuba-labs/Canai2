package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketSubtype;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Allocation;

@Component
@RequiredArgsConstructor
final class RegressionTicket {
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;

  TicketId register(BoardBaseDbo board, DreamRunDbo run, DreamReviewDbo decision,
      Allocation allocation) throws IOException {
    final BoardSettingsDbo defaults = settings.loadTicketDefaults(board);
    final DreamFinding finding = decision.finding();
    final String title = "Fix regression: " + finding.summary();
    final String description = """
        Restore the approved behaviour and add regression coverage for this discrepancy.

        ## Approved requirement (%s)
        %s

        ## Regression
        %s
        %s

        ## Evidence
        %s
        Source: %s
        Testing revision: %s
        Dreaming finding: %s
        """.formatted(decision.entry(), decision.previous(), finding.summary(), finding.reason(),
        finding.evidence(), finding.citation(), run.testing(), decision.id());
    final TicketDraft draft = TicketDraft.builder()
        .title(title.length() <= TicketFields.TITLE_MAX_LENGTH ? title
            : "Fix regression in requirement " + decision.entry())
        .text(description.replace("${attachment:", "{attachment:")).priority(TicketPriority.MEDIUM)
        .ready(false).branchSuffix("").skipDesign(defaults.skipDesignByDefault())
        .aiTests(defaults.aiTestsByDefault()).designEngine(defaults.suggestedDesignEngine()
            .orElseThrow(() -> new IllegalArgumentException("Choose a design engine.")))
        .implementationEngine(defaults.suggestedImplementationEngine()
            .orElseThrow(() -> new IllegalArgumentException("Choose an implementation engine.")))
        .subtype(Optional.of(TicketSubtype.DREAMING_FOLLOWUP)).build();
    final List<String> goals = List.of(
        "Reproduce the case described by " + finding.citation()
            + " and verify the approved behaviour:\n" + decision.previous(),
        "A regression check exposes the discrepancy before the fix and passes afterwards:\n"
            + finding.evidence());
    return tickets.forBoard(board).register(draft, List.of(), goals, List.of(), "Dreaming",
        List.of(), Optional.empty(), List.of(), Optional.empty(), allocation).id();
  }
}
