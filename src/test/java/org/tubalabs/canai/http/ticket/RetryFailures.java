package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.git.MergeRefs;

record RetryFailures(TicketGitRepoStorage store) {
  private static final EngineChoice ENGINE = new EngineChoice("offline", null, null);

  TicketId implementation(String title, boolean invalid) {
    return implementation(title, invalid, List.of());
  }

  TicketId implementation(String title, boolean invalid, List<TicketId> prerequisites) {
    final TicketDraft draft = new TicketDraft(title, "", TicketPriority.MEDIUM, false,
        ENGINE, ENGINE);
    final TicketDbo created = store.register(draft, List.of(), List.of(), List.of(), "Tester",
        List.of(), Optional.empty(), prerequisites);
    final TicketDbo ticket = store.tickets().saveTicket(created.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = exchange(id, PromptType.IMPLEMENTATION, invalid);
    if (invalid) {
      store.prompts().recordInvalidReply(new TicketInvalidReplyDbo(id, request.id(),
          ticket.version(), "Invalid reply"), Optional.empty());
    }
    return id;
  }

  TicketId merge(String title, boolean publication) {
    final TicketDbo ticket = running(title)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build();
    final TicketId id = ticket.id();
    final MergeRefs refs = new MergeRefs("canai/" + id, "a".repeat(40), "test", "b".repeat(40),
        Optional.empty());
    final Optional<String> result = publication ? Optional.of("c".repeat(40)) : Optional.empty();
    final TicketDbo saved = store.beginIntegration(ticket,
        new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(), Optional.of(refs), result));
    final TicketPromptRequestDbo request = exchange(id, PromptType.MERGE, true);
    final Kind kind = publication ? Kind.VERIFICATION : Kind.BUILD_CONFLICT;
    store.recordWorkFailure(new TicketWorkFailureDbo(id, request.id(), "Failed", kind));
    if (publication) {
      final TicketRetryDbo first = store.retryExecution(id, saved.version(), request.id());
      final TicketDiagnosticDbo diagnostic = TicketDiagnosticDbo.builder().id(request.id())
          .ticketId(id).stage(saved.ticketSubState().orElseThrow()).code("PUSH_FAILED")
          .origin(Origin.GIT).operation("Publish").observed("Offline").expected("Published")
          .completed("Merge verified").uncertainty("Publication").resultRevision(result).build();
      store.publications().failed(first, diagnostic, kind, "Offline", Optional.empty());
    }
    return id;
  }

  private TicketDbo.TicketDboBuilder running(String title) {
    return store.tickets().createTicket(new TicketDraft(title, "", TicketPriority.MEDIUM,
        false, ENGINE, ENGINE)).toBuilder().status(TicketStatus.RUNNING);
  }

  private TicketPromptRequestDbo exchange(TicketId id, PromptType type, boolean success) {
    final TicketPromptRequestDbo request = store.prompts().create(id, type, ENGINE,
        "Offline fixture", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), success, "{}",
        request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    return request;
  }
}
