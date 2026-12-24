package org.tubalabs.canai.board.ticket.persistence.prompts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo.FailedRun;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.IdGenerator;

class FilePromptHistoryTest extends TicketRepositoryFixture {
  @Test
  void savesExactPricingWithTheWriteOnceResponseAndReadsItWithoutRates() throws IOException {
    final TokenCost rates = TokenCost.perMillion(new BigDecimal("0.12345678901234567890"),
        new BigDecimal("0.01"), BigDecimal.ZERO);
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), CLOCK, () -> DEFAULTS,
        new TicketDocuments(), (requested, actual, usage) ->
            Optional.of(new PromptPricing(rates, usage)));
    final TicketId id = create().id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.DESIGN, ENGINE,
        "Private request", Optional.empty());
    final TicketPromptResponseDbo response = new TicketPromptResponseDbo(id, request.id(), false,
        "Private response", request.timestamp(), Optional.empty(),
        Optional.of(new TokenUsage(2, OptionalLong.of(1), 1)), Optional.empty());
    final long version = store.metadata(id).version();
    store.promptResponses().record(response);
    assertThat(store.metadata(id).version()).isEqualTo(version);
    final Path dir = active(id).resolve("prompts").resolve(request.id().toString());
    assertThat(Files.readString(dir.resolve("response.yml"))).contains("pricing:", "usd:",
        "inputPerMillion:", "cachedPerMillion:", "outputPerMillion:")
        .doesNotContain("Private", "sessionId");
    open();
    final PromptPricing saved = store.promptResponses().find(id, request.id()).orElseThrow()
        .pricing().orElseThrow();
    assertThat(new BigDecimal(saved.usd())).isEqualByComparingTo("0.00000013345678901234567890");
    assertThat(saved.rates().costPerCachedToken()).isEqualByComparingTo("0.00000001");
    assertThat(saved.rates().costPerOutputToken()).isZero();
    assertThat(store.prompts().history(id).getFirst().response().orElseThrow().pricing())
        .contains(saved);
    assertThatThrownBy(() -> store.promptResponses().record(response))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void retainsAnInvalidReplyForItsWorkflowStepAndTicketVersion() throws IOException {
    final TicketDbo ticket = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketPromptRequestDbo prompt = store.prompts().create(ticket.id(), PromptType.DESIGN,
        ENGINE, "Write the design", Optional.empty());
    final TicketPromptResponseDbo reply = new TicketPromptResponseDbo(ticket.id(), prompt.id(), true,
        "{malformed", OffsetDateTime.now(CLOCK), Optional.empty(), Optional.empty(),
        Optional.empty());
    store.promptResponses().record(reply);
    final TicketInvalidReplyDbo invalid =
        new TicketInvalidReplyDbo(ticket.id(), prompt.id(), ticket.version(), "Invalid JSON");
    store.prompts().recordInvalidReply(invalid);

    open();
    store.prompts().create(ticket.id(), PromptType.TICKET_REWRITE, ENGINE, "Unrelated exchange",
        Optional.empty());
    assertThat(store.prompts().currentInvalidReply(ticket.id())).contains(invalid);
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build());
    assertThat(store.prompts().currentInvalidReply(ticket.id())).isEmpty();
    assertThat(store.promptResponses().find(ticket.id(), prompt.id())).contains(reply);
  }

  @Test
  void queuesTheExactOperationAndArchivesItsFailedStep() throws IOException {
    final TicketSubState merging = TicketStatus.RUNNING.substate().MERGING;
    final TicketDbo ticket = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(merging)).build());
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo prompt = store.prompts().create(id, PromptType.MERGE_RESUME,
        ENGINE, "Continue the merge", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, prompt.id(), true,
        "{broken", OffsetDateTime.now(CLOCK), Optional.empty(), Optional.empty(),
        Optional.empty()));
    final TicketInvalidReplyDbo failure =
        new TicketInvalidReplyDbo(id, prompt.id(), ticket.version(), "Invalid JSON");
    store.prompts().recordInvalidReply(failure);
    open();
    assertThat(store.prompts().diagnostic(id, prompt.id())).isEmpty();
    assertThat(store.currentStepRetryCount(id)).isZero();
    final TicketRetryDbo queued = store.retryInvalidReply(id, ticket.version(), prompt.id());
    assertThat(queued.operation()).isEqualTo(PromptType.MERGE_RESUME);
    open();
    assertThat(store.currentRetry(id)).contains(queued);
    assertThat(store.retryInvalidReply(id, ticket.version(), prompt.id())).isEqualTo(queued);
    assertThat(store.currentStepRetryCount(id)).isOne();
    assertThat(store.prompts().history(id)).hasSize(1);

    assertThat(store.metadata(id).ready()).isTrue();
    final TicketDbo saved = store.archiveInvalidReply(id, queued.ticketVersion(), prompt.id());
    assertThat(saved.status()).isSameAs(TicketStatus.DONE);
    open();
    assertThat(store.currentRetry(id)).isEmpty();
    assertThat(store.currentStepRetryCount(id)).isZero();
    assertThat(store.prompts().invalidReply(id, prompt.id())).contains(failure);
    assertThat(store.history().transitions(id).getLast().failedRun())
        .contains(new FailedRun(prompt.id(), merging));
    assertThatThrownBy(() -> store.retryInvalidReply(id, ticket.version(), prompt.id()))
        .isInstanceOf(TicketOptimisticLockingException.class);
  }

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
        .doesNotContain("usedEngine", "tokenUse", "sessionId", "Process exited", "timing");
    final TicketPromptRequestDbo retry = store.prompts().create(ticket, request.type(), ENGINE,
        message, Optional.of(revision));
    final TicketPromptResponseDbo ok = failure.toBuilder().id(retry.id()).successfullyCalled(true)
        .usedEngine(Optional.of(ENGINE)).sessionId(Optional.of("session-123"))
        .tokenUse(Optional.of(new TokenUsage(9000000000L, OptionalLong.empty(), 5)))
        .timing(Optional.of(new RunTiming(70, 20, 10, OptionalLong.of(33), OptionalLong.empty())))
        .message("Operation rejected.\n").build();
    store.promptResponses().record(ok);
    assertThatThrownBy(() -> store.promptResponses().record(failure)).isInstanceOf(
        IllegalStateException.class);
    open();
    assertThat(store.promptResponses().find(ticket, request.id())).contains(failure);
    assertThat(store.promptResponses().find(ticket, retry.id())).contains(ok);
    assertThat(store.prompts().history(ticket)).filteredOn(row -> row.request().id()
        .equals(retry.id())).singleElement().satisfies(row ->
            assertThat(row.response().orElseThrow().timing()).isEqualTo(ok.timing()));
    assertThat(store.prompts().history(ticket)).extracting(TicketPromptExchange::response)
        .allMatch(Optional::isPresent).hasSize(2);
    // Metadata can still be read when a message cannot be decoded.
    Files.write(dir.resolve("request.txt"), new byte[]{(byte) 0xff});
    assertThat(store.prompts().history(ticket)).hasSize(2);
    assertThatThrownBy(() -> store.prompts().find(ticket, request.id()))
        .isInstanceOf(TicketDataException.class);
  }

  @Test
  void journalsFailureAndEvidenceTogetherOnlyForTheOwningExchange() throws IOException {
    final TicketId ticket = create().id();
    final TicketPromptRequestDbo request = store.prompts().create(ticket, PromptType.DESIGN,
        ENGINE, "Design", Optional.empty());
    final TicketPromptResponseDbo failure = new TicketPromptResponseDbo(ticket, request.id(),
        false, "Checkout unavailable", OffsetDateTime.now(CLOCK), Optional.empty(),
        Optional.empty(), Optional.empty());
    final TicketDiagnosticDbo diagnostic = TicketDiagnosticDbo.builder().ticketId(ticket)
        .id(request.id()).stage(TicketStatus.RUNNING.substate().DESIGNING)
        .code("CHECKOUT_FAILED").origin(TicketDiagnosticDbo.Origin.CHECKOUT)
        .operation("Open").expected("Pinned checkout").observed("Unavailable")
        .completed("Request saved").uncertainty("Incomplete checkout")
        .sourceRevision(Optional.of("https://user:secret@example.invalid/repo")).build();
    final long version = store.metadata(ticket).version();
    assertThatThrownBy(() -> store.promptResponses().record(failure,
        Optional.of(diagnostic.toBuilder().id(UUID.randomUUID()).build())))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(store.promptResponses().find(ticket, request.id())).isEmpty();
    assertThat(store.prompts().diagnostic(ticket, request.id())).isEmpty();
    store.promptResponses().record(failure, Optional.of(diagnostic));
    open();
    assertThat(store.metadata(ticket).version()).isEqualTo(version);
    assertThat(store.promptResponses().find(ticket, request.id())).contains(failure);
    assertThat(store.prompts().diagnostic(ticket, request.id())).contains(diagnostic);
    assertThat(diagnostic.sourceRevision()).isEmpty();
    assertThatThrownBy(() -> store.promptResponses().record(failure, Optional.of(diagnostic)))
        .isInstanceOf(IllegalStateException.class);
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
