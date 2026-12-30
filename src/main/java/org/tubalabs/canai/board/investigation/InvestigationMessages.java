package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.ticket.StoredTicketTypes;
import org.tubalabs.canai.board.ticket.template.TemplateSnapshot;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@RequiredArgsConstructor
final class InvestigationMessages {
  private static final JsonMapper JSON = JsonMapper.builder()
      .addHandler(new StoredTicketTypes()).build();
  private final InvestigationFiles files;
  private final InvestigationAttachments attachments;
  private final InvestigationLive live;
  private final InvestigationCategories categories;
  private final InvestigationExchanges exchanges;
  private final PromotionReceipts receipts;
  private final PromotionAttempts attempts;
  private final SuggestionRejections rejections;

  Conversation read(InvestigationDbo item) throws IOException {
    final List<Turn> turns = new ArrayList<>();
    for (final TurnDbo turn : list(item.id())) {
      turns.add(read(turn));
    }
    final Optional<Turn> latest = turns.reversed().stream()
        .filter(turn -> turn.message().kind() == Kind.CHAT).findFirst();
    return new Conversation(item, List.copyOf(turns), latest.isEmpty() ? List.of()
        : categories.selection(latest.orElseThrow().message()));
  }

  List<TurnDbo> list(UUID id) throws IOException {
    final List<TurnDbo> result = new ArrayList<>();
    for (final Path dir : files.children(files.home(id).resolve("messages"))) {
      final TurnDbo turn = files.read(dir.resolve("metadata.yml"), TurnDbo.class);
      if (!turn.investigationId().equals(id) || !files.turn(turn).equals(dir)) {
        throw new IOException("Invalid message identity.");
      }
      if (turn.order().map(TicketOrder::templateRevision).isPresent()) {
        final TicketOrder order = turn.order().orElseThrow();
        final TicketTemplate template = new TemplateSnapshot(files, dir.resolve("template")).read();
        if (!template.fields().revision().equals(order.templateRevision())) {
          throw new IOException("Invalid investigation template revision.");
        }
        result.add(turn.toBuilder().order(Optional.of(order.toBuilder()
            .template(template).build())).build());
      } else {
        result.add(turn);
      }
    }
    result.sort(Comparator.comparingInt(TurnDbo::sequence));
    return List.copyOf(result);
  }

  TurnDbo append(Conversation chat, InvestigationMessage message) throws IOException {
    final UUID id = chat.header().id();
    final TurnDbo turn = new TurnDbo(id, UUID.randomUUID(), chat.turns().size() + 1, message.kind(),
        Instant.now(), message.initialEngine(), message.interview(), message.order(),
        message.results(), Optional.empty());
    final Path parent = files.turn(turn).getParent();
    files.createDirectories(parent);
    final Path staging = Files.createTempDirectory(parent, ".message-");
    try {
      stage(staging, turn, message, chat);
      Files.move(staging, files.turn(turn));
      return turn;
    } finally {
      if (files.directory(staging)) {
        files.discard(staging);
      }
    }
  }

  void create(Conversation chat, InvestigationMessage message) throws IOException {
    final InvestigationDbo item = chat.header();
    final Path destination = files.home(item.id());
    if (files.occupied(destination)) {
      throw new InvestigationConflict("This investigation already exists. Reload to continue.");
    }
    files.prepareIgnoredDirectory(files.root);
    final Path staging = Files.createTempDirectory(files.root, ".investigation-");
    try {
      final TurnDbo turn = new TurnDbo(item.id(), UUID.randomUUID(), 1, message.kind(),
          item.created(), message.initialEngine()).toBuilder()
          .sourceProposal(message.context().flatMap(FirstContext::proposal)).build();
      files.save(staging.resolve("investigation.yml"), item);
      if (message.context().isPresent()) {
        new InvestigationReferences(files).stage(staging, item.id(), message.context().get());
      }
      if (message.ticket().isPresent()) {
        files.writeText(staging.resolve("ticket.md"), message.ticket().get().text());
      }
      final String revision = message.context().map(FirstContext::knowledgeRevision)
          .filter(value -> !value.isEmpty())
          .or(() -> message.ticket().map(InvestigationTicket::knowledgeRevision)).orElse("");
      if (!revision.isEmpty()) {
        files.writeText(staging.resolve("knowledge-revision.txt"), revision);
      }
      if (message.dream().isPresent()) {
        files.writeText(staging.resolve("dream.md"), message.dream().get().evidence());
      }
      stage(staging.resolve("messages").resolve(turn.id().toString()), turn, message, chat);
      Files.move(staging, destination);
    } finally {
      if (files.directory(staging)) {
        files.discard(staging);
      }
    }
  }

  private void stage(Path staging, TurnDbo turn, InvestigationMessage message,
      Conversation chat) throws IOException {
    final Optional<TicketTemplate> template = turn.order().map(TicketOrder::template);
    if (template.isPresent()) {
      new TemplateSnapshot(files, staging.resolve("template")).save(template.get());
    }
    files.save(staging.resolve("metadata.yml"), turn);
    files.writeText(staging.resolve("message.md"), message.text());
    categories.stage(staging, turn.id(), message.selection(chat));
    if (message.context().isPresent()) {
      categories.stage(staging.resolve("context"), turn.id(), message.context().get().categories());
    }
    attachments.stage(staging, turn.id(), message.uploads());
    final ExchangeDbo exchange = ExchangeDbo.begin(turn.id(), 1).toBuilder()
        .beforeContext(turn.kind() == Kind.COMPACT ? chat.context() : Optional.empty()).build();
    files.save(staging.resolve("attempts").resolve(exchange.id().toString())
        .resolve("metadata.yml"), exchange);
  }

  Turn read(TurnDbo message) throws IOException {
    final List<ExchangeDbo> history = exchanges.history(message);
    final ExchangeDbo current = history.getLast();
    String answer = "";
    int estimate = 0;
    boolean knowledgeProposals = false;
    Optional<PromptReply.Split> split = Optional.empty();
    List<InvestigationFileDbo> answerFiles = List.of();
    Optional<CategoryChange> change = Optional.empty();
    Optional<KnowledgeRequest> request = Optional.empty();
    Optional<PromptReply.Interview> assessment = Optional.empty();
    Optional<BacklogPlan> plan = Optional.empty();
    List<PromptReply.Proposal> drafts = List.of();
    List<PromptReply.CreationPlan.Assignment> assignments = List.of();
    if (current.status() == Status.COMPLETED && message.kind() != Kind.COMPACT
        && message.kind() != Kind.REJECT) {
      final Path path = files.attempt(message, current);
      final String raw = files.text(path.resolve("response.txt"));
      final InvestigationSuggestions suggestions = new InvestigationSuggestions(files);
      plan = suggestions.plan(path, message, current.id());
      if (plan.isPresent()) {
        assignments = plan.get().assignments();
        message = message.toBuilder().order(Optional.of(plan.get().order())).build();
      }
      if (message.interview().isPresent()) {
        final PromptReply.Interview reply = JSON.readValue(raw, PromptReply.Interview.class);
        answer = reply.markdown();
        assessment = Optional.of(reply);
      } else if (message.automatic() && plan.isEmpty()) {
        final PromptReply.CreationPlan legacy = JSON.readValue(raw, PromptReply.CreationPlan.class);
        answer = legacy.answer();
        assignments = legacy.assignments();
      } else {
        final boolean legacyDrafts = !message.kind().answer() && !message.automatic()
            && !files.directory(path.resolve("drafts"));
        if (!legacyDrafts) {
          final PromptReply.Answer reply = JSON.readValue(raw, PromptReply.Answer.class);
          answer = reply.answer();
          split = Optional.ofNullable(reply.split());
          knowledgeProposals = message.kind() == Kind.CHAT && !message.automatic()
              && (!reply.proposedProductKnowledge().isEmpty() || !reply.lessons().isEmpty());
          if (reply.plan() != null) {
            estimate = reply.plan().estimate();
          }
          if (!reply.files().isEmpty()) {
            answerFiles = attachments.answer(message, current, reply.files());
          }
          if (message.kind() == Kind.CHAT && !files.occupied(path.resolve("category.yml"))) {
            change = Optional.ofNullable(reply.categoryChange());
          }
          if (message.kind() == Kind.CHAT && !files.occupied(path.resolve("knowledge.yml"))) {
            final Path file = path.resolve("suggestion.yml");
            request = files.regular(file) ? Optional.of(files.read(file, KnowledgeRequest.class))
                : Optional.ofNullable(reply.saveRequest());
          }
        }
        final List<PromptReply.Proposal> proposals = legacyDrafts
            ? JSON.readValue(raw, PromptReply.Proposals.class).tickets()
            : suggestions.drafts(path, current);
        drafts = message.order().map(order -> proposals.stream().map(order::apply).toList())
            .orElse(proposals);
      }
    }
    return new Turn(message, files.text(files.turn(message).resolve("message.md")),
        attachments.list(message), current, answer, drafts,
        message.automatic() ? List.of() : receipts.list(message),
        message.automatic() ? List.of() : attempts.pending(message).stream()
            .flatMap(batch -> batch.items().stream())
            .map(PromotionAttempt.Item::selection).toList(), history, categories.list(message),
        assessment, request, live.list(message, history), plan, change, assignments, answerFiles,
        drafts.isEmpty() ? List.of() : rejections.list(message, current), estimate,
        knowledgeProposals, split);
  }
}
