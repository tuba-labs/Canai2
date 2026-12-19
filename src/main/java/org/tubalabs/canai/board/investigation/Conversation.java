package org.tubalabs.canai.board.investigation;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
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

  public Turn suggestions(UUID turnId) {
    if (header.archived()) {
      throw new InvestigationConflict("Reopen the investigation before creating tickets.");
    }
    return latest().filter(turn -> turn.message().id().equals(turnId))
        .orElseThrow(() -> new InvestigationConflict("Reopen the latest ticket suggestions."));
  }

  public Optional<ExchangeDbo> lastAnswer() {
    return turns.reversed().stream().filter(turn -> turn.message().kind() == Kind.CHAT)
        .map(Turn::attempt).filter(attempt -> attempt.status() == Status.COMPLETED).findFirst();
  }

  public String revision() {
    return revision(header, latest().map(Turn::attempt),
        latest().map(Turn::promotions).orElse(List.of()),
        latest().map(turn -> !turn.pending().isEmpty()).orElse(false));
  }

  static String revision(InvestigationDbo header, Optional<ExchangeDbo> latest,
      List<PromotionDbo> receipts, boolean pending) {
    final String base = header.modified() + latest.map(attempt -> "/" + attempt.id()
        + "/" + attempt.status()).orElse("");
    if (receipts.isEmpty() && !pending) {
      return base;
    }
    final String state = receipts.stream().sorted(Comparator.comparing(PromotionDbo::id))
        .toList() + "/" + pending;
    return base + "/review/" + UUID.nameUUIDFromBytes(state.getBytes(StandardCharsets.UTF_8));
  }

  public boolean sameSuggestions(String revision, UUID turn) {
    final Turn current = suggestions(turn);
    final String base = revision(header, Optional.of(current.attempt()), List.of(), false);
    return revision != null && revision.split("/review/", 2)[0].equals(base)
        && current.pending().isEmpty();
  }

  public boolean alreadyPublished(String revision, UUID turn, int number) {
    return sameSuggestions(revision, turn) && suggestions(turn).promotions().stream()
        .anyMatch(receipt -> receipt.number() == number && receipt.published());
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
    public Proposal proposal(int number) {
      if (number < 1 || number > proposals.size()) {
        throw new IllegalArgumentException("Unknown ticket suggestion.");
      }
      return proposals.get(number - 1);
    }
  }
}
