package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;

/** Private board chat. Only the message and exchange formats are shared with investigations. */
public final class AdviceStore {
  private final InvestigationFiles files;
  private final InvestigationMessages messages;
  private final InvestigationExchanges exchanges;
  private final AdviceDbo key;
  private final Path metadata;

  public AdviceStore(Path checkout, String board, AdviceTopic topic) throws IOException {
    files = new InvestigationFiles(checkout, "advice");
    exchanges = new InvestigationExchanges(files);
    final InvestigationAttachments attachments = new InvestigationAttachments(files);
    final InvestigationLive live = new InvestigationLive(files, attachments);
    messages = new InvestigationMessages(files, attachments, live,
        new InvestigationCategories(files), exchanges, new PromotionReceipts(files),
        new PromotionAttempts(files), new SuggestionRejections(files));
    key = new AdviceDbo(topic.conversation(board), board, topic, Instant.now());
    metadata = files.home(key.id()).resolve("metadata.yml");
  }

  public InvestigationExchanges exchanges() {
    return exchanges;
  }

  public Optional<Conversation> read() throws IOException {
    if (!files.regular(metadata)) {
      return Optional.empty();
    }
    final AdviceDbo item = files.read(metadata, AdviceDbo.class);
    if (!key.id().equals(item.id()) || !key.topic().equals(item.topic())
        || !key.board().equals(item.board())) {
      throw new IOException("Advice belongs to a different blocker.");
    }
    return Optional.of(messages.read(new InvestigationDbo(item.id(), item.topic().ticket().value(),
        false, item.created(), item.created())));
  }

  public Optional<Conversation> reviewed(Optional<String> revision) throws IOException {
    final Optional<Conversation> previous = read();
    if (!previous.map(Conversation::revision).equals(revision)
        || previous.flatMap(Conversation::latest).filter(turn ->
            turn.attempt().status() == Status.RUNNING).isPresent()) {
      throw new InvestigationConflict("Review the latest advice before sending a message.");
    }
    return previous;
  }

  public Conversation begin(Optional<String> revision, String text) throws IOException {
    final Optional<Conversation> previous = reviewed(revision);
    files.prepareIgnoredDirectory(files.root);
    if (previous.isEmpty()) {
      files.save(metadata, key);
    }
    final Conversation chat = previous.isPresent() ? previous.get() : read().orElseThrow();
    messages.append(chat, new InvestigationMessage(TurnDbo.Kind.CHAT, text, List.of(),
        Optional.empty(), Optional.empty()));
    return read().orElseThrow();
  }

  public Turn freshAttempt(Turn rejected) throws IOException {
    exchanges.finish(rejected.message(), Status.FAILED, Optional.empty(),
        Optional.of("Could not open the original conversation."));
    exchanges.begin(rejected.message(), rejected.attempt().number() + 1);
    return messages.read(rejected.message());
  }
}
