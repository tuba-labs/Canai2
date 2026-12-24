package org.tubalabs.canai.board.ticket.persistence.comments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class FileCommentsTest extends TicketRepositoryFixture {
  @Test
  void preservesCommentTextAndCreationStateDuringSubsequentEdits() throws IOException {
    final TicketDbo running = store.tickets()
        .saveTicket(create().toBuilder().status(TicketStatus.RUNNING)
            .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    final TicketId id = running.id();
    final String body = "  Line 1.\r\n\n\t- Line 2.\n";
    final TicketCommentDbo first = store.comments().add(id, "john@gmail.com", body);
    final TicketCommentDbo second = store.comments().add(id, "Codex", "Note");
    final Path comment = active(id).resolve("comments").resolve(first.id().toString());
    assertThat(at(comment.resolve("metadata.yml")).read()).doesNotContain("Line 1");
    assertThat(at(comment.resolve("body.md")).read()).isEqualTo(body);
    assertThat(store.tickets().find(id)).contains(running);
    store.tickets().saveTicket(running.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build());
    open();
    assertThat(store.comments().find(id, first.id())).contains(first);
    assertThat(store.comments().list(id)).extracting(TicketCommentDbo::id)
        .containsExactlyElementsOf(List.of(first.id(), second.id()).stream().sorted().toList());
    final Path yaml = comment.resolve("metadata.yml");
    final String annotated = "# Retain this annotation\n" + at(yaml).read();
    at(yaml).write(annotated);
    final TicketCommentDbo edited = store.comments().edit(id, first.id(), "new\nbody\n");
    assertThat(at(yaml).read()).isEqualTo(annotated);
    assertThat(edited).isEqualTo(first.toBuilder().content("new\nbody\n").build());
    assertThatThrownBy(() -> store.comments().add(id, "System\nbad", "a"))
        .isInstanceOf(IllegalArgumentException.class);
    store.comments().delete(id, first.id());
    assertThat(store.comments().list(id)).containsExactly(second);
  }
}
