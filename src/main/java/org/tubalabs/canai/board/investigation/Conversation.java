package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;

/** A read model. Only completed chat turns advance the conversation's provider session. */
public record Conversation(InvestigationDbo header, List<Turn> turns) {
  public Optional<Turn> latest() {
    return turns.isEmpty() ? Optional.empty() : Optional.of(turns.getLast());
  }

  public Optional<ExchangeDbo> lastAnswer() {
    return turns.reversed().stream().filter(turn -> turn.message().kind() == Kind.CHAT)
        .map(Turn::attempt).filter(attempt -> attempt.status() == Status.COMPLETED).findFirst();
  }

  public String revision() {
    return header.modified() + latest().map(turn -> "/" + turn.attempt().id()
        + "/" + turn.attempt().status() + "/" + turn.promotions() + "/"
        + turn.pending().size()).orElse("");
  }

  public Stream<InvestigationFileDbo> files() {
    return turns.stream().flatMap(turn -> turn.attachments().stream());
  }

  public InvestigationFileDbo file(UUID id) {
    return files().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
  }

  public record Turn(TurnDbo message, String text, List<InvestigationFileDbo> attachments,
                     ExchangeDbo attempt, String answer, List<Proposal> proposals,
                     List<PromotionDbo> promotions,
                     List<InvestigationPromotion.Selection> pending) {
  }
}
