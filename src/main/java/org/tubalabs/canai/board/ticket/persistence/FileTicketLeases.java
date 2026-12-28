package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo.AgentRun;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo.ChildProcess;

/** Lease writes use the same ticket lock as workflow edits without changing activity or version. */
public final class FileTicketLeases {
  private final TicketBoard board;
  private final Map<TicketId, TicketLeaseDbo> observed;

  FileTicketLeases(TicketBoard board) {
    this.board = board;
    observed = new ConcurrentHashMap<>();
    load(board.files().root());
    load(board.files().local());
  }

  private void load(Path root) {
    board.rows(root.resolve(".ticket-leases"), path -> {
      final String name = path.getFileName().toString();
      if (name.endsWith(".yml")) {
        read(new TicketId(name.substring(0, name.length() - 4)));
      }
      return name;
    });
  }

  FileTicketLeases(TicketBoard view, FileTicketLeases source) {
    board = view;
    observed = Map.copyOf(source.observed);
  }

  public Optional<TicketLeaseDbo> current(TicketId id) {
    return board.readAt(id, dir -> read(id));
  }

  boolean reserved(TicketId id) throws IOException {
    return board.files().occupied(file(id));
  }

  public List<TicketLeaseDbo> managed() {
    return observed.values().stream().filter(lease -> lease.agent().isPresent()).toList();
  }

  /** Include reservations and local processes that may outlive the original worker. */
  public List<TicketId> occupied(Instant cutoff) {
    return observed.values().stream().filter(lease -> occupied(lease, cutoff))
        .map(TicketLeaseDbo::ticketId).toList();
  }

  private static boolean occupied(TicketLeaseDbo lease, Instant cutoff) {
    return lease.agent().isPresent() || lease.heartbeat().isAfter(cutoff)
        || lease.child().filter(ChildProcess::alive).isPresent();
  }

  public void reserve(TicketLeaseDbo lease, AgentRun run) {
    board.at(lease.ticketId(), dir -> {
      final TicketLeaseDbo current = requireCurrent(lease);
      if (current.agent().isPresent() || board.metadata(dir).version() != run.version()) {
        throw new TicketOptimisticLockingException("Ticket agent reservation changed.");
      }
      write(current.toBuilder().agent(Optional.of(run)).build());
      return null;
    });
  }

  /** Keep a user stop distinct from an agent failure if ownership changes during shutdown. */
  public void stopping(TicketLeaseDbo lease, UUID exchange) {
    board.at(lease.ticketId(), dir -> {
      final TicketLeaseDbo current = requireCurrent(lease);
      final AgentRun run = current.agent().filter(agent -> agent.exchange().equals(exchange))
          .orElseThrow(() -> new TicketOptimisticLockingException("Agent exchange changed."));
      final AgentRun stopping = run.toBuilder().stopping(true).build();
      write(current.toBuilder().agent(Optional.of(stopping)).build());
      return null;
    });
  }

  public TicketLeaseDbo adopt(TicketLeaseDbo previous, UUID instance) {
    return board.at(previous.ticketId(), dir -> {
      final TicketLeaseDbo current = requireCurrent(previous);
      if (!current.agent().equals(previous.agent()) || current.agent().isEmpty()) {
        throw new TicketOptimisticLockingException("Agent exchange changed.");
      }
      final TicketLeaseDbo adopted = current.toBuilder().instance(instance).token(UUID.randomUUID())
          .heartbeat(board.now().toInstant()).build();
      write(adopted);
      return adopted;
    });
  }

  public void recorded(TicketLeaseDbo lease, UUID exchange) {
    board.at(lease.ticketId(), dir -> {
      final TicketLeaseDbo current = requireCurrent(lease);
      if (current.agent().map(AgentRun::exchange).filter(exchange::equals).isEmpty()) {
        throw new TicketOptimisticLockingException("Agent response belongs to another run.");
      }
      write(current.toBuilder().agent(Optional.empty()).build());
      return null;
    });
  }

  /** Clear an abandoned lease only when no live process is using the checkout. */
  public boolean idle(TicketId id, Instant cutoff) {
    return board.at(id, dir -> {
      final Optional<TicketLeaseDbo> lease = read(id);
      if (lease.isEmpty()) {
        return true;
      }
      if (occupied(lease.get(), cutoff)) {
        return false;
      }
      Files.delete(file(id));
      observed.remove(id);
      return true;
    });
  }

  public Optional<TicketLeaseDbo> claim(TicketMetadata expected, UUID instance, Instant cutoff) {
    final TicketId id = expected.id();
    try {
      return board.at(id, dir -> {
        if (board.metadata(dir).version() != expected.version()
            || read(id).filter(lease -> lease.agent().isPresent()
                || lease.heartbeat().isAfter(cutoff)
                || lease.child().filter(child -> !child.stopIfOverdue(board.now().toInstant()))
                    .isPresent()).isPresent()) {
          return Optional.empty();
        }
        final TicketLeaseDbo claimed = new TicketLeaseDbo(id, instance, UUID.randomUUID(),
            board.now().toInstant(), Optional.empty(), Optional.empty());
        write(claimed);
        return Optional.of(claimed);
      });
    } catch (final NoSuchElementException e) {
      return Optional.empty();
    }
  }

  public void heartbeat(TicketLeaseDbo lease) {
    board.at(lease.ticketId(), dir -> {
      write(requireCurrent(lease).toBuilder().heartbeat(board.now().toInstant()).build());
      return null;
    });
  }

  public void track(TicketLeaseDbo lease, ProcessHandle process, Duration timeout) {
    board.at(lease.ticketId(), dir -> {
      final Instant now = board.now().toInstant();
      write(requireCurrent(lease).toBuilder().heartbeat(now)
          .child(Optional.of(ChildProcess.of(process, now.plus(timeout)))).build());
      return null;
    });
  }

  public void check(TicketLeaseDbo lease) {
    board.readAt(lease.ticketId(), dir -> requireCurrent(lease));
  }

  public void release(TicketLeaseDbo lease) {
    board.at(lease.ticketId(), dir -> {
      final Optional<TicketLeaseDbo> current =
          read(lease.ticketId()).filter(saved -> owns(saved, lease));
      if (current.isPresent()
          && current.orElseThrow().agent().isEmpty()
          && current.orElseThrow().child().filter(ChildProcess::alive).isEmpty()) {
        Files.delete(file(lease.ticketId()));
        observed.remove(lease.ticketId());
      }
      return null;
    });
  }

  private TicketLeaseDbo requireCurrent(TicketLeaseDbo lease) {
    return read(lease.ticketId()).filter(saved -> owns(saved, lease)).orElseThrow(
        () -> new TicketOptimisticLockingException("This ticket run no longer owns its lease."));
  }

  private static boolean owns(TicketLeaseDbo current, TicketLeaseDbo claimed) {
    return current.instance().equals(claimed.instance()) && current.token().equals(claimed.token());
  }

  private Optional<TicketLeaseDbo> read(TicketId id) {
    if (board.view != null) {
      return Optional.ofNullable(observed.get(id));
    }
    final Path path = file(id);
    return board.read(path, () -> {
      if (!board.files().regular(path)) {
        observed.remove(id);
        return Optional.empty();
      }
      final TicketLeaseDbo lease = TicketYaml.read(board.files(), path, TicketLeaseDbo.class);
      if (!lease.ticketId().equals(id)) {
        throw new IOException("Lease belongs to a different ticket.");
      }
      observed.put(id, lease);
      return Optional.of(lease);
    });
  }

  private void write(TicketLeaseDbo lease) throws IOException {
    final Path path = file(lease.ticketId());
    board.files().prepareIgnoredDirectory(path.getParent());
    board.files().writeText(path, new String(TicketYaml.bytes(lease), StandardCharsets.UTF_8));
    observed.put(lease.ticketId(), lease);
  }

  private Path file(TicketId id) {
    final Path root = board.locations.find(id)
        .filter(directory -> directory.startsWith(board.files().privateTickets()))
        .map(directory -> board.files().local()).orElse(board.files().root());
    return root.resolve(".ticket-leases").resolve(id.value() + ".yml");
  }
}
