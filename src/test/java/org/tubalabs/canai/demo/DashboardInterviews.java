package org.tubalabs.canai.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InterviewStep;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.EventFixture;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.CanaiDirectory;

/** Synthetic recorded results. The dashboard needs only the saved headers. */
final class DashboardInterviews {
  private DashboardInterviews() {
  }

  static Instant investigation(Path checkout) throws IOException {
    final InvestigationStore store = new InvestigationStore(checkout);
    final UUID id = store.create("Filter settings").id();
    final TurnDbo chat = store.begin(store.read(id), Kind.CHAT, "Preferences", List.of(),
        Optional.empty());
    store.exchanges().finish(chat, Status.FAILED, Optional.empty(), Optional.of("Retry"));
    store.retry(store.read(id));
    store.exchanges().finish(chat, Status.FAILED, Optional.empty(), Optional.of("Unavailable"));
    final TurnDbo reply = chat.toBuilder().interview(Optional.of(InterviewStep.REPLY))
        .results(Optional.of(new InterviewResults(3, 0, 1, 1))).build();
    final Path folder = checkout.resolve(CanaiDirectory.NAME).resolve("investigations")
        .resolve(id.toString()).resolve("messages").resolve(chat.id().toString());
    Files.write(folder.resolve("metadata.yml"), TicketYaml.bytes(reply));
    return reply.created();
  }

  static Instant needsInput(TicketGitRepoStorage store) throws IOException {
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Filters", "Save filters",
        TicketPriority.MEDIUM, false, UiDemoHarness.ENGINE, UiDemoHarness.ENGINE, "filters"));
    final TicketDbo ticket = store.tickets().saveTicket(draft.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().request(ticket.id(), ticket.version(),
        List.of("Name?", "Save?", "Sort?", "Size?", "Color?"));
    final TicketInputDbo resumed = round.toBuilder().state(TicketInputDbo.State.RESUMED)
        .resumedAt(Optional.of(OffsetDateTime.now()))
        .results(Optional.of(new InterviewResults(0, 1, 1, 0))).build();
    final Path folder = store.checkout().resolve(CanaiDirectory.NAME).resolve("tickets")
        .resolve(ticket.id().value()).resolve("input").resolve(round.id().toString());
    EventFixture.at(folder.resolve("metadata.yml")).write(TicketYaml.bytes(resumed));
    store.refresh();
    store.input().request(ticket.id(), ticket.version(), "Again?");
    return resumed.resumedAt().orElseThrow().toInstant();
  }
}
