package org.tubalabs.canai.app.ticket.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.tools.RepositoryYaml;

class AdviceThreadsTest {
  private final EngineChoice engine = new EngineChoice("fixture", null, null);
  private final UUID thread = UUID.randomUUID();
  private final AdviceTopic topic = new AdviceTopic(new TicketId("CA-260101-ABC234"),
      UUID.randomUUID(), Optional.of(UUID.randomUUID()));
  private final AdviceResumeDbo last = new AdviceResumeDbo("a", topic, UUID.randomUUID(),
      engine, thread);
  @TempDir
  Path runtime;

  private AdviceThreads open() {
    return new AdviceThreads(new CanaiRuntimeDirectory(runtime.toString(), ""),
        RepositoryYaml.builder().build());
  }

  @Test
  void onlyResumesTheLastSuccessfulLocalTurnOnce() {
    final AdviceThreads threads = open();
    assertThat(threads.take(last)).isEmpty();
    threads.remember(last, Optional.empty());
    assertThat(threads.take(last.toBuilder().board("b").build())).isEmpty();
    final AdviceTopic failure = new AdviceTopic(topic.ticket(), topic.reference(),
        Optional.empty());
    final AdviceTopic other = new AdviceTopic(topic.ticket(), UUID.randomUUID(), topic.question());
    assertThat(threads.take(last.toBuilder().topic(failure).build())).isEmpty();
    assertThat(threads.take(last.toBuilder().topic(other).build())).isEmpty();
    assertThat(threads.take(last.toBuilder().exchange(UUID.randomUUID()).build())).isEmpty();
    final EngineChoice otherEngine = new EngineChoice("other", null, null);
    assertThat(threads.take(last.toBuilder().engine(otherEngine).build())).isEmpty();
    assertThat(open().take(last)).contains(new HarnessThread(thread, false));
    assertThat(threads.take(last)).isEmpty();
  }

  @Test
  void refusesDuplicateOrUnexpectedThreadIdentifiers() {
    final AdviceThreads threads = open();
    final AdviceResumeDbo other = last.toBuilder().board("b").build();
    threads.remember(last, Optional.empty());
    assertThatThrownBy(() -> threads.remember(other, Optional.empty()))
        .isInstanceOf(AgentException.class);
    assertThat(threads.take(last)).isEmpty();
    assertThat(threads.take(other)).isEmpty();
    final HarnessThread resumed = new HarnessThread(UUID.randomUUID(), false);
    assertThatThrownBy(() -> threads.remember(last, Optional.of(resumed)))
        .isInstanceOf(AgentException.class);
    assertThat(threads.take(last)).isEmpty();
  }
}
