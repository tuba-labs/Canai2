package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;
import org.tubalabs.canai.board.investigation.InvestigationPromotion;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.git.GitCheckoutException;

@Slf4j
@RequiredArgsConstructor
public final class InvestigationRoom {
  private final BoardBaseDbo board;
  private final UUID id;
  private final InvestigationStore store;
  private final InvestigationRunner runner;
  private final BoardTicketManager tickets;
  private final InvestigationLogs logs;
  private final RestartAdmission admission;
  private final Runnable remove;
  private Thread worker;
  private boolean stopping;
  private long change;
  private long snapshot;
  private String progress = "";

  public synchronized boolean running() {
    return worker != null;
  }

  public synchronized Conversation read() throws IOException {
    final Conversation chat = store.read(id);
    if (!running() && chat.latest().filter(t -> t.attempt().status() == Status.RUNNING)
        .isPresent()) {
      store.exchanges().finish(chat.turns().getLast().message(), Status.FAILED,
          Optional.empty(), Optional.of("Interrupted. Retry this message."));
      return store.read(id);
    }
    return chat;
  }

  private Conversation check(String revision) throws IOException {
    final Conversation chat = read();
    if (running() || !chat.revision().equals(revision)) {
      throw new InvestigationConflict("This investigation changed. Check the latest message.");
    }
    return chat;
  }

  public synchronized void send(String revision, Kind kind, String text,
      List<TicketAttachmentUpload> uploads, boolean retry) throws IOException {
    final Operation operation = kind == Kind.CHAT ? Operation.INVESTIGATION : Operation.SUGGESTION;
    final Permit permit = admission.interactive(retry ? Operation.RETRY : operation);
    try {
      final TurnDbo turn = prepare(revision, kind, text, uploads, retry);
      worker = Thread.ofVirtual().start(() -> {
        try (permit) {
          execute(turn);
        }
      });
    } catch (final IOException | RuntimeException | Error e) {
      permit.close();
      throw e;
    }
  }

  private TurnDbo prepare(String revision, Kind kind, String text,
      List<TicketAttachmentUpload> uploads, boolean retry) throws IOException {
    final Conversation chat = check(revision);
    if (chat.header().archived()) {
      throw new InvestigationConflict("Reopen this investigation to continue.");
    }
    final TurnDbo turn = retry ? store.retry(chat) : store.begin(chat, kind, text, uploads);
    if (chat.turns().isEmpty() && chat.header().title().equals("New investigation")
        && !text.isBlank()) {
      final String line = text.strip().lines().findFirst().orElseThrow()
          .replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", " ").strip();
      if (!line.isBlank()) {
        store.save(chat.header().toBuilder()
            .title(line.substring(0, line.offsetByCodePoints(0,
                Math.min(80, line.codePointCount(0, line.length()))))).build());
      }
    }
    snapshot++;
    update("Updating testing branch…");
    return turn;
  }

  private void execute(TurnDbo turn) {
    Optional<UUID> thread = Optional.empty();
    String error = "";
    try {
      thread = Optional.of(runner.run(board, store, read(), this::update));
    } catch (final IOException | RuntimeException e) {
      if (!Thread.currentThread().isInterrupted()) {
        log.warn("Investigation {} attempt failed", id, e);
      }
      error = e instanceof GitCheckoutException
          ? "Could not update testing. Check remote access, branch and local changes."
          : e instanceof InvalidPromptReplyException ? "The Design engine returned an invalid reply."
          : "Could not complete this message. Check Design settings and the run log.";
    } finally {
      finish(turn, thread, error);
    }
  }

  private synchronized void finish(TurnDbo turn, Optional<UUID> thread, String error) {
    Thread.interrupted();
    try {
      final Status status = stopping ? Status.STOPPED
          : thread.isPresent() ? Status.COMPLETED : Status.FAILED;
      store.exchanges().finish(turn, status, thread, stopping ? Optional.of("Stopped.")
          : Optional.of(error).filter(message -> !message.isBlank()));
    } catch (final IOException e) {
      log.error("Could not save investigation response {}", id, e);
    } finally {
      worker = null;
      stopping = false;
      update("");
    }
  }

  public synchronized void stop(String revision) throws IOException {
    if (running() && read().revision().equals(revision)) {
      shutdown();
      update("Stopping…");
    }
  }

  synchronized void shutdown() {
    if (running()) {
      stopping = true;
      worker.interrupt();
    }
  }

  public synchronized void change(String revision, String title, boolean archived)
      throws IOException {
    final Conversation chat = check(revision);
    store.save(chat.header().toBuilder().title(title.strip()).archived(archived)
        .modified(Instant.now()).build());
    update("");
  }

  public synchronized void trash(String revision) throws IOException {
    check(revision);
    logs.delete(board, id);
    store.delete(id);
    remove.run();
    update("");
  }

  public synchronized void promote(String revision, UUID turn, List<Selection> selected,
      String user) throws IOException {
    final Conversation chat = check(revision);
    if (chat.header().archived()) {
      throw new InvestigationConflict("Reopen the investigation before creating tickets.");
    }
    try {
      new InvestigationPromotion(store, tickets.forBoard(board)).create(chat, turn, selected, user);
    } finally {
      if (!chat.latest().map(Conversation.Turn::promotions)
          .equals(store.read(id).latest().map(Conversation.Turn::promotions))) {
        update("");
      }
    }
  }

  public synchronized InputStream open(InvestigationFileDbo file) throws IOException {
    return store.open(id, file);
  }

  private synchronized void update(String text) {
    progress = text;
    change++;
    notifyAll();
  }

  public synchronized Signal await(long seen) throws InterruptedException {
    if (seen == change) {
      wait(15000);
    }
    return new Signal(change, snapshot, progress);
  }

  public record Signal(long version, long snapshot, String progress) {
  }
}
