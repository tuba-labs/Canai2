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
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.metrics.MachineUsage;
import org.tubalabs.canai.app.metrics.MetricSample;
import org.tubalabs.canai.app.metrics.history.ResourceHistory;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Round;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Tag("automated-integration")
@SpringBootTest(classes = {CanaiApplication.class, UiDemoConfiguration.class, InMemoryBoards.class},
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
  void boardOffersManualDeploymentWithTheScheduleOff(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardHookSettings hooks) throws Exception {
    final BoardBaseDbo board = boards.find("ui-demo").orElseThrow();
    final BoardHookSettingsDbo saved = hooks.load(board);
    final String path = "/r/ui-demo/";
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("settings/hooks#deploymentCommand"))))
        .andExpect(content().string(not(containsString("id=\"deploy-now\""))));
    try {
      final BoardHookSettingsDbo configured = saved.toBuilder().deployment(saved.deployment()
          .toBuilder().command("sh deploy.sh").build()).build();
      hooks.save(board, configured);
      final MockHttpSession session = new MockHttpSession();
      final MvcResult shown = mvc.perform(get(path).session(session)).andExpect(status().isOk())
          .andExpect(content().string(containsString("id=\"deploy-now\"")))
          .andExpect(content().string(containsString("aria-label=\"Deploy now\"")))
          .andExpect(content().string(containsString("data-url=\"/r/ui-demo/deploy\"")))
          .andReturn();
      mvc.perform(post(path + "deploy")).andExpect(status().isForbidden());
      hooks.save(board, configured.toBuilder().hideDeployNow(true).build());
      final Object revision = shown.getModelAndView().getModel().get("boardRevision");
      mvc.perform(get(path).session(session).header("X-Canai-Board-Revision", revision))
          .andExpect(status().isOk())
          .andExpect(content().string(not(containsString("id=\"deploy-now\""))))
          .andExpect(content().string(not(containsString("Set up deployment"))));
    } finally {
      hooks.save(board, saved);
    }
  }

  @Test
  void machineHistoryUsesOnlyThePeriodAcrossBoards(@Autowired ResourceHistory history,
      @Autowired MockMvc mvc) throws Exception {
    final long minute = System.currentTimeMillis() / 60_000 * 60_000 - 3_600_000;
    final MachineUsage machine = new MachineUsage(Optional.of(10), Optional.of(4.0),
        Optional.of(20.0), Optional.of(8.0));
    history.record(new MetricSample(minute, machine, 3,
        new Occupancy(1, Optional.of(2), 2)));
    for (final String path : List.of("/r/ui-demo/dashboard", "/r/ui-demo-setup/dashboard",
        "/metrics")) {
      mvc.perform(get(path + "/snapshot").param("range", "custom")
          .param("from", Long.toString(minute)).param("to", Long.toString(minute + 60_000))
          .param("Harness", "absent"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.resources.resolutionMs").value(60_000))
          .andExpect(jsonPath("$.resources.totals.cpuPercent.average").value(40))
          .andExpect(jsonPath("$.resources.totals.cpuPercent.count").value(1))
          .andExpect(jsonPath("$.resources.points[0].readings.waiting.peak").value(2));
    }
    mvc.perform(get("/r/ui-demo/dashboard/snapshot").param("range", "1y"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.resources.resolutionMs").value(3_600_000))
        .andExpect(jsonPath("$.resources.totals.running.peak").value(greaterThan(0.0)));
  }

  @Test
  void dashboardUsesOnlyFinalDecisionsInTheSelectedBoardAndPeriod(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets) throws Exception {
    final BoardBaseDbo board = boards.find("ui-demo").orElseThrow();
    final String url = "/r/ui-demo/dashboard/snapshot";
    final Instant reply = DashboardInterviews.investigation(
        boards.sourceCheckoutDirectory(board));
    mvc.perform(get(url).param("range", "15m"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.recommendations.total.agreed").value(3))
        .andExpect(jsonPath("$.recommendations.total.disagreed").value(0));
    final Instant resumed = DashboardInterviews.needsInput(tickets.forBoard(board));
    for (int read = 0; read < 2; read++) {
      mvc.perform(get(url).param("Harness", "absent"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.groups").isEmpty())
          .andExpect(jsonPath("$.recommendations.investigation.agreed").value(3))
          .andExpect(jsonPath("$.recommendations.needsInput.disagreed").value(1))
          .andExpect(jsonPath("$.recommendations.total.agreed").value(3))
          .andExpect(jsonPath("$.recommendations.total.disagreed").value(1))
          .andExpect(jsonPath("$.recommendations.total.skipped").value(2))
          .andExpect(jsonPath("$.recommendations.total.alternatives").value(1));
    }
    mvc.perform(get(url).param("range", "custom").param("from", "" + reply.toEpochMilli())
        .param("to", "" + resumed.toEpochMilli()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.recommendations.total.agreed").value(3))
        .andExpect(jsonPath("$.recommendations.total.disagreed").value(0));
    mvc.perform(get(url).param("range", "custom").param("from", "" + resumed.toEpochMilli())
        .param("to", "" + (resumed.toEpochMilli() + 1)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.recommendations.total.agreed").value(0))
        .andExpect(jsonPath("$.recommendations.total.disagreed").value(1));
    mvc.perform(get("/r/ui-demo-setup/dashboard/snapshot")).andExpect(status().isOk())
        .andExpect(jsonPath("$.recommendations.total.agreed").value(0))
        .andExpect(jsonPath("$.recommendations.total.disagreed").value(0));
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
        .andExpect(content().string(containsString("aria-label=\"Dreaming runs\"")))
        .andExpect(content().string(containsString("AI recommendations")))
        .andExpect(content().string(containsString("aria-labelledby=\"group-label\"")))
        .andExpect(content().string(containsString("aria-labelledby=\"hour-label\"")))
        .andExpect(content().string(containsString("for=\"from\">From (UTC)")))
        .andExpect(content().string(containsString("for=\"to\">Until (UTC)")))
        .andExpect(content().string(containsString("Slowest tests")))
        .andExpect(content().string(containsString("dashboard.js")));
    mvc.perform(get("/r/ui-demo/dashboard/snapshot")).andExpect(status().isOk())
        .andExpect(jsonPath("$.dreaming").isEmpty())
        .andExpect(jsonPath("$.slowestTests").isEmpty())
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
        .andExpect(content().string(not(containsString("Choose a deployment branch"))));
    mvc.perform(get("/r/ui-demo-access-denied/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("repository access")));
    final String board = mvc.perform(get("/r/ui-demo/")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(board).containsSubsequence("Ticket starts paused", "preview",
        "/r/ui-demo/problems#branches", "board-toolbar");
    final String path = "/r/ui-demo/problems";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("was not found on the remote"))).andReturn();
    mvc.perform(post(path + "/check-branches")).andExpect(status().isForbidden());
    settings.saveBoardSettings(boards.find("ui-demo").orElseThrow(), BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).build());
    final String token = (String) page.getModelAndView().getModel().get("settingsToken");
    final MvcResult checked = mvc.perform(post(path + "/check-branches")
            .session((MockHttpSession) page.getRequest().getSession())
            .param("settingsToken", token))
        .andExpect(redirectedUrl(path)).andReturn();
    mvc.perform(get(path).flashAttrs(checked.getFlashMap()))
        .andExpect(content().string(containsString("The testing branch is readable")));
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
    final TicketMetadata review = active.stream()
        .filter(item -> item.title().equals("Review filter rules")).findFirst().orElseThrow();
    mvc.perform(get(path + review.id())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Accept and archive")))
        .andExpect(content().string(containsString("/review/accept")))
        .andExpect(content().string(not(containsString("Revert changes"))));
    final TicketMetadata sample = active.stream()
        .filter(item -> item.title().equals("Ready for RC · Awaiting results")).findFirst()
        .orElseThrow();
    mvc.perform(get(path + sample.id())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Knowledge reviewed 2/4")))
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
    final TicketGitRepoStorage store = tickets.forBoard(boards.find("ui-demo").orElseThrow());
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
