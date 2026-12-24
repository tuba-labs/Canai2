package org.tubalabs.canai.app.notification.problems;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.app.notification.settings.Destination.Subscriptions;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Result;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class BoardProblemAlertsTest {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team board", "local", null);
  private static final Problem ISSUE = problem("tickets/CA-261219-ABC234/private/path");
  private final BoardTicketProblems tickets = mock(BoardTicketProblems.class);
  private final BoardReadiness branches = mock(BoardReadiness.class);
  private final BoardMcpStatus mcp = mock(BoardMcpStatus.class);
  private final NotificationQueue queue = mock(NotificationQueue.class);
  private final Access access = new Access("private address", "private credential");
  @TempDir
  Path root;
  private BoardProblemAlerts alerts;
  private BoardProblemCache cache;
  private NotificationSettings settings;

  @BeforeEach
  void restart() {
    final NotificationProvider provider = mock(NotificationProvider.class);
    when(provider.id()).thenReturn("fixture");
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", root.toString());
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    settings = NotificationFixture.settings(runtime, yaml, provider);
    final BoardProblemSource source = new BoardProblemSource(tickets, branches, mcp);
    cache = new BoardProblemCache(source, new ProblemCacheRepository(runtime));
    alerts = new BoardProblemAlerts(settings, cache,
        new ProblemWatchRepository(runtime, yaml), queue);
    when(mcp.cached(BOARD)).thenReturn(new Status("test",
        new Result("private", State.CURRENT, "")));
  }

  private static Problem problem(String key) {
    return new Problem(key, "private diagnostics", ProblemLevel.WARN);
  }

  private void check() throws IOException {
    cache.refresh(BOARD);
    alerts.scan(BOARD);
  }

  private void subscribe(String name) throws IOException {
    settings.save("", new Destination(UUID.randomUUID(), name, "fixture", true,
        Subscriptions.builder().boardProblem(true).build(), "https://host.example"),
        Optional.empty(), access, false);
  }

  @Test
  void subscriptionsAndAlertRetriesReadTheSavedCheckWithoutScanning() throws IOException {
    subscribe("One");
    alerts.scan(BOARD);
    verifyNoInteractions(tickets, queue);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE));
    check();
    restart();
    subscribe("Two");
    alerts.scan(BOARD);
    alerts.scan(BOARD);
    verify(tickets).forBoard(BOARD);
    verifyNoInteractions(queue);
    assertThat(cache.report(BOARD).items()).containsExactly(ISSUE);
    assertThat(cache.latest(BOARD).orElseThrow().toString()).doesNotContain("private");
  }

  @Test
  void baselinesEachSubscriberAndRemembersOnlyActiveOccurrences() throws IOException {
    alerts.scan(BOARD);
    verifyNoInteractions(tickets);
    subscribe("One");
    when(tickets.forBoard(BOARD)).thenReturn(List.of(problem("historic")));
    check();
    restart();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(problem("historic"),
        problem("notification/private"), problem("notifications/storage")));
    check();
    verifyNoInteractions(queue);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE, ISSUE));
    check();
    subscribe("Two");
    check();
    restart();
    check();
    verify(queue).standalone(eq("team"), any(), any(), any());
    when(tickets.forBoard(BOARD)).thenReturn(List.of());
    check();
    restart();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE));
    check();
    final ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
    final ArgumentCaptor<Notification> messages = ArgumentCaptor.forClass(Notification.class);
    verify(queue, times(3)).standalone(eq("team"), any(), keys.capture(), messages.capture());
    assertThat(keys.getAllValues()).doesNotHaveDuplicates();
    assertThat(messages.getAllValues()).allSatisfy(message -> {
      assertThat(message.event()).isEqualTo(Event.BOARD_PROBLEM);
      assertThat(message.title()).contains("Team board", "CA-261219-ABC234");
      assertThat(message.excerpt()).isEqualTo("https://host.example/r/team/problems");
      assertThat(message.toString()).doesNotContain("private");
    });
  }

  @Test
  void reenableStartsANewBaselineAndOrdinaryEditsKeepIt() throws IOException {
    subscribe("One");
    check();
    edit(false);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE));
    edit(true);
    check();
    verifyNoInteractions(queue);
    edit(true);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE, problem("another")));
    check();
    verify(queue).standalone(eq("team"), any(), any(), any());
  }

  private void edit(boolean enabled) throws IOException {
    final View view = settings.list("").getFirst();
    settings.save("", view.destination().toBuilder().enabled(enabled).build(),
        Optional.of(view.revision()), access, false);
  }

  @Test
  void failedReadCannotInitializeOrResolveTicketProblems() throws IOException {
    subscribe("One");
    when(tickets.forBoard(BOARD)).thenThrow(new IOException("private data"))
        .thenReturn(List.of(ISSUE)).thenThrow(new IOException("private data"))
        .thenReturn(List.of(ISSUE));
    check();
    check();
    verifyNoInteractions(queue);
    check();
    check();
    final ArgumentCaptor<Notification> message = ArgumentCaptor.forClass(Notification.class);
    verify(queue).standalone(eq("team"), any(), any(), message.capture());
    assertThat(message.getValue().status()).isEqualTo("Cannot read tickets and knowledge");
  }

  @Test
  void unavailableCatalogCannotBaselineOrResolveMissingReferences() throws IOException {
    subscribe("One");
    final Problem missing = problem("CA-261219-ABC234/memory/private");
    final Problem unavailable = problem(BoardTicketProblems.KNOWLEDGE_UNAVAILABLE);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(unavailable));
    check();
    restart();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(missing));
    check();
    verifyNoInteractions(queue);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(unavailable)).thenReturn(List.of(missing))
        .thenReturn(List.of()).thenReturn(List.of(missing));
    check();
    check();
    check();
    check();
    final ArgumentCaptor<Notification> messages = ArgumentCaptor.forClass(Notification.class);
    verify(queue, times(2)).standalone(eq("team"), any(), any(), messages.capture());
    assertThat(messages.getAllValues()).extracting(Notification::status)
        .containsExactly("Cannot read knowledge categories", "Missing knowledge reference");
  }

  @Test
  void failedTicketBaselineDoesNotHideNewBranchProblems() throws IOException {
    subscribe("One");
    when(tickets.forBoard(BOARD)).thenThrow(new IOException());
    check();
    when(branches.problems(BOARD)).thenReturn(List.of("private remote"));
    check();
    final ArgumentCaptor<Notification> message = ArgumentCaptor.forClass(Notification.class);
    verify(queue).standalone(eq("team"), any(), any(), message.capture());
    assertThat(message.getValue().title()).contains("Git branches");
  }

  @Test
  void recoversPendingEnqueueAfterResolutionWithoutLeakingTheProblem() throws IOException {
    subscribe("One");
    check();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE));
    doThrow(new IOException()).doNothing().when(queue).standalone(any(), any(), any(), any());
    assertThatThrownBy(() -> check()).isInstanceOf(IOException.class);
    restart();
    when(tickets.forBoard(BOARD)).thenReturn(List.of());
    check();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE));
    check();
    final ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
    final ArgumentCaptor<Notification> messages = ArgumentCaptor.forClass(Notification.class);
    verify(queue, times(3)).standalone(eq("team"), any(), keys.capture(), messages.capture());
    assertThat(keys.getAllValues().get(0)).isEqualTo(keys.getAllValues().get(1))
        .isNotEqualTo(keys.getAllValues().get(2));
    assertThat(messages.getAllValues()).containsOnly(messages.getValue());
    assertThat(messages.getValue().toString()).doesNotContain("private");
  }

  @Test
  void lostAcknowledgementOfEnqueueReusesOccurrenceAfterRestart() throws IOException {
    subscribe("One");
    check();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE));
    doThrow(new IOException()).doNothing().when(queue).standalone(any(), any(), any(), any());
    assertThatThrownBy(() -> check()).isInstanceOf(IOException.class);
    restart();
    check();
    check();
    final ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
    verify(queue, times(2)).standalone(eq("team"), any(), keys.capture(), any());
    assertThat(keys.getAllValues()).containsOnly(keys.getValue());
  }

  @Test
  void uninitializedRemoteChecksCannotResolveAnIssueOnRestart() throws IOException {
    subscribe("One");
    check();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(problem("board-history")));
    when(branches.problems(BOARD)).thenReturn(List.of("private branch failure"));
    when(mcp.cached(BOARD)).thenReturn(new Status("test",
        Result.attention("revision", "private details")));
    check();
    when(tickets.forBoard(BOARD)).thenReturn(List.of());
    when(branches.problems(BOARD)).thenReturn(List.of());
    check();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(problem("board-history")));
    when(branches.problems(BOARD)).thenReturn(List.of("private branch failure"));
    when(tickets.historyChecked(BOARD)).thenReturn(true);
    when(branches.checked(BOARD)).thenReturn(true);
    check();
    final ArgumentCaptor<Notification> messages = ArgumentCaptor.forClass(Notification.class);
    verify(queue, times(3)).standalone(eq("team"), any(), any(), messages.capture());
    assertThat(messages.getAllValues().toString()).doesNotContain("private");
  }
}
