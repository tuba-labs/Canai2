package org.tubalabs.canai.board.ticket.persistence.comments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.AuthorType;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.Steering;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class FileCommentsTest extends TicketRepositoryFixture {
  @Test
  void reopensConversationWithAttemptAndUploadIntact() throws IOException {
    final TicketDbo running = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketId id = running.id();
    final TicketCommentDbo old = store.comments().add(id, "Reviewer", "Original");
    final Steering target = new Steering(UUID.randomUUID(), PromptType.DESIGN, Optional.empty());
    final TicketCommentDbo question = old.toBuilder().id(UUID.randomUUID()).content("Which?")
        .authorType(Optional.of(AuthorType.HUMAN)).created(old.created().plusSeconds(1))
        .steering(Optional.of(target)).build();
    final TicketCommentDbo reply = question.toBuilder().id(UUID.randomUUID()).content("Europe")
        .userId("AI").authorType(Optional.of(AuthorType.AI))
        .created(old.created().plusSeconds(2)).build();
    final TicketAttachmentUpload file = new TicketAttachmentUpload("a.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[]{42}));
    store.comments().recordSteering(question, List.of(file));
    store.comments().recordSteering(reply, List.of());
    final TicketDbo done = store.tickets().saveTicket(running.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
    open();
    store.tickets().saveTicket(done.toBuilder().status(TicketStatus.TODO).build());
    open();
    store.comments().recordSteering(question, List.of(file));
    assertThat(store.comments().list(id)).containsExactly(old, question, reply);
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    store.attachments().copyContent(id, file.id(), bytes);
    assertThat(bytes.toByteArray()).containsExactly(42);
  }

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
