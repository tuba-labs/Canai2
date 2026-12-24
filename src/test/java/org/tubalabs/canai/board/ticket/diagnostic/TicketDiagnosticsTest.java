package org.tubalabs.canai.board.ticket.diagnostic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class TicketDiagnosticsTest extends TicketRepositoryFixture {
  private static final String PRIVATE =
      "Bearer secret C:\\Users\\Private /home/me RAW_LOG token=abc";

  @ParameterizedTest
  @ValueSource(strings = {"TARGET_CHANGED", "TARGET_CHANGED_DURING_PUSH"})
  void explainsCompetingUpdatesWithoutExportingFreeTextOrLaunchingWork(String code)
      throws IOException {
    final TicketDiagnosticDbo failure = mergeFailure(code, 0);
    final TicketId id = failure.ticketId();
    open();
    final TicketExplanation explanation = current(id);
    assertThat(explanation.problem()).contains("testing branch changed");
    assertThat(explanation.state()).contains("implementation is preserved");
    assertThat(explanation.next()).contains("Retry", "another merge", "latest testing branch");
    assertThat(explanation.shareText())
        .contains("Canai verifies", "manual testing", "Cancel ticket", code,
            "Expected commit · " + "a".repeat(40), "Observed commit · " + "b".repeat(40))
        .doesNotContain("Rework", "Move to history", "secret", "Users", "home", "RAW_LOG",
            "session-identifier", "token", failure.id().toString(), id.value());
    assertThat(store.prompts().history(id)).hasSize(1);
    assertThat(store.metadata(id).ready()).isFalse();

    store.retryExecution(id, store.metadata(id).version(), failure.id());
    assertThat(current(id).next()).contains("already queued");
    assertThat(current(id).actions().rework()).isFalse();
  }

  @Test
  void distinguishesAnUnconfirmedPushFromLocalTrackingFailureAndVerification() {
    final TicketDiagnosticDbo evidence = mergeFailure("PUBLICATION_UNCONFIRMED", 1);
    final TicketExplanation unknown = current(evidence.ticketId());
    assertThat(unknown.problem()).contains("successful push", "could not confirm");
    assertThat(unknown.state()).contains("may already be on the testing branch");
    assertThat(unknown.next()).contains("Check the remote testing branch");
    assertThat(unknown.shareText()).contains("Retry", "Cancel ticket archives this ticket",
        "Published changes get a separate withdrawal ticket").doesNotContain("Rework");

    final TicketMetadata ticket = store.metadata(evidence.ticketId());
    final Diagnosis published = Diagnosis.execution(DiagnosticStep.from(ticket),
        evidence.toBuilder().code("TRACKING_UPDATE_FAILED").build());
    assertThat(published.state()).contains("Publication is confirmed", "local copy");
    final TicketMetadata firstMerge = ticket.toBuilder().responseVersion(0).build();
    final Diagnosis rejected = Diagnosis.execution(DiagnosticStep.from(firstMerge),
        evidence.toBuilder().code("DIRTY_RESULT").build());
    assertThat(rejected.problem()).contains("Uncommitted changes", "before publishing");
    assertThat(rejected.state()).contains("unverified");
  }

  @Test
  void unreadableOptionalEvidenceLeavesTheOriginalFailureAndRecoveryUsable() throws IOException {
    final TicketDiagnosticDbo failure = mergeFailure("TARGET_CHANGED", 0);
    final TicketId id = failure.ticketId();
    at(active(id).resolve("prompts").resolve(failure.id().toString())
        .resolve("diagnostic.yml")).write("malformed: [");
    final TicketExplanation explanation = current(id);
    assertThat(explanation.shareText()).contains("unknown", "Retry").doesNotContain("RAW_LOG");
    assertThat(store.executionExplanation(id, failure.id())).contains(PRIVATE);
  }

  private TicketExplanation current(TicketId id) {
    return store.readConsistently(id, () -> new TicketDiagnostics(store)
        .explain(store.metadata(id), store.blocker(id).orElseThrow()).orElseThrow());
  }

  private TicketDiagnosticDbo mergeFailure(String code, int iteration) {
    final TicketDbo previous = iteration == 0 ? create()
        : store.tickets().saveTicket(create().toBuilder().status(TicketStatus.TEST).build());
    final TicketDbo ticket = store.tickets().saveTicket(previous.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.MERGE, ENGINE,
        PRIVATE, Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, PRIVATE,
        request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.of("session-identifier")));
    final TicketDiagnosticDbo evidence = TicketDiagnosticDbo.builder()
        .ticketId(id).id(request.id()).stage(ticket.ticketSubState().orElseThrow())
        .code(code).origin(Origin.GIT).operation(PRIVATE).observed(PRIVATE).expected(PRIVATE)
        .completed(PRIVATE).uncertainty(PRIVATE).contract(Optional.of(PRIVATE))
        .sourceRevision(Optional.of(PRIVATE)).expectedRevision(Optional.of("a".repeat(40)))
        .observedRevision(Optional.of("b".repeat(40))).build();
    store.recordWorkFailure(new TicketWorkFailureDbo(id, request.id(), PRIVATE, Kind.VERIFICATION),
        Optional.of(evidence));
    return evidence;
  }
}
