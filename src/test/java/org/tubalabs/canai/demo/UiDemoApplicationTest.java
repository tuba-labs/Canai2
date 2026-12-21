package org.tubalabs.canai.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.tubalabs.canai.CanaiApplication;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Round;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Tag("automated-integration")
@SpringBootTest(classes = {CanaiApplication.class, UiDemoConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class UiDemoApplicationTest {
  @TempDir
  static Path runtime;

  @DynamicPropertySource
  static void useDemoRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @Test
  void dashboardIsBoardScopedAndLoadedOnDemand(@Autowired UsageHistory history,
      @Autowired MockMvc mvc) throws Exception {
    mvc.perform(get("/r/ui-demo/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("/r/ui-demo/dashboard")));
    mvc.perform(get("/r/ui-demo/dashboard")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Back to UI Demo")))
        .andExpect(content().string(containsString("/metrics")))
        .andExpect(content().string(not(containsString("/restart.js"))))
        .andExpect(content().string(containsString("dashboard.js")));
    mvc.perform(get("/r/ui-demo/dashboard/snapshot")).andExpect(status().isOk())
        .andExpect(jsonPath("$.totals.tickets").isNumber())
        .andExpect(jsonPath("$.totals.queue").value(greaterThan(0)));
    history.independent("ui-demo", "get_ticket", Instant.now(), false);
    mvc.perform(get("/r/ui-demo/dashboard/snapshot").param("range", "15m")
        .param("Work type", "Independent MCP"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.internal.get_ticket").value(1))
        .andExpect(jsonPath("$.totals.attempts").value(0))
        .andExpect(jsonPath("$.toolFailures").value(1));
    mvc.perform(get("/r/ui-demo-setup/dashboard/snapshot"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.internal").isEmpty());
    mvc.perform(get("/r/ui-demo/dashboard/snapshot").param("range", "custom")
        .param("from", "100").param("to", "90")).andExpect(status().isBadRequest());
    mvc.perform(get("/r/absent/dashboard/snapshot")).andExpect(status().isNotFound());
  }

  @Test
  void showsBranchSetupAndRemoteFailuresAndAllowsCheckingTheSavedBranches(
      @Autowired BoardBaseService boards, @Autowired BoardSettingsManager settings,
      @Autowired MockMvc mvc) throws Exception {
    mvc.perform(get("/r/ui-demo-setup/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Choose a testing branch")))
        .andExpect(content().string(containsString("Choose a deployment branch")));
    mvc.perform(get("/r/ui-demo-access-denied/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("repository access")));
    mvc.perform(get("/r/ui-demo/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Ticket starts paused")))
        .andExpect(content().string(containsString("preview")))
        .andExpect(content().string(containsString("/r/ui-demo/problems#branches")));
    final String path = "/r/ui-demo/problems";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("was not found on the remote"))).andReturn();
    mvc.perform(post(path + "/check-branches")).andExpect(status().isForbidden());
    settings.saveBoardSettings(boards.find("ui-demo").orElseThrow(), BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).deploymentBranch(Optional.of("deploy")).build());
    final String token = (String) page.getModelAndView().getModel().get("settingsToken");
    final MvcResult checked = mvc.perform(post(path + "/check-branches")
            .session((MockHttpSession) page.getRequest().getSession())
            .param("settingsToken", token))
        .andExpect(redirectedUrl(path)).andReturn();
    mvc.perform(get(path).flashAttrs(checked.getFlashMap()))
        .andExpect(content().string(containsString("Both branches are readable")));
    mvc.perform(get("/r/ui-demo/"))
        .andExpect(content().string(not(containsString("Ticket starts paused"))));
  }

  @Test
  void exposesOnlyAcceptedEntryTextToLaterImplementations(@Autowired BoardBaseService boards,
      @Autowired BoardTicketManager tickets, @Autowired BoardPromptManager prompts)
      throws IOException {
    final BoardBaseDbo board = boards.find("ui-demo").orElseThrow();
    final TicketMetadata next = tickets.forBoard(board).tickets().listActive().stream()
        .filter(item -> item.title().equals("To do · Draft")).findFirst().orElseThrow();
    final String prompt = prompts.forBoard(board)
        .render(PromptType.IMPLEMENTATION, new PromptInput.Saved(next.id())).text();
    assertThat(prompt).contains("Shift changes often reuse the same workstation.")
        .doesNotContain("Clear personal filters when signing out", "Apply each filter to every",
            "operators can compare queues", "Keep focus on Clear");
  }

  @Test
  void showsSampleTimingsOnTheManualTestAndFailedRun(@Autowired BoardBaseService boards,
      @Autowired BoardTicketManager tickets, @Autowired MockMvc mvc) throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(boards.find("ui-demo").orElseThrow());
    final List<TicketMetadata> active = store.tickets().listActive();
    final String path = "/r/ui-demo/tickets/";
    final TicketMetadata sample = active.stream()
        .filter(item -> item.title().equals("Manual test · Awaiting results")).findFirst()
        .orElseThrow();
    mvc.perform(get(path + sample.id())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Product knowledge reviewed 2/4")))
        .andExpect(content().string(containsString("Saved board filters")))
        .andExpect(content().string(containsString("Keep focus on Clear")))
        .andExpect(content().string(containsString("3m 0s")))
        .andExpect(content().string(containsString("Execution details")))
        .andExpect(content().string(not(containsString("Breakdown by run (2)"))));
    final TicketMetadata failed = active.stream()
        .filter(item -> item.title().equals("Implementation · Execution error")).findFirst()
        .orElseThrow();
    mvc.perform(get(path + failed.id())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Implementation · Failed")))
        .andExpect(content().string(containsString("N/A")));
  }

  @Test
  void startsWithAnAnsweredInterviewAndItsPendingFollowUp(@Autowired BoardBaseService boards,
      @Autowired BoardTicketManager tickets) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(boards.list().getFirst());
    final TicketMetadata ticket = store.tickets().listActive().stream()
        .filter(item -> item.title().equals("Interview · Follow-up question"))
        .findFirst().orElseThrow();
    final List<Round> rounds = store.input().transcript(ticket.id());
    assertThat(rounds).extracting(round -> round.header().state())
        .containsExactly(State.RESUMED, State.AWAITING_ANSWERS);
    assertThat(rounds.getFirst().questions().getFirst().answer())
        .contains("Save the priority and category filters.");
    assertThat(store.input().current(ticket.id())).contains(rounds.getLast().header());
  }
}
