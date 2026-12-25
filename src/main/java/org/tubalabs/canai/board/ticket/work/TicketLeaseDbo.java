package org.tubalabs.canai.board.ticket.work;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

/** Local ownership of an interrupted or active ticket run. */
@Builder(toBuilder = true)
public record TicketLeaseDbo(@NonNull TicketId ticketId, @NonNull UUID instance,
                             @NonNull UUID token, @NonNull Instant heartbeat,
                             @NonNull Optional<ChildProcess> child,
                             @NonNull Optional<AgentRun> agent) {
  @Builder(toBuilder = true)
  public record AgentRun(UUID exchange, long version, long timeoutMs, Optional<String> source,
                         Optional<String> target,
                         @JsonInclude(JsonInclude.Include.NON_DEFAULT) Boolean stopping) {
    public AgentRun {
      stopping = Boolean.TRUE.equals(stopping);
    }

    public AgentRun(UUID exchange, long version, long timeoutMs, Optional<String> source,
        Optional<String> target) {
      this(exchange, version, timeoutMs, source, target, false);
    }
  }

  public record ChildProcess(long pid, @NonNull Optional<Instant> started,
                             @NonNull Instant deadline) {
    public static ChildProcess of(ProcessHandle process, Instant deadline) {
      return new ChildProcess(process.pid(), process.info().startInstant(), deadline);
    }

    public boolean alive() {
      return liveProcess().isPresent();
    }

    public boolean canRecover(Instant now) {
      return !alive() || (started.isPresent() && !deadline.isAfter(now));
    }

    /** The deadline permits replacing the process only after its original identity has exited. */
    public boolean stopIfOverdue(Instant now) {
      final Optional<ProcessHandle> alive = liveProcess();
      if (alive.isEmpty()) {
        return true;
      }
      final ProcessHandle process = alive.orElseThrow();
      if (deadline.isAfter(now) || started.isEmpty()
          || !started.equals(process.info().startInstant())) {
        return false;
      }
      final List<ProcessHandle> descendants = process.descendants().toList();
      descendants.reversed().forEach(ProcessHandle::destroyForcibly);
      process.destroyForcibly();
      return !process.isAlive() && descendants.stream().noneMatch(ProcessHandle::isAlive);
    }

    private Optional<ProcessHandle> liveProcess() {
      return ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
          .filter(process -> started.isEmpty() || process.info().startInstant().isEmpty()
              || started.equals(process.info().startInstant()));
    }
  }
}
