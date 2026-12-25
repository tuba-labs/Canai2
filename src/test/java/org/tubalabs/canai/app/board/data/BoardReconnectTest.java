package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardConfigurations;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.git.BoardHistory;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.tools.IdGenerator;
import org.tubalabs.canai.tools.ManualClock;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
@Import(InMemoryBoards.class)
@DirtiesContext
@Timeout(20)
class BoardReconnectTest {
  @TempDir
  static Path runtime;

  @MockitoBean
  StartupChecks startup;
  @MockitoBean
  GitCheckout git;
  @MockitoBean
  BoardHistory history;

  @DynamicPropertySource
  static void temporaryRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Reconnect {
    final ManualClock clock = new ManualClock(Instant.EPOCH);

    @Bean
    @Primary
    BoardActivity timedActivity() {
      return new BoardActivity(clock);
    }

    // Exercise production synchronization without starting the engine or scheduled jobs.
    @Bean
    BoardSynchronization synchronization(BoardActivity activity, BoardBaseService boards,
        BoardTicketManager tickets, BoardMemoryManager memories, RestartAdmission admission,
        BoardConfigurations configurations, BoardHistory history) {
      return new BoardSynchronization(activity, boards, tickets, memories, history, admission,
          configurations);
    }
  }

  @Test
  void browserGetsLoadingFeedbackBeforeFirstRead(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "cold");
    final String path = "/r/cold/";
    mvc.perform(get(path).header("Sec-Fetch-Dest", "document"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Loading board")))
        .andExpect(content().string(containsString("data-resume=\"true\"")));
    assertThat(tickets.displayRevision(board)).isEmpty();
    mvc.perform(get(path).header("X-Canai-Board", "reconnect"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("class=\"lanes\"")))
        .andExpect(content().string(not(containsString("Loading board"))));
  }

  @Test
  void expiredViewStaysVisibleWhileReturningTabsShareOneRefresh(@Autowired MockMvc mvc,
      @Autowired Reconnect fixture, @Autowired BoardActivity activity,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets,
      @Autowired BoardMemoryManager memories) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "idle");
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Path data = store.checkout();
    Files.writeString(data.resolveSibling("share-board-history.txt"), board.gitPath());
    final TicketDbo ticket = create(store, "Original");
    final String path = "/r/idle/";
    mvc.perform(get(path)).andExpect(status().isOk());
    fixture.clock.advance(Duration.ofHours(2));
    mvc.perform(get(path).header("X-Canai-Board", "poll")).andExpect(status().isNoContent())
        .andExpect(header().string("X-Canai-Board-Paused", "1"));
    verifyNoInteractions(history);
    final TicketGitRepoStorage external = new TicketGitRepoStorage(data, new IdGenerator(),
        fixture.clock, () -> null);
    create(external, "Arrived during pause");
    assertThat(store.display().tickets().listActive()).hasSize(1);

    final CompletableFuture<Void> afterCheckpoint = new CompletableFuture<>();
    final CompletableFuture<Void> reading = new CompletableFuture<>();
    when(history.checkpoint(data, board.gitPath())).thenReturn("local");
    when(history.synchronize(eq(data), any(), eq("local"))).thenAnswer(call -> {
      afterCheckpoint.complete(null);
      // Only the subsequent index wait should put this thread into TIMED_WAITING.
      reading.get();
      return Optional.empty();
    });
    cached(mvc, path);
    final FutureTask<ResultActions> open = new FutureTask<>(() ->
        mvc.perform(get(path).header("X-Canai-Board", "reconnect")));
    final Thread worker = Thread.startVirtualThread(open);
    afterCheckpoint.get(5, TimeUnit.SECONDS);
    cached(mvc, path);
    final FutureTask<ResultActions> reconnect = new FutureTask<>(() ->
        mvc.perform(get(path).header("X-Canai-Board", "reconnect")));
    store.readSnapshot(ticket.id(), () -> {
      reading.complete(null);
      await().until(() -> worker.getState() == Thread.State.TIMED_WAITING || open.isDone());
      assertThat(open.isDone()).isFalse();
      joinOpen(reconnect);
      assertThat(activity.paused(board.id())).isTrue();
      synchronized (store.dependencies()) {
        synchronized (memories.suggestionsForBoard(board)) {
          synchronized (memories.forBoard(board)) {
            assertThat(open.isDone() || reconnect.isDone()).isFalse();
          }
        }
      }
      return true;
    });
    open.get().andExpect(status().isOk())
        .andExpect(content().string(containsString("Arrived during pause")));
    reconnect.get().andExpect(status().isOk())
        .andExpect(content().string(containsString("Arrived during pause")));
    verify(history).checkpoint(data, board.gitPath());
    verify(history).synchronize(eq(data), any(), eq("local"));
    assertThat(activity.paused(board.id())).isFalse();
    create(store, "Live update");
    mvc.perform(get(path).header("X-Canai-Board", "poll")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Live update")));
  }

  private void cached(MockMvc mvc, String path) throws Exception {
    mvc.perform(get(path).header("Sec-Fetch-Dest", "document"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("data-resume=\"true\"")))
        .andExpect(content().string(containsString("Original")))
        .andExpect(content().string(not(containsString("Arrived during pause"))))
        .andExpect(content().string(not(containsString("Refresh board"))));
  }

  private void joinOpen(FutureTask<ResultActions> request) {
    final Thread waiter = Thread.startVirtualThread(request);
    await().until(() -> waiter.getState() == Thread.State.WAITING || request.isDone());
    assertThat(request.isDone()).isFalse();
  }

  @Test
  void prolongedReaderLeavesOnlyItsBoardPausedUntilRetry(@Autowired MockMvc mvc,
      @Autowired BoardActivity activity, @Autowired BoardBaseService boards,
      @Autowired BoardTicketManager tickets) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "busy");
    register(boards, "other");
    mvc.perform(get("/r/other/")).andExpect(status().isOk());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, "Preserved change");
    activity.pause(board.id());
    final String path = "/r/busy/";
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Loading board")));
    final FutureTask<ResultActions> open = new FutureTask<>(() ->
        mvc.perform(get(path).header("X-Canai-Board", "reconnect")));
    final CompletableFuture<Void> reading = new CompletableFuture<>();
    final CompletableFuture<Void> release = new CompletableFuture<>();
    final FutureTask<Void> reader = new FutureTask<>(() -> store.readSnapshot(ticket.id(), () -> {
      reading.complete(null);
      return release.join();
    }));
    Thread.startVirtualThread(reader);
    try {
      reading.get(5, TimeUnit.SECONDS);
      final Thread worker = Thread.startVirtualThread(open);
      await().until(() -> worker.getState() == Thread.State.TIMED_WAITING || open.isDone());
      mvc.perform(get("/r/other/")).andExpect(status().isOk());
      assertThat(open.isDone()).isFalse();
      open.get(5, TimeUnit.SECONDS).andExpect(status().isServiceUnavailable())
          .andExpect(content().string(not(containsString("Retry refresh"))))
          .andExpect(content().string(not(containsString("Preserved change"))));
      verifyNoInteractions(history);
      assertThat(activity.paused(board.id())).isTrue();
    } finally {
      release.complete(null);
    }
    reader.get();
    mvc.perform(get(path).header("X-Canai-Board", "reconnect")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Preserved change")));
    assertThat(activity.paused(board.id())).isFalse();
  }

  private BoardBaseDbo register(BoardBaseService boards, String id) throws IOException {
    final Path directory = Files.createDirectories(boards.boardsDirectory().resolve(id));
    Files.createDirectory(directory.resolve("checkout"));
    Files.createDirectory(directory.resolve("board"));
    Files.writeString(directory.resolve("settings.yml"),
        "id: " + id + "\nname: " + id + "\ngitPath: https://example.test/" + id + ".git\n");
    return boards.find(id).orElseThrow();
  }

  private TicketDbo create(TicketGitRepoStorage store, String title) {
    final EngineChoice engine = new EngineChoice("codex", null, null);
    return store.tickets().createTicket(new TicketDraft(title, "", TicketPriority.MEDIUM, false,
        engine, engine));
  }
}
