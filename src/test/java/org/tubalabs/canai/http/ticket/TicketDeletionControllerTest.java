package org.tubalabs.canai.http.ticket;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.GitTicketRefs;
import org.tubalabs.canai.integration.git.GitTicketRefs.Match;
import org.tubalabs.canai.integration.git.GitTicketRefs.Origin;

@Tag("automated-integration")
@SpringBootTest
@Import(InMemoryBoards.class)
@AutoConfigureMockMvc
@DirtiesContext
class TicketDeletionControllerTest {
  @MockitoBean
  org.tubalabs.canai.integration.git.GitCheckout git;

  private static final EngineChoice ENGINE =
      new EngineChoice("fixture", new AIModel("sample"), AIEffort.HIGH);

  @TempDir
  static Path runtime;

  @MockitoBean
  StartupChecks startup;

  @MockitoBean
  GitTicketRefs refs;

  @Autowired
  MockMvc mvc;

  @MockitoSpyBean
  BoardBaseService boards;

  @Autowired
  BoardTicketManager all;

  @DynamicPropertySource
  static void useTemporaryRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @BeforeEach
  void ready() {
    when(startup.ready()).thenReturn(true);
  }

  @Test
  void movesOnlyReviewedDraftsToAnotherRegisteredBoard() throws Exception {
    final String board = "move-source";
    final TicketGitRepoStorage source = memoryStore(board);
    final TicketGitRepoStorage destination = memoryStore("move-target");
    final TicketDbo ticket = draft(source, false, "draft");
    final TicketDbo ready = draft(source, true, "");
    final String url = ticketUrl(board, ticket) + "/move";
    final String forbidden = ticketUrl(board, ready) + "/move";
    mvc.perform(get(boardUrl(board))).andExpect(status().isOk())
        .andExpect(content().string(containsString(url)))
        .andExpect(content().string(not(containsString(forbidden))));
    mvc.perform(get(ticketUrl(board, ticket))).andExpect(status().isOk())
        .andExpect(content().string(containsString(url + "?from=detail")));
    final MvcResult form = mvc.perform(get(url)).andExpect(status().isOk())
        .andExpect(content().string(containsString("<option value=\"move-target\"")))
        .andExpect(content().string(not(containsString("<option value=\"move-source\""))))
        .andReturn();
    mvc.perform(post(url).param("version", "1").param("sequence", "1")
        .param("destination", "move-target")).andExpect(status().isForbidden());
    for (final String invalid : new String[]{"", board, "unknown"}) {
      mvc.perform(move(form, url, invalid)).andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("Choose another registered board.")));
    }
    mvc.perform(move(form, forbidden, "move-target")).andExpect(status().isConflict());
    assertThat(destination.tickets().listActive()).isEmpty();
    mvc.perform(move(form, url, "move-target"))
        .andExpect(redirectedUrl(ticketUrl("move-target", ticket)));
    assertThat(destination.tickets().find(ticket.id())).contains(ticket);
    assertThat(source.tickets().listActive()).containsExactly(ready.metadata());
    mvc.perform(move(form, url, "move-target")).andExpect(status().isNotFound());
  }

  @Test
  void offersMoveForNeedsInputButRejectsAConfirmationAfterAnAnswer() throws Exception {
    final String board = "move-interview";
    final TicketGitRepoStorage source = memoryStore(board);
    final TicketGitRepoStorage destination = memoryStore("move-questions");
    final TicketDbo running = source.tickets().saveTicket(draft(source, false, "").toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final String url = ticketUrl(board, running) + "/move";
    mvc.perform(get(ticketUrl(board, running))).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(url))));
    final TicketInputDbo round = source.input().request(running.id(), running.version(), "Why?");
    mvc.perform(get(boardUrl(board))).andExpect(content().string(containsString(url)));
    mvc.perform(get(ticketUrl(board, running))).andExpect(content().string(containsString(url)));
    final MvcResult form = mvc.perform(get(url)).andExpect(status().isOk()).andReturn();
    source.input().answer(running.id(), round.ticketVersion(), round.id(), "Reason");
    mvc.perform(move(form, url, "move-questions")).andExpect(status().isConflict())
        .andExpect(content().string(containsString("The ticket changed")));
    assertThat(destination.tickets().listActive()).isEmpty();
    assertThat(source.metadata(running.id()).ready()).isTrue();
  }

  private static MockHttpServletRequestBuilder move(MvcResult form, String url, String destination) {
    final Map<String, Object> model = form.getModelAndView().getModel();
    return post(url).session(session(form)).param("ticketToken", (String) model.get("ticketToken"))
        .param("version", Long.toString(((TicketMetadata) model.get("ticket")).version()))
        .param("sequence", model.get("sequence").toString()).param("destination", destination);
  }

  @Test
  void changesReadinessOnlyForCheckedCurrentTodoTickets() throws Exception {
    final String board = "todo-ready";
    final TicketGitRepoStorage store = memoryStore(board);
    final TicketDbo first = draft(store, false, "");
    final TicketDbo second = draft(store, true, "");
    final TicketDbo unchecked = draft(store, false, "");
    final TicketDbo testing = store.tickets().saveTicket(draft(store, false, "").toBuilder()
        .status(TicketStatus.TEST).build());
    final MvcResult page = mvc.perform(get(boardUrl(board))).andExpect(status().isOk()).andReturn();
    mvc.perform(todo(page, board, "READY").param("selected", first.id() + ":1", second.id() + ":1",
            testing.id() + ":" + testing.version()))
        .andExpect(redirectedUrl(boardUrl(board)))
        .andExpect(flash().attribute("ticketActionError", containsString(testing.id().value())));
    assertThat(store.metadata(first.id()).ready()).isTrue();
    assertThat(store.metadata(second.id())).isEqualTo(second.metadata());
    assertThat(store.metadata(unchecked.id())).isEqualTo(unchecked.metadata());
    assertThat(store.metadata(testing.id())).isEqualTo(testing.metadata());

    mvc.perform(todo(page, board, "UNREADY").param("selected", first.id() + ":1"))
        .andExpect(flash().attribute("ticketActionError", containsString(first.id().value())));
    assertThat(store.metadata(first.id()).ready()).isTrue();
    mvc.perform(todo(page, board, "UNREADY")
            .param("selected", first.id() + ":2", second.id() + ":1"))
        .andExpect(redirectedUrl(boardUrl(board)));
    assertThat(store.metadata(first.id()).ready()).isFalse();
    assertThat(store.metadata(second.id()).ready()).isFalse();
    verifyNoInteractions(refs);
  }

  @Test
  void streamsProgressForEachDistinctTodoAndReportsSkippedTickets() throws Exception {
    final String board = "todo-progress";
    final TicketGitRepoStorage store = memoryStore(board);
    final TicketDbo current = draft(store, false, "");
    final TicketDbo stale = draft(store, false, "");
    final MvcResult page = mvc.perform(get(boardUrl(board))).andReturn();
    when(refs.find(any(), any(), any(), any(), any())).thenReturn(Optional.empty());
    for (final String action : new String[]{"READY", "UNREADY", "DELETE"}) {
      final String selected = current.id() + ":" + store.metadata(current.id()).version();
      final String stream = mvc.perform(todo(page, board, action)
          .param("selected", stale.id() + ":2", selected, selected)
          .accept("application/x-ndjson")).andExpect(status().isOk())
          .andExpect(content().contentTypeCompatibleWith("application/x-ndjson"))
          .andReturn().getResponse().getContentAsString(UTF_8);
      assertThat(stream).containsSubsequence("\"progress\":0", "0 of 2 processed",
          "\"progress\":50", "1 of 2 processed", "\"type\":\"result\"", "\"total\":2",
          "\"succeeded\":1", stale.id() + " skipped");
      if (!action.equals("DELETE")) {
        assertThat(store.metadata(current.id()).ready()).isEqualTo(action.equals("READY"));
      }
    }
    assertThat(store.tickets().listActive()).containsExactly(stale.metadata());
  }

  @Test
  void validatesTheWholeSelectionBeforeDeletingAndReportsIndividualBlockers() throws Exception {
    final String board = "todo-delete";
    final TicketGitRepoStorage store = memoryStore(board);
    final TicketDbo blocked = draft(store, false, "");
    final TicketDbo stale = draft(store, false, "");
    final TicketDbo first = draft(store, true, "");
    final TicketDbo second = draft(store, false, "");
    final TicketDbo unchecked = draft(store, false, "");
    final MvcResult page = mvc.perform(get(boardUrl(board))).andExpect(status().isOk()).andReturn();
    mvc.perform(post(boardUrl(board) + "tickets/todo-actions").param("action", "DELETE")
        .param("selected", first.id() + ":1")).andExpect(status().isForbidden());
    mvc.perform(todo(page, board, "DELETE")).andExpect(redirectedUrl(boardUrl(board)));
    mvc.perform(todo(page, board, "DELETE").param("selected", first.id() + ":1", "bad"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(refs);

    final TicketDbo edited = store.tickets().saveTicket(stale.toBuilder().title("Edited").build());
    when(refs.find(any(), any(), any(), any(), any()))
        .thenReturn(Optional.of(new Match("reserved", Origin.REMOTE))).thenReturn(Optional.empty());
    mvc.perform(todo(page, board, "DELETE").param("selected", blocked.id() + ":1",
            stale.id() + ":1", first.id() + ":1", first.id() + ":1", second.id() + ":1"))
        .andExpect(redirectedUrl(boardUrl(board)))
        .andExpect(flash().attribute("ticketActionError", containsString("reserved")))
        .andExpect(flash().attribute("ticketActionError", containsString(stale.id().value())));
    assertThat(store.tickets().listActive()).containsExactlyInAnyOrder(
        blocked.metadata(), edited.metadata(), unchecked.metadata());
  }

  private static MockHttpServletRequestBuilder todo(MvcResult page, String board, String action) {
    final String token = (String) page.getModelAndView().getModel().get("ticketToken");
    return post(boardUrl(board) + "tickets/todo-actions").session(session(page))
        .param("ticketToken", token).param("action", action);
  }

  @Test
  void deletesAReadyTicketWithAConfiguredSuffixAndAllItsRecords(@Autowired UsageHistory usage)
      throws Exception {
    final String board = "delete-ready";
    final TicketGitRepoStorage store = store(board);
    final TicketDbo ticket = draft(store, true, "branch_suffix");
    store.comments().add(ticket.id(), "Tester", "Earlier comment");
    final TicketAttachmentDbo attachment = store.attachments().add(ticket.id(), "Tester",
        "notes.txt", "text/plain", new ByteArrayInputStream("notes".getBytes(UTF_8)));
    final String url = ticketUrl(board, ticket);
    final Path checkout = boards.checkoutDirectory(boards.find(board).orElseThrow());

    final MvcResult page = mvc.perform(get(boardUrl(board))).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString(UTF_8))
        .containsSubsequence("<dialog id=\"delete-ticket\"", "attachments and its history",
            "name=\"ticketToken\"", "name=\"version\"", "Keep ticket", "Delete ticket</button>",
            "To do (1)", "<footer class=\"ticket-card-footer\"", "ticket-ready", "</form>",
            "class=\"ticket-delete-request\"", "action=\"" + url + "/delete\"",
            "data-version=\"" + ticket.version() + "\"", "aria-haspopup=\"dialog\">Delete</button>",
            "form=\"todo-actions\"", "</footer>")
        .doesNotContain("ticket-delete-link");
    mvc.perform(get(url)).andExpect(status().isOk())
        .andExpect(content().string(containsString(url + "/delete?from=detail")));
    verifyNoInteractions(refs);

    mvc.perform(get(url + "/delete"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(ticket.title())))
        .andExpect(content().string(containsString("removes its attachments and history")))
        .andExpect(content().string(containsString("action=\"" + url + "/delete\"")))
        .andExpect(content().string(containsString("name=\"version\" value=\"1\"")));
    mvc.perform(submit(page, url, ticket.version()))
        .andExpect(redirectedUrl(boardUrl(board)));

    final long now = System.currentTimeMillis();
    final long queue = usage.report(board, now - 60000, now + 1, java.util.Map.of())
        .totals.worker.get(ticket.id().value());
    assertThat(queue).isPositive();
    assertThat(usage.report(board, now - 60000, now + 60000, java.util.Map.of())
        .totals.worker).containsEntry(ticket.id().value(), queue);
    assertThat(store.checkout().resolve(".canai/tickets").resolve(ticket.id().value()))
        .doesNotExist();
    assertThat(store.tickets().find(ticket.id())).isEmpty();
    all.refresh(boards.find(board).orElseThrow());
    assertThat(store.history().archiveMonths()).isEmpty();
    mvc.perform(get(boardUrl(board))).andExpect(status().isOk())
        .andExpect(content().string(containsString("To do (0)")));
    mvc.perform(get(url)).andExpect(status().isNotFound());
    mvc.perform(get(url + "/attachments/" + attachment.id())).andExpect(status().isNotFound());
  }

  @Test
  void keepsTheTicketWhenDismissedOrSubmittedWithAnInvalidTokenOrOldVersion() throws Exception {
    final String board = "delete-stale";
    final TicketGitRepoStorage store = store(board);
    final TicketDbo ticket = draft(store, false, "");
    final String url = ticketUrl(board, ticket);
    final MvcResult confirmation = mvc.perform(get(url + "/delete").param("from", "detail"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"" + url + "\">Keep ticket")))
        .andReturn();
    mvc.perform(get(url)).andExpect(status().isOk());
    assertThat(store.tickets().find(ticket.id())).contains(ticket);

    mvc.perform(post(url + "/delete").session(session(confirmation))
            .param("version", Long.toString(ticket.version())).param("ticketToken", "invalid"))
        .andExpect(status().isForbidden());
    final TicketDbo edited = store.tickets().saveTicket(ticket.toBuilder().title("Changed").build());
    mvc.perform(submit(confirmation, url, ticket.version()))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("The ticket changed")));
    assertThat(store.tickets().find(ticket.id())).contains(edited);
    verify(refs).find(any(), any(), any(), any(), any());
  }

  @Test
  void rechecksTheWorkerLeaseBeforeDeleting() throws Exception {
    final String board = "delete-worker";
    final TicketGitRepoStorage store = memoryStore(board);
    final TicketDbo ticket = draft(store, true, "");
    final String url = ticketUrl(board, ticket);
    final MvcResult confirmation = mvc.perform(get(url + "/delete"))
        .andExpect(status().isOk()).andReturn();
    assertThat(store.leases().claim(ticket.metadata(), UUID.randomUUID(), Instant.EPOCH))
        .isPresent();

    mvc.perform(submit(confirmation, url, ticket.version()))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("A worker has claimed this ticket.")));
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    verify(refs).find(any(), any(), any(), any(), any());
  }

  @Test
  void rechecksEveryTicketBranchAndKeepsTheTicketOnAnInconclusiveRead() throws Exception {
    final String board = "delete-refs";
    final TicketGitRepoStorage store = memoryStore(board);
    final TicketDbo ticket = draft(store, false, "renamed");
    final String url = ticketUrl(board, ticket);
    final String base = "canai/" + ticket.id();
    final String earlier = base + "_" + "a".repeat(51);
    final Path checkout = boards.checkoutDirectory(boards.find(board).orElseThrow());
    final Path workspace = runtime.resolve("runs").resolve(board).resolve(ticket.id().value())
        .resolve("workspace");
    when(refs.find(eq(checkout), eq(workspace), any(), any(), eq(Set.of())))
        .thenReturn(Optional.empty()).thenAnswer(invocation -> {
          final Supplier<GitRemote> remote = invocation.getArgument(2);
          final Predicate<String> owned = invocation.getArgument(3);
          assertThat(remote.get().url()).isEqualTo("https://example.com/" + board + ".git");
          assertThat(owned.test(base)).isTrue();
          assertThat(owned.test(ticket.branchName())).isTrue();
          assertThat(owned.test(earlier)).isTrue();
          assertThat(owned.test(base + "_Other")).isFalse();
          assertThat(owned.test("canai/CA-251201-" + ticket.id().shortId())).isFalse();
          return Optional.of(new Match(earlier, Origin.REMOTE));
        }).thenThrow(new GitCheckoutException("Test Git failure"));

    final MvcResult confirmation = mvc.perform(get(url + "/delete"))
        .andExpect(status().isOk()).andReturn();
    mvc.perform(submit(confirmation, url, ticket.version()))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("The board remote has ticket branch " + earlier)));
    mvc.perform(get(url + "/delete")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Could not verify ticket branches")))
        .andExpect(content().string(not(containsString("ticket-delete-submit"))));
    mvc.perform(submit(confirmation, url, ticket.version()))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("Could not verify ticket branches")));
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
  }

  @Test
  void offersDeletionOnSavedReleaseDraftsAndHidesItOutsideTodo() throws Exception {
    final String board = "delete-release";
    final TicketGitRepoStorage store = store(board);
    final ReleaseCandidate release = new ReleaseCandidate("a".repeat(40), "test", "deploy", "rc");
    final TicketId id = store.tickets().newDraftId();
    final TicketDbo draft = store.tickets().createTicket(
        TicketDraft.release(release, id, Instant.now(), ENGINE, ENGINE));
    final TicketDbo testing = store.tickets().saveTicket(draft(store, false, "").toBuilder()
        .status(TicketStatus.TEST).build());
    final String releaseUrl = ticketUrl(board, draft);
    final String testingUrl = ticketUrl(board, testing);

    mvc.perform(get(boardUrl(board))).andExpect(status().isOk())
        .andExpect(content().string(containsString("action=\"" + releaseUrl + "/delete\"")))
        .andExpect(content().string(not(containsString(testingUrl + "/delete"))));
    mvc.perform(get(releaseUrl)).andExpect(status().isOk())
        .andExpect(content().string(containsString(releaseUrl + "/delete?from=detail")));
    mvc.perform(get(testingUrl)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(testingUrl + "/delete"))));
    mvc.perform(get(boardUrl(board) + "tickets/new")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("ticket-delete-link"))));
    verifyNoInteractions(refs);

    final MvcResult confirmation = mvc.perform(get(releaseUrl + "/delete"))
        .andExpect(status().isOk()).andReturn();
    verify(refs).find(any(), any(), any(), any(), eq(Set.of("test", "deploy")));
    mvc.perform(submit(confirmation, testingUrl, testing.version())).andExpect(status().isConflict());
    mvc.perform(submit(confirmation, releaseUrl, draft.version()))
        .andExpect(redirectedUrl(boardUrl(board)));
    assertThat(store.tickets().listActive()).containsExactly(testing.metadata());
  }

  private TicketGitRepoStorage store(String id) throws IOException {
    final BoardBaseDbo registered = register(id);
    final Path checkout = Files.createDirectories(runtime.resolve(id).resolve("board"));
    doReturn(checkout).when(boards).boardCheckoutDirectory(registered);
    return all.forBoard(registered);
  }

  private TicketGitRepoStorage memoryStore(String id) throws IOException {
    return all.forBoard(register(id));
  }

  private BoardBaseDbo register(String id) throws IOException {
    final Path board = Files.createDirectories(boards.boardsDirectory().resolve(id));
    Files.writeString(board.resolve("settings.yml"), """
        id: %s
        name: Ticket deletion
        gitPath: https://example.com/%s.git
        """.formatted(id, id));
    Files.createDirectory(board.resolve("checkout"));
    Files.createDirectory(board.resolve("board"));
    return boards.find(id).orElseThrow();
  }

  private static TicketDbo draft(TicketGitRepoStorage store, boolean ready, String suffix) {
    return store.tickets().createTicket(new TicketDraft("Delete this draft", "Description",
        TicketPriority.MEDIUM, ready, ENGINE, ENGINE, suffix));
  }

  private static String boardUrl(String board) {
    return "/r/" + board + "/";
  }

  private static String ticketUrl(String board, TicketDbo ticket) {
    return boardUrl(board) + "tickets/" + ticket.id();
  }

  private static MockHttpSession session(MvcResult page) {
    return (MockHttpSession) page.getRequest().getSession(false);
  }

  private static MockHttpServletRequestBuilder submit(MvcResult page, String url, long version) {
    final String token = (String) page.getModelAndView().getModel().get("ticketToken");
    return post(url + "/delete").session(session(page)).param("ticketToken", token)
        .param("version", Long.toString(version));
  }
}
