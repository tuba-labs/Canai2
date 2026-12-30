package org.tubalabs.canai.http.investigation.context;

import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.investigation.FirstContext;
import org.tubalabs.canai.board.investigation.InvestigationTicket;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

@Component
@RequiredArgsConstructor
public class ContextCapture {
  private final BoardPromptManager prompts;
  private final BoardMemoryManager memories;
  private final InvestigationManager investigations;
  private final HarnessRegistry harnesses;
  private final BoardSettingsManager settings;

  public Optional<FirstContext> capture(BoardBaseDbo board, String input, String proposal,
      String proposalId, Optional<InvestigationTicket> linked) throws IOException {
    if (input == null && proposal == null) {
      return Optional.empty();
    }
    if (linked.filter(InvestigationTicket::privateTicket).isPresent()) {
      throw ContextSelection.unavailable();
    }
    final ContextSelection selected = input == null ? ContextSelection.empty()
        : ContextSelection.parse(input);
    final boolean knowledge = !selected.products().isEmpty() || !selected.lessons().isEmpty()
        || !selected.categories().isEmpty();
    final KnowledgeVersion version = !memories.disabled(board)
        && (knowledge || !selected.tickets().isEmpty()) ? memories.current(board)
        : KnowledgeVersion.disabled();
    final StringBuilder text = new StringBuilder();
    Optional<UUID> source = Optional.empty();
    if (proposal != null) {
      memories.requireEnabled(board);
      if (proposalId != null) {
        final UUID id = UUID.fromString(proposalId);
        if (memories.suggestionsForBoard(board).pending().stream()
            .anyMatch(review -> review.suggestion().id().equals(id) && review.canSplit())) {
          source = Optional.of(id);
        }
      }
      text.append(ProposalContext.read(proposal)).append('\n');
    }
    try {
      for (final TicketId id : selected.tickets()) {
        if (linked.map(InvestigationTicket::id).filter(id::equals).isPresent()) {
          continue;
        }
        final InvestigationTicket ticket = prompts.forBoard(board).investigationTicket(id, version);
        if (ticket.privateTicket()) {
          throw ContextSelection.unavailable();
        }
        text.append("\nTicket ").append(id).append('\n').append(ticket.text()).append('\n');
      }
      if (knowledge) {
        SelectedKnowledge.append(text, memories.forBoard(board), version.snapshot(), selected,
            settings.boardOverrides(board).factLimit());
      }
      if (!selected.investigations().isEmpty()) {
        if (!supportsReferences(board)) {
          throw new IllegalArgumentException("Investigation references need an MCP engine.");
        }
        for (final UUID id : selected.investigations()) {
          text.append("\nInvestigation ").append(id).append(" · ")
              .append(investigations.ordinary(board).title(id)).append('\n');
        }
      }
    } catch (final NoSuchElementException missing) {
      throw new IllegalArgumentException("A selected item is no longer available.", missing);
    }
    return Optional.of(new FirstContext(EvidenceText.withoutCredentials(text.toString()),
        selected.investigations(), List.copyOf(selected.categories()), version.revision(), source));
  }

  boolean supportsReferences(BoardBaseDbo board) throws IOException {
    return settings.loadTicketDefaults(board).suggestedInvestigationEngine()
        .flatMap(choice -> harnesses.find(choice.harness())).filter(Harness::supportsBoardMcp)
        .isPresent();
  }
}
