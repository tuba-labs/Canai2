package org.tubalabs.canai.board.ticket.persistence.prompts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class FilePromptHistoryTest extends TicketRepositoryFixture {
  @Test
  void readsPendingFailedAndSuccessfulExchangesOnDemand() throws IOException {
    final TicketId ticket = create().id();
    final String message = "Resolved facts\r\n  αβ: exact\n";
    final String revision = "0123456789".repeat(4);
    final TicketPromptRequestDbo request = store.prompts().create(ticket, PromptType.DESIGN,
        ENGINE, message, Optional.of(revision));
    final Path dir = active(ticket).resolve("prompts").resolve(request.id().toString());
    assertThat(Files.readString(dir.resolve("request.txt"))).isEqualTo(message);
    assertThat(Files.readString(dir.resolve("request.yml"))).doesNotContain("Resolved facts");
    open();
    assertThat(store.prompts().find(ticket, request.id())).contains(request);
    assertThat(store.promptResponses().find(ticket, request.id())).isEmpty();
    assertThat(store.prompts().history(ticket)).singleElement().satisfies(exchange -> {
      assertThat(exchange.request().contextRevision()).contains(revision);
      assertThat(exchange.response()).isEmpty();
    });
    assertThat(store.problems()).isEmpty();
    final TicketPromptResponseDbo failure = new TicketPromptResponseDbo(ticket, request.id(), false,
        "Process exited\ncode 2", OffsetDateTime.now(CLOCK), Optional.empty(), Optional.empty(),
        Optional.empty());
    store.promptResponses().record(failure);
    assertThat(Files.readString(dir.resolve("response.yml")))
        .doesNotContain("usedEngine", "tokenUse", "sessionId", "Process exited");
    final TicketPromptRequestDbo retry = store.prompts().create(ticket, request.type(), ENGINE,
        message, Optional.of(revision));
    final TicketPromptResponseDbo ok = failure.toBuilder().id(retry.id()).successfullyCalled(true)
        .usedEngine(Optional.of(ENGINE)).sessionId(Optional.of("session-123"))
        .tokenUse(Optional.of(new TokenUsage(9000000000L, OptionalLong.empty(), 5)))
        .message("Operation rejected.\n").build();
    store.promptResponses().record(ok);
    assertThatThrownBy(() -> store.promptResponses().record(failure)).isInstanceOf(
        IllegalStateException.class);
    open();
    assertThat(store.promptResponses().find(ticket, request.id())).contains(failure);
    assertThat(store.promptResponses().find(ticket, retry.id())).contains(ok);
    assertThat(store.prompts().history(ticket)).extracting(TicketPromptExchange::response)
        .allMatch(Optional::isPresent).hasSize(2);
    // Metadata can still be read when a message cannot be decoded.
    Files.write(dir.resolve("request.txt"), new byte[]{(byte) 0xff});
    assertThat(store.prompts().history(ticket)).hasSize(2);
    assertThatThrownBy(() -> store.prompts().find(ticket, request.id()))
        .isInstanceOf(TicketDataException.class);
  }

  @Test
  void preservesAPartialResponseAndRejectsAnOrphanResponse() throws IOException {
    final TicketId ticket = create().id();
    final TicketPromptRequestDbo request = store.prompts().create(ticket, PromptType.ADVICE, ENGINE,
        "hello", Optional.empty());
    final Path dir = active(ticket).resolve("prompts").resolve(request.id().toString());
    Files.writeString(dir.resolve("response.txt"), "partial");
    final TicketPromptResponseDbo response = new TicketPromptResponseDbo(ticket, request.id(), true,
        "new", OffsetDateTime.now(CLOCK), Optional.empty(), Optional.empty(), Optional.empty());
    assertThatThrownBy(() -> store.promptResponses().record(response)).isInstanceOf(
        TicketDataException.class);
    assertThat(store.prompts().history(ticket)).isEmpty();
    assertThat(store.problems()).anyMatch(
        problem -> problem.name().contains("Incomplete prompt response"));
    assertThat(Files.readString(dir.resolve("response.txt"))).isEqualTo("partial");
    assertThatThrownBy(() -> store.promptResponses()
        .record(response.toBuilder().id(java.util.UUID.randomUUID()).build()))
        .isInstanceOf(NoSuchElementException.class);
  }
}
