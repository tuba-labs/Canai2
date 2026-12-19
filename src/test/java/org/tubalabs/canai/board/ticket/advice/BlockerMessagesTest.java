package org.tubalabs.canai.board.ticket.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.TokenUsage;

class BlockerMessagesTest extends TicketRepositoryFixture {
  @Test
  void preservesOrderedTurnsAndLateResultsThroughArchiveAndReopen() throws IOException {
    final TicketDbo ticket = create();
    final AdviceSubject subject = new AdviceSubject(ticket.id(), UUID.randomUUID(),
        Optional.empty());
    final String prompt = "Ticket\r\nQuestion\n";
    final BlockerMessageDbo first = store.blockerMessages().begin(subject, 1, "Why?", ENGINE,
        prompt);
    final Optional<String> error = Optional.of("Interrupted.");
    store.blockerMessages().finish(first, Optional.empty(), Optional.empty(), error);
    final BlockerMessageDbo second = store.blockerMessages().begin(subject, 2, "Again?", ENGINE,
        prompt);
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    final TicketDbo archived = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.DONE).build());
    final Optional<TokenUsage> usage = Optional.of(new TokenUsage(12, OptionalLong.of(4), 8));
    final HarnessResult result = new HarnessResult("{\"answer\":\"**Retry**\"}",
        Optional.of(ENGINE), usage, Optional.of(UUID.randomUUID()));
    final Optional<String> answer = Optional.of("**Retry**");
    store.blockerMessages().finish(second, Optional.of(result), answer, Optional.empty());
    open();
    assertThat(store.tickets().find(ticket.id())).contains(archived);
    final List<BlockerMessageDbo> turns = store.blockerMessages().history(subject);
    assertThat(turns).containsExactly(first.toBuilder().error(error).build(),
        second.toBuilder().answer(answer).usage(usage).thread(result.threadId()).build());
    assertThatThrownBy(() -> store.blockerMessages().finish(second, Optional.empty(),
        Optional.empty(), error)).isInstanceOf(IllegalStateException.class);
    assertThat(store.blockerMessages().history(subject)).isEqualTo(turns);
    assertThat(store.prompts().history(ticket.id())).isEmpty();
  }
}
