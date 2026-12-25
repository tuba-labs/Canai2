package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionAttempt.Item;
import org.tubalabs.canai.board.ticket.StoredTicketTypes;

@RequiredArgsConstructor
final class PromotionAttempts {
  private static final JsonMapper JSON = JsonMapper.builder()
      .addHandler(new StoredTicketTypes()).build();
  private final InvestigationFiles files;

  private Path root(TurnDbo turn) {
    return files.turn(turn).resolve("reviews");
  }

  void begin(TurnDbo turn, PromotionAttempt attempt) throws IOException {
    files.createDirectories(root(turn));
    final Path stage = Files.createTempDirectory(root(turn), ".review-");
    try {
      for (final Item item : attempt.items()) {
        final Path dir = stage.resolve(item.receipt().id().toString());
        files.stageReceipt(dir, item.receipt());
        Files.writeString(dir.resolve("selection.json"), JSON.writeValueAsString(item.selection()),
            StandardOpenOption.CREATE_NEW);
        if (item.editor().isPresent()) {
          new PromotionEditor(files, dir).save(item.receipt().id(), item.editor().get());
        }
      }
      files.writeText(stage.resolve(".count"), Integer.toString(attempt.items().size()));
      Files.move(stage, root(turn).resolve(attempt.id().toString()));
    } finally {
      if (files.directory(stage)) {
        files.discard(stage);
      }
    }
  }

  void revise(TurnDbo turn, PromotionAttempt attempt) throws IOException {
    final Path directory = root(turn).resolve(attempt.id().toString());
    for (final Item item : attempt.items()) {
      final Path dir = directory.resolve(item.receipt().id().toString());
      files.writeText(dir.resolve("edited.json"), JSON.writeValueAsString(item.selection()));
    }
    // Publish the complete revision together. Recovery ignores any partially written set.
    files.writeText(directory.resolve(".edited"), attempt.id().toString());
  }

  boolean edited(TurnDbo turn, UUID batch) throws IOException {
    final Path marker = root(turn).resolve(batch.toString()).resolve(".edited");
    if (!turn.automatic() || !files.regular(marker)) {
      return false;
    }
    if (!batch.toString().equals(files.text(marker))) {
      throw new IOException("Mismatched batch review.");
    }
    return true;
  }

  boolean hasPending(TurnDbo turn) throws IOException {
    for (final Path dir : files.children(root(turn))) {
      if (!files.regular(dir.resolve(".completed"))) {
        return true;
      }
    }
    return false;
  }

  Optional<PromotionAttempt> pending(TurnDbo turn) throws IOException {
    Optional<PromotionAttempt> pending = Optional.empty();
    for (final Path dir : files.children(root(turn))) {
      if (files.regular(dir.resolve(".completed"))) {
        continue;
      }
      if (pending.isPresent()) {
        throw new IOException("Multiple incomplete ticket reviews.");
      }
      final UUID batch = UUID.fromString(dir.getFileName().toString());
      final String selection = edited(turn, batch) ? "edited.json" : "selection.json";
      final List<Item> items = new ArrayList<>();
      for (final Path child : files.children(dir)) {
        final PromotionDbo receipt = files.read(child.resolve("metadata.yml"), PromotionDbo.class);
        final ObjectNode saved = JSON.readValue(files.text(child.resolve(selection)),
            ObjectNode.class);
        // Only stored reviews predate the required field on new promotion requests.
        if (!saved.has("dependsOnTicketIds")) {
          saved.putArray("dependsOnTicketIds");
        }
        final Selection edit = JSON.treeToValue(saved, Selection.class);
        if (!receipt.turnId().equals(turn.id()) || receipt.number() != edit.number()
            || !receipt.id().toString().equals(child.getFileName().toString())) {
          throw new IOException("Invalid reviewed ticket identity.");
        }
        items.add(new Item(receipt, edit, new PromotionEditor(files, child).read(receipt, edit)));
      }
      if (items.isEmpty() || !files.text(dir.resolve(".count")).equals("" + items.size())) {
        throw new IOException("Incomplete ticket review records.");
      }
      items.sort(Comparator.comparingInt(item -> item.receipt().number()));
      pending = Optional.of(new PromotionAttempt(batch, List.copyOf(items)));
    }
    return pending;
  }

  void finish(TurnDbo turn, UUID batch) throws IOException {
    files.writeText(root(turn).resolve(batch.toString()).resolve(".completed"), batch.toString());
  }

  void requireIdle(Conversation chat) throws IOException {
    final Optional<Conversation.Turn> message = chat.latestMessage();
    if (message.isPresent() && !message.get().message().automatic()
        && pending(message.get().message()).isPresent()) {
      throw new InvestigationConflict("Resume Create tickets before changing the investigation.");
    }
  }
}
