package org.tubalabs.canai.board.investigation;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.integration.ai.ContextUsage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Interview;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Split;

/** A read model. Only completed chat turns advance the conversation's provider session. */
public record Conversation(InvestigationDbo header, List<Turn> turns, List<String> categories) {
  public Conversation(InvestigationDbo header, List<Turn> turns) {
    this(header, turns, turns.reversed().stream().filter(turn -> turn.message().kind() == Kind.CHAT)
        .findFirst().map(Turn::categories).orElse(List.of()));
  }

  public boolean discovering() {
    return !header.privateChat() && turns.size() == 1
        && turns.getFirst().message().kind() == Kind.CHAT
        && turns.getFirst().message().interview().isEmpty()
        && turns.getFirst().text().startsWith(SubtaskList.QUESTION + "\nUser reply: ");
  }

  public Optional<Turn> latest() {
    return turns.isEmpty() ? Optional.empty() : Optional.of(turns.getLast());
  }

  public Optional<UUID> sourceProposal() {
    return turns.stream().findFirst().flatMap(turn -> turn.message().sourceProposal());
  }

  Optional<Turn> latestMessage() {
    return latestMessage(turns);
  }

  static Optional<Turn> latestMessage(List<Turn> turns) {
    return turns.reversed().stream().filter(turn -> turn.message().kind() != Kind.COMPACT)
        .findFirst();
  }

  public Optional<Turn> plan() {
    return latest().filter(turn -> header.yolo() && turn.message().kind() == Kind.PLAN
        && turn.attempt().status() == Status.COMPLETED);
  }

  public Optional<RequirementsInterview> interview() {
    return RequirementsInterview.active(header, turns);
  }

  public Turn categoryRequest(UUID exchange) {
    if (header.sourceCategory().isEmpty() || header.archived()) {
      throw new InvestigationConflict("Review changes in an open category investigation.");
    }
    return turns.stream().filter(turn -> turn.attempt().id().equals(exchange)
        && turn.categoryChange().isPresent()).findFirst()
        .orElseThrow(() -> new InvestigationConflict("This change is no longer pending."));
  }

  public Turn request(UUID exchange) {
    if (header.privateChat() || header.archived()) {
      throw new InvestigationConflict("Review requests in an open board investigation.");
    }
    return turns.stream().filter(turn -> turn.attempt().id().equals(exchange)
        && turn.saveRequest().isPresent()).findFirst()
        .orElseThrow(() -> new InvestigationConflict("This save request is no longer available."));
  }

  public Turn suggestions(UUID turnId) {
    if (header.privateChat()) {
      throw new InvestigationConflict("Private investigations cannot create tickets.");
    }
    if (header.archived()) {
      throw new InvestigationConflict("Reopen the investigation before creating tickets.");
    }
    return latestMessage().filter(turn -> !turn.message().automatic()
        && turn.message().id().equals(turnId))
        .orElseThrow(() -> new InvestigationConflict("Reopen the latest ticket suggestions."));
  }

  public Optional<ExchangeDbo> lastAnswer() {
    return answers().map(Turn::attempt).findFirst();
  }

  /** Interview turns may use a different model or even a different provider session. */
  public Optional<ExchangeDbo> lastDiscussion() {
    return answers().filter(turn -> turn.message().interview().isEmpty())
        .map(Turn::attempt).findFirst();
  }

  public Optional<ExchangeDbo> lastAnswerFor(EngineChoice choice) {
    return answers().map(Turn::attempt)
        .filter(answer -> answer.engine().map(EngineChoice::harness)
            .filter(id -> id.equals(choice.harness())).isPresent())
        .findFirst();
  }

  private Stream<Turn> answers() {
    return turns.reversed().stream().filter(turn -> turn.message().kind() == Kind.CHAT)
        .filter(turn -> turn.attempt().status() == Status.COMPLETED);
  }

  // A completed compaction without fresh telemetry invalidates the preceding measurement.
  Optional<ContextUsage> context() {
    final Optional<UUID> discussion = lastDiscussion().flatMap(ExchangeDbo::thread);
    return turns.reversed().stream()
        .filter(turn -> turn.message().kind() == Kind.CHAT || turn.message().kind() == Kind.COMPACT)
        .map(Turn::attempt).filter(attempt -> attempt.status() == Status.COMPLETED)
        .filter(attempt -> attempt.thread().equals(discussion))
        .findFirst().flatMap(ExchangeDbo::context);
  }

  public String revision() {
    final Optional<Turn> message = latestMessage();
    return revision(header, message.map(Turn::attempt), latest().map(Turn::attempt),
        message.map(Turn::promotions).orElse(List.of()),
        message.map(Turn::rejected).orElse(List.of()),
        message.map(turn -> !turn.pending().isEmpty()).orElse(false));
  }

  static String revision(InvestigationDbo header, Optional<ExchangeDbo> message,
      Optional<ExchangeDbo> latest, List<PromotionDbo> receipts, List<Integer> rejected,
      boolean pending) {
    final String compact = message.equals(latest) ? ""
        : "/compact" + attemptKey(latest.orElseThrow());
    final String base = header.modified() + message.map(Conversation::attemptKey).orElse("")
        + compact;
    if (receipts.isEmpty() && rejected.isEmpty() && !pending) {
      return base;
    }
    final String state = receipts.stream().sorted(Comparator.comparing(PromotionDbo::id))
        .toList() + "/" + pending + (rejected.isEmpty() ? "" : "/" + rejected);
    return base + "/review/" + UUID.nameUUIDFromBytes(state.getBytes(StandardCharsets.UTF_8));
  }

  private static String attemptKey(ExchangeDbo attempt) {
    return "/" + attempt.id() + "/" + attempt.status();
  }

  public boolean sameSuggestions(String revision, UUID turn) {
    final Turn current = suggestions(turn);
    final String base = header.modified() + attemptKey(current.attempt());
    return revision != null && revision.split("/(?:review|compact)/", 2)[0].equals(base)
        && current.pending().isEmpty();
  }

  public boolean alreadyPublished(String revision, UUID turn, int number) {
    return sameSuggestions(revision, turn) && suggestions(turn).promotions().stream()
        .anyMatch(receipt -> receipt.number() == number && receipt.published());
  }

  public Stream<InvestigationFileDbo> files() {
    return turns.stream().mapMulti((turn, files) -> {
      turn.attachments().forEach(files);
      turn.live().forEach(entry -> entry.attachments().forEach(files));
      turn.answerFiles().forEach(files);
    });
  }

  public InvestigationFileDbo file(UUID id) {
    return files().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
  }

  public record LiveEntry(LiveEntryDbo item, String text, List<InvestigationFileDbo> attachments) {
  }

  public record Turn(TurnDbo message, String text, List<InvestigationFileDbo> attachments,
                     ExchangeDbo attempt, String answer, List<Proposal> proposals,
                     List<PromotionDbo> promotions,
                     List<InvestigationPromotion.Selection> pending, List<ExchangeDbo> attempts,
                     List<String> categories, Optional<Interview> assessment,
                     Optional<KnowledgeRequest> saveRequest, List<LiveEntry> live,
                     Optional<BacklogPlan> backlogPlan, Optional<CategoryChange> categoryChange,
                     List<CreationPlan.Assignment> assignments,
                     List<InvestigationFileDbo> answerFiles, List<Integer> rejected,
                     int estimate, boolean knowledgeProposals, Optional<Split> split) {
    public Turn(TurnDbo message, String text, List<InvestigationFileDbo> attachments,
        ExchangeDbo attempt, String answer, List<Proposal> proposals,
        List<PromotionDbo> promotions, List<InvestigationPromotion.Selection> pending) {
      this(message, text, attachments, attempt, answer, proposals, promotions, pending,
          List.of(attempt), List.of(), Optional.empty(), Optional.empty(), List.of(),
          Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), 0, false,
          Optional.empty());
    }

    public Proposal proposal(int number) {
      if (rejected.contains(number)) {
        throw new InvestigationConflict("Ticket suggestion " + number + " was rejected.");
      }
      if (number < 1 || number > proposals.size()) {
        throw new IllegalArgumentException("Unknown ticket suggestion.");
      }
      return proposals.get(number - 1);
    }
  }
}
