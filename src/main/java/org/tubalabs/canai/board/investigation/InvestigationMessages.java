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
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@RequiredArgsConstructor
final class InvestigationMessages {
  private static final JsonMapper JSON = new JsonMapper();
  private final InvestigationFiles files;
  private final InvestigationAttachments attachments;
  private final InvestigationExchanges exchanges;
  private final PromotionReceipts receipts;
  private final PromotionAttempts attempts;

  Conversation read(InvestigationDbo item) throws IOException {
    final List<Turn> turns = new ArrayList<>();
    for (final TurnDbo turn : list(item.id())) {
      turns.add(read(turn));
    }
    return new Conversation(item, List.copyOf(turns));
  }

  List<TurnDbo> list(UUID id) throws IOException {
    final List<TurnDbo> result = new ArrayList<>();
    for (final Path dir : files.children(files.home(id).resolve("messages"))) {
      final TurnDbo turn = files.read(dir.resolve("metadata.yml"), TurnDbo.class);
      if (!turn.investigationId().equals(id) || !files.turn(turn).equals(dir)) {
        throw new IOException("Invalid message identity.");
      }
      result.add(turn);
    }
    result.sort(Comparator.comparingInt(TurnDbo::sequence));
    return List.copyOf(result);
  }

  TurnDbo append(Conversation chat, Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine) throws IOException {
    final UUID id = chat.header().id();
    final TurnDbo turn = new TurnDbo(id, UUID.randomUUID(), chat.turns().size() + 1, kind,
        Instant.now(), initialEngine);
    final Path parent = files.turn(turn).getParent();
    files.createDirectories(parent);
    final Path staging = Files.createTempDirectory(parent, ".message-");
    try {
      stage(staging, turn, text, uploads, chat);
      Files.move(staging, files.turn(turn));
      return turn;
    } finally {
      if (files.directory(staging)) {
        files.discard(staging);
      }
    }
  }

  void create(Conversation chat, Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine) throws IOException {
    final InvestigationDbo item = chat.header();
    final Path destination = files.home(item.id());
    if (files.occupied(destination)) {
      throw new InvestigationConflict("This investigation already exists. Reload to continue.");
    }
    files.prepareIgnoredDirectory(files.root);
    final Path staging = Files.createTempDirectory(files.root, ".investigation-");
    try {
      final TurnDbo turn = new TurnDbo(item.id(), UUID.randomUUID(), 1, kind,
          item.created(), initialEngine);
      files.save(staging.resolve("investigation.yml"), item);
      stage(staging.resolve("messages").resolve(turn.id().toString()), turn, text, uploads, chat);
      Files.move(staging, destination);
    } finally {
      if (files.directory(staging)) {
        files.discard(staging);
      }
    }
  }

  private void stage(Path staging, TurnDbo turn, String text, List<TicketAttachmentUpload> uploads,
      Conversation chat) throws IOException {
    files.save(staging.resolve("metadata.yml"), turn);
    files.writeText(staging.resolve("message.md"), text);
    attachments.stage(staging, turn.id(), uploads);
    final ExchangeDbo exchange = ExchangeDbo.begin(turn.id(), 1).toBuilder()
        .beforeContext(turn.kind() == Kind.COMPACT ? chat.context() : Optional.empty()).build();
    files.save(staging.resolve("attempts").resolve(exchange.id().toString())
        .resolve("metadata.yml"), exchange);
  }

  Turn read(TurnDbo message) throws IOException {
    final List<ExchangeDbo> history = exchanges.history(message);
    final ExchangeDbo current = history.getLast();
    String answer = "";
    List<PromptReply.Proposal> drafts = List.of();
    if (current.status() == Status.COMPLETED && message.kind() != Kind.COMPACT
        && message.kind() != Kind.REJECT) {
      final String raw = files.text(files.attempt(message, current).resolve("response.txt"));
      if (message.kind().answer()) {
        answer = JSON.readValue(raw, PromptReply.Answer.class).answer();
      } else {
        drafts = JSON.readValue(raw, PromptReply.Proposals.class).tickets();
      }
    }
    return new Turn(message, files.text(files.turn(message).resolve("message.md")),
        attachments.list(message), current, answer, drafts, receipts.list(message),
        attempts.pending(message).stream().flatMap(batch -> batch.items().stream())
            .map(PromotionAttempt.Item::selection).toList(), history);
  }
}
