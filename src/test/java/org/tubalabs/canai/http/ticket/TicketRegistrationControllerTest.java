package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.BoardBaseDbo;
import org.tubalabs.canai.app.BoardBaseService;
import org.tubalabs.canai.app.BoardSettingsManager;
import org.tubalabs.canai.app.BoardTicketManager;
import org.tubalabs.canai.app.StartupChecks;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;

@SpringBootTest
@AutoConfigureMockMvc
class TicketRegistrationControllerTest {
  private static final String DEFAULT_PRIORITY =
      "(?s).*<option value=\"MEDIUM\"\\s+selected=\"selected\">Medium</option>.*";

  @TempDir
  static Path runtime;

  @MockitoBean
  StartupChecks startup;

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
  void registersOnTheSelectedBoardAndShowsTheTicket(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("alpha", "Alpha", true);
    registerBoard("support", "Support", true);
    mvc.perform(get("/r/support/"))
        .andExpect(content().string(containsString("href=\"/r/support/tickets/new\"")));

    final MvcResult page = mvc.perform(get("/r/support/tickets/new"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("action=\"/r/support/tickets\"")))
        .andExpect(content().string(matchesPattern(DEFAULT_PRIORITY)))
        .andExpect(content().string(containsString("canai/{ticketId}_")))
        .andExpect(content().string(matchesPattern(
            "(?s).*id=\"ticket-branch-name\"[^>]*value=\"\".*")))
        .andExpect(content().string(matchesPattern(
            "(?s).*id=\"ticket-branch-name\"[^>]*maxlength=\"50\".*")))
        .andExpect(content().string(containsString("data-preview-url=\"/markdown/preview\"")))
        .andReturn();
    final String description = "\n# Login\n\n- Try a new account.\n";
    final MvcResult saved = mvc.perform(submit(page, "support")
            .param("title", "Allow guest sign-in").param("description", description)
            .param("priority", "HIGH").param("ready", "true").param("branchSuffix", "guest_login2"))
        .andExpect(redirectedUrl("/r/support/"))
        .andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo ticket = services(boards, all, "support").find(id).orElseThrow();
    assertThat(ticket.title()).isEqualTo("Allow guest sign-in");
    assertThat(ticket.text()).isEqualTo(description);
    assertThat(ticket.branchName()).isEqualTo("canai/" + id.value() + "_guest_login2");
    assertThat(ticket.priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(ticket.status()).isSameAs(TicketStatus.TODO);
    assertThat(ticket.ready()).isTrue();
    assertThat(ticket.version()).isOne();
    assertThat(ticket.suggestedDesignEngine()).isEqualTo(new EngineChoice("codex", null, null));
    assertThat(ticket.suggestedImplementationEngine())
        .isEqualTo(new EngineChoice("codex", null, null));
    assertThat(services(boards, all, "alpha").listActive()).isEmpty();
    mvc.perform(get("/r/support/").flashAttrs(saved.getFlashMap()))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Allow guest sign-in")))
        .andExpect(content().string(containsString(id.value())))
        .andExpect(content().string(containsString(">Ready</span>")));
  }

  @Test
  void savesEnginesCategoriesGoalsAndUploadsWithTheTicket(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("choices", "Choices", true);
    final BoardBaseDbo board = boards.find("choices").orElseThrow();
    final Path memories = Files.createDirectories(
        runtime.resolve("boards/choices/checkout/.canai/memories"));
    Files.writeString(memories.resolve("build.md"), "Build\nRun the tests.");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(
            new EngineChoice("codex", new AIModel("board-design"), AIEffort.MEDIUM)))
        .build());

    final MvcResult page = mvc.perform(get("/r/choices/tickets/new"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"board-design\"")))
        .andExpect(content().string(containsString("enctype=\"multipart/form-data\"")))
        .andExpect(content().string(not(containsString("name=\"designEngine.configured\""))))
        .andExpect(content().string(containsString("value=\"Build\"")))
        .andReturn();
    mvc.perform(category(page, "choices").param("name", "  Release  notes  "))
        .andExpect(status().isOk())
        .andExpect(content().string("Release notes"));
    mvc.perform(category(page, "choices").param("name", "Build, UI"))
        .andExpect(status().isBadRequest());
    final TicketGitRepoStorage store = all.forBoard(board);
    assertThat(store.tickets().listActive()).isEmpty();
    final byte[] bytes = {0, 1, 2};
    final UUID guideId = UUID.randomUUID();
    final String reference = "${attachment:" + guideId + "}";
    final String firstGoal = "Keep the user's choices, including categories.\nVerify " + reference;
    final MvcResult saved = mvc.perform(withToken(multipart("/r/choices/tickets")
            .file(new MockMultipartFile("attachments", "guide.txt", "text/plain", bytes))
            .file(new MockMultipartFile("attachments", "GUIDE.TXT", null, new byte[0])), page)
            .param("title", "Prepare the release").param("priority", "EMERGENCY")
            .param("description", "Read " + reference)
            .param("attachmentIds", guideId.toString(), UUID.randomUUID().toString())
            .param("designEngine.harness", "codex").param("designEngine.model", "gpt-6.2-astra")
            .param("designEngine.effort", "HIGH")
            .param("implementationEngine.harness", "codex")
            .param("implementationEngine.model", "gpt-6.2-sol")
            .param("implementationEngine.effort", "LOW")
            .param("categoryIds", "Release notes", "Build", "Build")
            .param("goals", firstGoal, "", "Download the attachment."))
        .andExpect(redirectedUrl("/r/choices/"))
        .andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.priority()).isEqualTo(TicketPriority.EMERGENCY);
    assertThat(ticket.text()).isEqualTo("Read " + reference);
    assertThat(ticket.suggestedDesignEngine())
        .isEqualTo(new EngineChoice("codex", new AIModel("gpt-6.2-astra"), AIEffort.HIGH));
    assertThat(ticket.suggestedImplementationEngine())
        .isEqualTo(new EngineChoice("codex", new AIModel("gpt-6.2-sol"), AIEffort.LOW));
    assertThat(store.categories().list(id)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactlyInAnyOrder("Build", "Release notes");
    assertThat(store.goals().list(id, false)).extracting(TicketTestableGoalDbo::text)
        .containsExactly(firstGoal, "Download the attachment.");
    assertThat(store.attachments().list(id)).extracting(TicketAttachmentDbo::storedFilename)
        .containsExactlyInAnyOrder("guide.txt", "GUIDE(2).TXT");
    final TicketAttachmentDbo attachment = store.attachments().list(id).stream()
        .filter(file -> file.storedFilename().equals("guide.txt")).findFirst().orElseThrow();
    assertThat(attachment.id()).isEqualTo(guideId);
    final ByteArrayOutputStream downloaded = new ByteArrayOutputStream();
    store.attachments().copyContent(id, attachment.id(), downloaded);
    assertThat(downloaded.toByteArray()).isEqualTo(bytes);
  }

  @Test
  void rejectsAReferenceWithoutItsAttachment(@Autowired MockMvc mvc) throws Exception {
    registerBoard("missing-file", "Missing file", true);
    final MvcResult page = mvc.perform(get("/r/missing-file/tickets/new")).andReturn();
    final String goal = "Verify ${attachment:" + UUID.randomUUID() + "}";
    mvc.perform(submit(page, "missing-file").param("title", "Keep the reference")
            .param("priority", "MEDIUM").param("goals", goal))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString(goal)))
        .andExpect(content().string(containsString("Attach the referenced files")));
  }

  @Test
  void opensTicketsAndAppliesBoardActionsWithConflictFeedback(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("actions", "Actions", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("actions").orElseThrow());
    final TicketService tickets = store.tickets();
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = tickets.createTicket(new TicketDraft("Original", "**Details**",
        TicketPriority.LOW, false, engine, engine));
    store.categories().add(ticket.id(), "Build", "System");
    final String path = "/r/actions/tickets/" + ticket.id().value();
    final MvcResult board = mvc.perform(get("/r/actions/"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"" + path + "\"")))
        .andExpect(content().string(containsString("<li>Build</li>")))
        .andExpect(content().string(containsString("↑↑↑")))
        .andReturn();
    mvc.perform(get(path))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("<strong>Details</strong>")));

    tickets.saveTicket(ticket.toBuilder().title("Edited concurrently").build());
    mvc.perform(action(board, path, "priority", ticket, "EMERGENCY"))
        .andExpect(redirectedUrl("/r/actions/"));
    final TicketDbo updated = tickets.find(ticket.id()).orElseThrow();
    assertThat(updated.title()).isEqualTo("Edited concurrently");
    assertThat(updated.priority()).isEqualTo(TicketPriority.EMERGENCY);
    assertThat(updated.version()).isEqualTo(3);
    mvc.perform(action(board, path, "ready", ticket, "true"))
        .andExpect(redirectedUrl("/r/actions/"));
    final TicketDbo ready = tickets.find(ticket.id()).orElseThrow();
    assertThat(ready.ready()).isTrue();
    mvc.perform(action(board, path, "ready", ready, "false").param("from", "detail"))
        .andExpect(redirectedUrl(path));
    assertThat(tickets.find(ticket.id()).orElseThrow().ready()).isFalse();

    final MvcResult conflict = mvc.perform(action(board, path, "priority", ticket, "HIGH"))
        .andExpect(redirectedUrl("/r/actions/"))
        .andReturn();
    mvc.perform(get("/r/actions/").flashAttrs(conflict.getFlashMap()))
        .andExpect(content().string(containsString("The ticket changed before your update")));
    assertThat(tickets.find(ticket.id()).orElseThrow().priority())
        .isEqualTo(TicketPriority.EMERGENCY);

    final TicketDbo before = tickets.find(ticket.id()).orElseThrow();
    final TicketDbo running = tickets.saveTicket(before.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final MvcResult unavailable = mvc.perform(action(board, path, "ready", before, "true"))
        .andReturn();
    assertThat(unavailable.getFlashMap().get("ticketActionError")).isNotNull();
    assertThat(tickets.find(ticket.id())).contains(running);
  }

  @Test
  void editsTodoThroughTheSharedFormAndProtectsTicketsOutsideTodo(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("editor", "Editor", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("editor").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo original = store.tickets().createTicket(new TicketDraft("Original", "Original",
        TicketPriority.LOW, false, engine, engine));
    final TicketId id = original.id();
    final TicketTestableGoalDbo goal = store.goals().add(id, 0, "System", "Original goal");
    store.categories().add(id, "Old category", "System");
    final TicketAttachmentDbo keep = store.attachments().add(id, "System", "keep.txt", "text/plain",
        new ByteArrayInputStream(new byte[]{1}));
    store.attachments().add(id, "System", "remove.txt", "text/plain",
        new ByteArrayInputStream(new byte[]{2}));
    final String path = "/r/editor/tickets/" + id.value();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Save changes")))
        .andExpect(content().string(containsString("canai/" + id.value() + "_")))
        .andExpect(content().string(containsString("Original goal"))).andReturn();
    final MockHttpServletRequestBuilder save = multipart(path + "/edit")
        .file(new MockMultipartFile("attachments", "new.txt", null, new byte[]{3}));
    mvc.perform(edit(save, page, original.version())
            .param("branchSuffix", "editor_2")
            .param("retainedAttachments", keep.id().toString())
            .param("goals", "Updated goal", "New goal").param("goalIds", goal.id().toString(), ""))
        .andExpect(redirectedUrl(path));

    final TicketDbo updated = store.tickets().find(id).orElseThrow();
    assertThat(updated.title()).isEqualTo("Edited title");
    assertThat(updated.branchName()).isEqualTo("canai/" + id.value() + "_editor_2");
    assertThat(updated.version()).isEqualTo(original.version() + 1);
    assertThat(store.categories().list(id)).isEmpty();
    assertThat(store.goals().list(id, false)).extracting(TicketTestableGoalDbo::text)
        .containsExactly("Updated goal", "New goal");
    assertThat(store.goals().list(id, false).getFirst().id()).isEqualTo(goal.id());
    assertThat(store.attachments().list(id)).extracting(TicketAttachmentDbo::storedFilename)
        .containsExactlyInAnyOrder("keep.txt", "new.txt");
    assertThat(store.attachments().find(id, keep.id())).contains(keep);

    final MvcResult current = mvc.perform(get(path)).andReturn();
    store.goals().edit(id, goal.id(), 0, "Changed independently");
    final MvcResult stale = mvc.perform(edit(post(path + "/edit"), current, updated.version()))
        .andReturn();
    assertThat(stale.getFlashMap().get("ticketActionError")).isNotNull();
    assertThat(store.goals().find(id, goal.id()).orElseThrow().text())
        .isEqualTo("Changed independently");

    final TicketDbo running = store.tickets().saveTicket(updated.toBuilder()
        .status(TicketStatus.RUNNING).build());
    final MvcResult protectedPage = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Read-only")))
        .andExpect(content().string(containsString("value=\"" + updated.branchName() + "\"")))
        .andExpect(content().string(containsString("ticket-editor-fields\" disabled")))
        .andExpect(content().string(not(containsString("Save changes")))).andReturn();
    final MvcResult blocked = mvc.perform(edit(post(path + "/edit"), protectedPage,
        running.version())).andReturn();
    assertThat(blocked.getFlashMap().get("ticketActionError")).isNotNull();
    assertThat(store.tickets().find(id)).contains(running);
  }

  @Test
  void preservesAnExistingLongBranchNameUntilItIsCleared(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("branches", "Branches", true);
    final TicketService tickets = services(boards, all, "branches");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = tickets.createTicket(new TicketDraft("Branch editing", "",
        TicketPriority.LOW, false, engine, engine, "initial"));
    final String suffix = "x".repeat(51);
    final TicketDbo original = initial.toBuilder()
        .branchName("canai/" + initial.id() + "_" + suffix).build();
    final Path metadata = runtime.resolve("boards/branches/checkout/.canai/tickets")
        .resolve(original.id().value()).resolve("ticket.yml");
    Files.write(metadata, TicketYaml.bytes(original.metadata()));
    final String path = "/r/branches/tickets/" + original.id();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"" + suffix + "\""))).andReturn();
    mvc.perform(edit(post(path + "/edit"), page, original.version())
            .param("branchSuffix", "canai/CA-260519-ABC234_forged"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("id=\"ticket-branch-error\"")));
    mvc.perform(edit(post(path + "/edit"), page, original.version())
            .param("branchSuffix", "y".repeat(51)))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Use up to 50 lowercase letters")));
    assertThat(tickets.find(original.id())).contains(original);
    mvc.perform(edit(post(path + "/edit"), page, original.version()).param("branchSuffix", suffix))
        .andExpect(redirectedUrl(path));
    final TicketDbo edited = tickets.find(original.id()).orElseThrow();
    assertThat(edited.title()).isEqualTo("Edited title");
    assertThat(edited.branchName()).isEqualTo(original.branchName());
    final MvcResult updatedPage = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    mvc.perform(edit(post(path + "/edit"), updatedPage, edited.version()).param("branchSuffix", ""))
        .andExpect(redirectedUrl(path));
    assertThat(tickets.find(original.id()).orElseThrow().branchName()).isEmpty();
  }

  @Test
  void separatesRunningAndWaitingTicketsAndSavesAnAnswer(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("waiting", "Waiting", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("waiting").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = store.tickets().createTicket(new TicketDraft("Update checkout", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    mvc.perform(get("/r/waiting/")).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern("(?s).*class=\"board-running\"[^>]*>"
            + ".*Update checkout.*</section>\\s*<div class=\"lanes\">.*")));

    final TicketInputDbo request = store.input().request(running.id(), running.version(),
        "Which regions should be supported?");
    mvc.perform(get("/r/waiting/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("No tickets running")))
        .andExpect(content().string(containsString("Which regions should be supported?")));
    final String ticketPath = "/r/waiting/tickets/" + running.id();
    final MvcResult page = mvc.perform(get(ticketPath)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Save answer"))).andReturn();
    mvc.perform(withToken(post(ticketPath + "/input/" + request.id()), page)
            .param("version", Long.toString(running.version())).param("answer", "Europe only."))
        .andExpect(redirectedUrl(ticketPath + "#ticket-input"));
    mvc.perform(get("/r/waiting/"))
        .andExpect(content().string(containsString("Answer saved · Queued")));
    final MvcResult duplicate = mvc.perform(
        withToken(post(ticketPath + "/input/" + request.id()), page)
            .param("version", Long.toString(running.version())).param("answer", "Another answer."))
        .andReturn();
    assertThat(duplicate.getFlashMap().get("ticketActionError")).isNotNull();
    final TicketInputDbo resumed = store.input()
        .resume(running.id(), running.version(), request.id());
    assertThat(store.inputQuestions().list(running.id(), resumed.id()).getFirst().answer())
        .contains("Europe only.");
    assertThat(store.input().current(running.id())).isEmpty();
    assertThat(store.tickets().find(running.id())).contains(running);
  }

  @Test
  void submitsInterviewAnswersByQuestionId(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("interview", "Interview", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("interview").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = store.tickets().createTicket(new TicketDraft("Export", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING).build());
    final TicketInputDbo round = store.input().request(running.id(), running.version(),
        List.of("Which format?", "Who receives the export?"));
    final List<TicketInputQuestionDbo> questions = store.inputQuestions().list(running.id(),
        round.id());
    final String first = "answer." + questions.getFirst().id();
    final String second = "answer." + questions.getLast().id();
    final String ticket = "/r/interview/tickets/" + running.id();
    final String action = ticket + "/input/" + round.id();
    final String version = Long.toString(running.version());
    mvc.perform(get("/r/interview/")).andExpect(content().string(containsString("2 questions")));
    final MvcResult form = mvc.perform(get(ticket)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Which format?")))
        .andExpect(content().string(containsString("Who receives the export?")))
        .andExpect(content().string(containsString("name=\"" + first + "\"")))
        .andExpect(content().string(containsString("name=\"" + second + "\"")))
        .andExpect(content().string(containsString("Submit answers"))).andReturn();
    final MvcResult invalid = mvc.perform(withToken(post(action), form).param("version", version)
        .param(first, "CSV", "PDF").param(second, "Everyone")).andReturn();
    assertThat(invalid.getFlashMap().get("ticketActionError")).isNotNull();
    mvc.perform(withToken(post(action), form).param("version", version)
            .param(second, "Finance, Operations").param(first, "CSV"))
        .andExpect(redirectedUrl(ticket + "#ticket-input"));
    mvc.perform(get(ticket)).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern("(?s).*Which format\\?.*CSV.*"
            + "Who receives the export\\?.*Finance, Operations.*")))
        .andExpect(content().string(not(containsString("Submit answers"))));
    mvc.perform(get("/r/interview/"))
        .andExpect(content().string(containsString("Answers saved · Queued")));
  }

  @Test
  void rejectsUnknownEnginesAndCategories(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("unknown", "Unknown", true);
    final MvcResult page = mvc.perform(get("/r/unknown/tickets/new")).andReturn();
    mvc.perform(submit(page, "unknown").param("title", "Keep the draft")
            .param("priority", "HIGH").param("categoryIds", "Other board category")
            .param("designEngine.harness", "unknown")
            .param("implementationEngine.effort", "unknown"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Keep the draft")))
        .andExpect(content().string(containsString("designEngine-harness-error")))
        .andExpect(content().string(containsString("implementationEngine-effort-error")))
        .andExpect(content().string(containsString("Choose categories from this board")));
    assertThat(services(boards, all, "unknown").listActive()).isEmpty();
  }

  @Test
  void preservesTheDraftWhenInputIsInvalid(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("validation", "Validation", true);
    final MvcResult page = mvc.perform(get("/r/validation/tickets/new")).andReturn();
    mvc.perform(withToken(multipart("/r/validation/tickets")
            .file(new MockMultipartFile("attachments", "retry.txt", null, new byte[]{1})), page)
            .param("title", "Two\nlines").param("priority", "INVALID").param("ready", "true")
            .param("branchSuffix", "x".repeat(51))
            .param("goals", "Keep the goal, including this comma.")
            .param("description", "\n**Draft** <literal>\n"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("id=\"ticket-title-error\"")))
        .andExpect(content().string(containsString("id=\"ticket-priority-error\"")))
        .andExpect(content().string(containsString("id=\"ticket-branch-error\"")))
        .andExpect(content().string(containsString("\n\n**Draft** &lt;literal&gt;")))
        .andExpect(content().string(containsString("name=\"ready\" value=\"true\" checked")))
        .andExpect(content().string(containsString("Keep the goal, including this comma.")))
        .andExpect(content().string(containsString("Select your attachments again")));
    assertThat(services(boards, all, "validation").listActive()).isEmpty();
  }

  @Test
  void startsAFreshFormWhenRegisteringAnother(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("repeat", "Repeat", true);
    final MvcResult page = mvc.perform(get("/r/repeat/tickets/new")).andReturn();
    final MvcResult saved = mvc.perform(submit(page, "repeat").param("title", "Save as To do")
            .param("priority", "LOW").param("registerAnother", "true"))
        .andExpect(redirectedUrl("/r/repeat/tickets/new"))
        .andReturn();
    assertThat(services(boards, all, "repeat").listActive()).singleElement()
        .satisfies(ticket -> assertThat(ticket.ready()).isFalse());
    mvc.perform(get("/r/repeat/tickets/new").flashAttrs(saved.getFlashMap()))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("registered.")))
        .andExpect(content().string(matchesPattern("(?s).*id=\"ticket-title\"[^>]*value=\"\".*")))
        .andExpect(content().string(matchesPattern(DEFAULT_PRIORITY)));
  }

  @Test
  void requiresAFormTokenAndAnExistingBoard(@Autowired MockMvc mvc) throws Exception {
    registerBoard("protected", "Protected", true);
    final MvcResult page = mvc.perform(get("/r/protected/tickets/new")).andReturn();
    mvc.perform(post("/r/protected/tickets")
            .param("title", "Without token").param("priority", "LOW"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/r/protected/tickets/categories").param("name", "Private"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/r/missing/tickets/new")).andExpect(status().isNotFound());
    mvc.perform(submit(page, "missing").param("title", "Wrong board").param("priority", "LOW"))
        .andExpect(status().isNotFound());
  }

  @Test
  void preservesTheDraftWhenStorageIsUnavailable(@Autowired MockMvc mvc) throws Exception {
    registerBoard("offline", "Offline", false);
    final MvcResult page = mvc.perform(get("/r/offline/tickets/new")).andReturn();
    mvc.perform(submit(page, "offline").param("title", "Keep this title").param("priority", "HIGH")
            .param("designEngine.harness", "codex").param("implementationEngine.harness", "codex")
            .param("description", "Keep this description."))
        .andExpect(status().isInternalServerError())
        .andExpect(content().string(containsString("Could not register the ticket.")))
        .andExpect(content().string(containsString("Keep this title")))
        .andExpect(content().string(containsString("Keep this description.")));
  }

  private static TicketService services(BoardBaseService boards, BoardTicketManager all, String id)
      throws IOException {
    return all.forBoard(boards.find(id).orElseThrow()).tickets();
  }

  private static MockHttpServletRequestBuilder submit(MvcResult page, String board) {
    return withToken(post("/r/{id}/tickets", board), page);
  }

  private static MockHttpServletRequestBuilder category(MvcResult page, String board) {
    return withToken(post("/r/{id}/tickets/categories", board), page);
  }

  private static MockHttpServletRequestBuilder action(MvcResult page, String path, String action,
      TicketDbo shown, String value) {
    return withToken(post(path + "/actions/" + action), page)
        .param("version", Long.toString(shown.version())).param("status", shown.status().name())
        .param("responseVersion", Integer.toString(shown.responseVersion()))
        .param("priority", shown.priority().name()).param("ready", Boolean.toString(shown.ready()))
        .param("value", value);
  }

  private static MockHttpServletRequestBuilder edit(MockHttpServletRequestBuilder request,
      MvcResult page, long version) {
    final String revision = (String) page.getModelAndView().getModel().get("childrenRevision");
    return withToken(request, page)
        .param("version", Long.toString(version)).param("childrenRevision", revision)
        .param("title", "Edited title").param("description", "Edited text").param("priority", "HIGH");
  }

  private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request,
      MvcResult page) {
    final String token = (String) page.getModelAndView().getModel().get("ticketToken");
    return request.session((MockHttpSession) page.getRequest().getSession(false))
        .param("ticketToken", token);
  }

  private static void registerBoard(String id, String name, boolean checkout) throws IOException {
    final Path board = Files.createDirectories(runtime.resolve("boards").resolve(id));
    Files.writeString(board.resolve("settings.yml"), """
        id: %s
        name: %s
        gitPath: https://example.com/%s.git
        """.formatted(id, name, id));
    if (checkout) {
      Files.createDirectory(board.resolve("checkout"));
    }
  }
}
