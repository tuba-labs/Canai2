package org.tubalabs.canai.app.ticket.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessThread;

class AdviceThreadsTest {
  private final EngineChoice engine = new EngineChoice("fixture", null, null);
  private final AdviceThreads threads = new AdviceThreads();
  private final UUID thread = UUID.randomUUID();
  private final BlockerMessageDbo last = new BlockerMessageDbo(new TicketId("CA-260101-ABC234"),
      UUID.randomUUID(), UUID.randomUUID(), Optional.of(UUID.randomUUID()), 1, OffsetDateTime.now(),
      "Why?", engine, "prompt", Optional.of("Answer"), Optional.empty(), Optional.of(thread),
      Optional.empty());

  @Test
  void onlyResumesTheLastSuccessfulLocalTurnOnce() {
    assertThat(threads.take("a", last, engine)).isEmpty();
    threads.remember("a", last, Optional.empty(), thread);
    assertThat(threads.take("b", last, engine)).isEmpty();
    assertThat(threads.take("a", last.toBuilder().question(Optional.empty()).build(), engine))
        .isEmpty();
    assertThat(threads.take("a", last.toBuilder().reference(UUID.randomUUID()).build(), engine))
        .isEmpty();
    assertThat(threads.take("a", last.toBuilder().id(UUID.randomUUID()).build(), engine))
        .isEmpty();
    assertThat(threads.take("a", last, new EngineChoice("other", null, null))).isEmpty();
    assertThat(threads.take("a", last, engine)).contains(new HarnessThread(thread, false));
    assertThat(threads.take("a", last, engine)).isEmpty();
  }

  @Test
  void refusesDuplicateOrUnexpectedThreadIdentifiers() {
    threads.remember("a", last, Optional.empty(), thread);
    assertThatThrownBy(() -> threads.remember("b", last, Optional.empty(), thread))
        .isInstanceOf(AgentException.class);
    assertThat(threads.take("a", last, engine)).isEmpty();
    assertThat(threads.take("b", last, engine)).isEmpty();
    final HarnessThread resumed = new HarnessThread(UUID.randomUUID(), false);
    assertThatThrownBy(() -> threads.remember("a", last, Optional.of(resumed), thread))
        .isInstanceOf(AgentException.class);
    assertThat(threads.take("a", last, engine)).isEmpty();
  }
}
