package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.tubalabs.canai.tools.StrictDouble.strict;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.persistence.FileReleases;
import org.tubalabs.canai.board.ticket.persistence.FileTicketLeases;
import org.tubalabs.canai.board.ticket.persistence.MemoryTickets;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.OfflineGit;
import org.tubalabs.canai.tools.ManualClock;

@Tag("automated-integration")
class OfflineTestingSessionTest {
  private final OfflineGit git = new OfflineGit();
  private final String base = git.commit();
  private final Path board = Path.of("source");
  private final Path workspace = Path.of("ticket");

  @Test
  void refreshIntegratesAnAdvancedTipAndReconcilesAnUnconfirmedPush() throws IOException {
    final TestingSession session = session();
    final String branch = TicketBranchName.forTicket(session.current().metadata());
    git.branch("test", base);
    git.edit(git.workspace.open(board, workspace, branch, base, true));
    assertThat(session.refresh()).startsWith("READY ");
    final String first = session.plan().checkpoint().source();
    final String moved = git.commit(base);
    git.branch("test", moved);
    assertThat(session.publish(first, base, List.of(), List.of())).startsWith("ADVANCED ");
    assertThat(git.pushes()).isZero();

    git.conflictOnRework();
    assertThat(session.refresh()).startsWith("INTEGRATING ");
    assertThat(git.merges.hasConflicts(workspace)).isTrue();
    git.edit(new Checkout(workspace, branch, first, base, Optional.of(moved)));
    assertThat(session.refresh()).startsWith("READY ");
    final String resolved = session.plan().checkpoint().source();
    assertThat(git.merges.includes(board, resolved, moved)).isTrue();
    git.nextPush(OfflineGit.Push.LOSE_ACK);
    assertThat(assertThrows(GitOperationException.class,
        () -> session.publish(resolved, moved, List.of(), List.of())).failure())
        .isEqualTo(GitFailure.PUBLICATION_UNCONFIRMED);
    final String published = session.plan().checkpoint().verified().orElseThrow();
    assertThat(session.refresh()).isEqualTo("PUBLISHED " + published);
    assertThat(git.pushes()).isOne();
  }

  private TestingSession session() throws IOException {
    final ManualClock clock = new ManualClock(Instant.EPOCH);
    final TicketGitRepoStorage store = new MemoryTickets(clock, BoardSettingsDbo.builder()
        .build()).store;
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("test"), AIEffort.HIGH);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Example", "Work",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketSubState step = TicketStatus.RUNNING.substate().IMPLEMENTING;
    store.tickets().saveTicket(draft.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(step)).build());

    final UUID exchange = UUID.randomUUID();
    final TicketLeaseDbo lease = new TicketLeaseDbo(draft.id(), UUID.randomUUID(),
        UUID.randomUUID(), clock.instant(), Optional.empty(), Optional.empty());
    final FileTicketLeases leases = strict(FileTicketLeases.class);
    final TicketPromptResponseService responses = strict(TicketPromptResponseService.class);
    doNothing().when(leases).check(lease);
    doReturn(leases).when(store).leases();
    doReturn(strict(FileReleases.class)).when(store).releases();
    doReturn(responses).when(store).promptResponses();
    doReturn(Optional.empty()).when(responses).find(draft.id(), exchange);

    final BoardBaseDbo registration = new BoardBaseDbo("id", "board", "fixture", null);
    final TicketExecution run = new TicketExecution(registration, store, lease);
    final BoardBranches branches = new BoardBranches(Optional.of("test"));
    final BoardSettingsManager settings = strict(BoardSettingsManager.class);
    doReturn(branches).when(settings).loadBranches(registration);
    final BoardBaseService boards = strict(BoardBaseService.class);
    final GitRemote remote = new GitRemote("fixture", Optional.empty(), Optional.empty());
    doReturn(remote).when(boards).remote(registration);
    doReturn(remote).when(boards).publicationRemote(registration);
    final DependencyGate dependencies = strict(DependencyGate.class);
    doReturn(true).when(dependencies).allows(run);
    final ResponseContract contract = strict(ResponseContract.class);
    doReturn(true).when(contract).permitsPublication(List.of());
    return new TestingSession(new TicketMergePlan(run, board, boards, git.merges), settings,
        dependencies, git.workspace, workspace, PromptType.IMPLEMENTATION,
        new AttemptDiagnostics(draft.id(), exchange, step, Optional.of(base), Optional.empty()),
        branches, contract, List.of());
  }
}
