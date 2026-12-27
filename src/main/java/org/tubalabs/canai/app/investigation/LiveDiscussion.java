package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationLive;
import org.tubalabs.canai.board.investigation.LiveEntryDbo;
import org.tubalabs.canai.board.investigation.LiveEntryDbo.Kind;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest.ResponseText;
import org.tubalabs.canai.integration.ai.HarnessSteering;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.ToolApproval;

/** One chat attempt. Serialize callbacks with snapshots, Stop and completion in its room. */
@Slf4j
final class LiveDiscussion implements ResponseText {
  private final InvestigationRoom room;
  private final InvestigationLive history;
  private final Turn turn;
  private final boolean commands;
  private int sequence;
  private HarnessSteering channel;
  private CompletableFuture<Delivery> pending;
  private boolean closed;
  private final Set<UUID> decided = new HashSet<>();
  private List<ToolApproval> prompts = List.of();
  private ToolApproval.Decision handler;

  @Override
  public boolean interactiveMcp() {
    return true;
  }

  @Override
  public boolean interactiveCommands() {
    return commands;
  }

  @Override
  public void approvals(List<ToolApproval> pending, ToolApproval.Decision decision) {
    synchronized (room) {
      if (!closed) {
        handler = decision;
        final List<ToolApproval> current = pending.stream()
            .filter(prompt -> !decided.contains(prompt.id())).toList();
        if (!current.equals(prompts)) {
          prompts = current;
          room.liveChanged();
        }
      }
    }
  }

  List<ToolApproval> approvals() {
    return prompts;
  }

  boolean decide(UUID key, boolean allow) {
    if (closed || prompts.stream().noneMatch(prompt -> key.equals(prompt.id()))) {
      return false;
    }
    decided.add(key);
    approvals(prompts, handler);
    return handler.respond(key, allow);
  }

  LiveDiscussion(InvestigationRoom room, InvestigationLive history, Conversation chat) {
    this.room = room;
    this.history = history;
    turn = chat.latest().orElseThrow();
    commands = !chat.discovering() && chat.header().sourceCategory().isEmpty();
    sequence = turn.live().stream().mapToInt(entry -> entry.item().sequence()).max().orElse(0);
  }

  @Override
  public void append(String key, String delta) {
    room.append(turn.attempt().id(), key, delta);
  }

  @Override
  public void steering(HarnessSteering steering) {
    synchronized (room) {
      if (!closed) {
        channel = steering;
      }
    }
  }

  void requireAvailable() {
    if (closed || channel == null) {
      throw new InvestigationConflict("Live input is unavailable. The engine may still be "
          + "starting or may not support it. Your draft is unchanged.");
    }
    if (pending != null) {
      throw new InvestigationConflict("Another message is being delivered. Check the chat.");
    }
  }

  CompletableFuture<Delivery> send(UUID id, String input) {
    final CompletableFuture<Delivery> receipt = new CompletableFuture<>();
    pending = receipt;
    channel.send(input, delivery -> received(receipt, id, delivery));
    return receipt;
  }

  private void received(CompletableFuture<Delivery> receipt, UUID id, Delivery delivery) {
    synchronized (room) {
      if (pending != receipt) {
        return;
      }
      pending = null;
      if (delivery == Delivery.ACCEPTED) {
        receipt.complete(save(id, Kind.USER, "", null) ? delivery : Delivery.UNCONFIRMED);
        return;
      }
      if (delivery != Delivery.UNCONFIRMED) {
        try {
          history.reject(turn.message(), id);
        } catch (final IOException failure) {
          log.warn("Could not discard rejected input {}", id, failure);
        }
      }
      receipt.complete(delivery);
    }
  }

  void close() {
    closed = true;
    handler = null;
    if (!prompts.isEmpty()) {
      prompts = List.of();
      room.liveChanged();
    }
    channel = null;
    if (pending != null) {
      pending.complete(Delivery.UNCONFIRMED);
      pending = null;
    }
  }

  @Override
  public void reply(String text) {
    reply(UUID.randomUUID(), text);
  }

  @Override
  public void reply(UUID id, String text) {
    synchronized (room) {
      if (!closed && safe(text, 1000)
          && turn.live().stream().noneMatch(entry -> entry.item().id().equals(id))) {
        save(id, Kind.REPLY, text, null);
      }
    }
  }

  boolean progress(HarnessProgress report) {
    if (closed || !safe(report.message(), 240)) {
      return false;
    }
    save(UUID.randomUUID(), Kind.PROGRESS, report.message(),
        report.percent().isPresent() ? report.percent().getAsInt() : null);
    return true;
  }

  private static boolean safe(String text, int limit) {
    return !text.isBlank() && text.length() <= limit
        && text.codePoints().noneMatch(Character::isISOControl)
        && text.equals(EvidenceText.safe(text)) && text.equals(TemporaryDownloads.preview(text));
  }

  private boolean save(UUID id, Kind kind, String text, Integer percent) {
    try {
      history.publish(turn.message(), new LiveEntryDbo(turn.attempt().id(), id, ++sequence,
          Instant.now(), kind, percent), text);
      room.liveChanged();
      return true;
    } catch (final IOException failure) {
      log.warn("Could not record investigation update {}", id, failure);
      return false;
    }
  }
}
