package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.CertificateExpiredException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckout;

@Tag("automated-integration")
@SpringBootTest(properties = "canai.engine.enabled=false")
@AutoConfigureMockMvc
class RemoteYoloTest {
  private static final String DENIED = "X-Canai-Forbidden";
  private static final String CERTIFICATE = "jakarta.servlet.request.X509Certificate";
  private final MockHttpSession session = new MockHttpSession();
  private final String token = FormToken.forSession(session);
  private final X509Certificate client = mock(X509Certificate.class);
  private final String id = UUID.randomUUID().toString();
  private final String base = "/r/" + id;
  private final String tickets = base + "/tickets";
  private TicketGitRepoStorage store;
  private BoardBaseDbo board;
  private Path grant;

  @TempDir
  static Path runtime;

  @MockitoBean
  GitCheckout git;

  @MockitoBean
  StartupChecks startup;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @BeforeEach
  void prepare(@Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path registration = runtime.resolve("boards").resolve(id);
    Files.createDirectories(registration.resolve("checkout"));
    Files.createDirectory(registration.resolve("board"));
    Files.writeString(registration.resolve("settings.yml"),
        "id: " + id + "\nname: Studio\ngitPath: fixture\n");
    board = boards.find(id).orElseThrow();
    store = all.forBoard(board);
    when(client.getEncoded()).thenReturn(new byte[]{1, 2, 3});
    final byte[] hash = MessageDigest.getInstance("SHA-256").digest(client.getEncoded());
    grant = registration.resolve("yolo-operator-" + HexFormat.of().formatHex(hash) + ".yml");
    Files.writeString(grant, "repository: fixture\n");
  }

  @Test
  void settingsRequireBothSessionAndBoardGrant(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    mvc.perform(save(token).header("X-Forwarded-User", "operator").principal(() -> "operator")
        .header(CERTIFICATE, "client")).andExpect(status().isForbidden())
        .andExpect(header().string(DENIED, containsString("YOLO access denied")));
    mvc.perform(save(token).requestAttr(CERTIFICATE, new X509Certificate[]{client}))
        .andExpect(status().isForbidden());
    mvc.perform(save("expired").with(operator())).andExpect(status().isForbidden())
        .andExpect(header().doesNotExist(DENIED));
    mvc.perform(save(token).header("Origin", "https://another.test").with(operator()))
        .andExpect(status().isForbidden());
    assertThat(settings.yolo(board).enabled()).isFalse();
    mvc.perform(save(token).with(operator())).andExpect(status().is3xxRedirection());
    assertThat(settings.yolo(board).enabled()).isTrue();
    assertThat(settings.yolo(board).planningRequired()).isFalse();
    mvc.perform(prompt("/settings/prompts").with(operator())).andExpect(status().isForbidden());
    mvc.perform(prompt(base + "/settings/prompts")).andExpect(status().isForbidden());
    Files.writeString(grant, "repository: different\n");
    mvc.perform(save(token).with(operator())).andExpect(status().isForbidden());
    mvc.perform(post(base + "/settings").session(session).param("settingsToken", token)
        .param("section", "DEFAULTS")).andExpect(status().is3xxRedirection());
    assertThat(settings.yolo(board).enabled()).isTrue();
    assertThat(store.checkout().resolve("yolo-settings.yml")).doesNotExist();
  }

  @Test
  void onlyCurrentListedLeafCertificatesGrantAccess(@Autowired MockMvc mvc) throws Exception {
    final X509Certificate other = mock(X509Certificate.class);
    when(other.getEncoded()).thenReturn(new byte[]{4, 5, 6});
    mvc.perform(save(token).secure(true)
        .requestAttr(CERTIFICATE, new X509Certificate[]{other, client}))
        .andExpect(status().isForbidden());
    doThrow(new CertificateExpiredException()).when(client).checkValidity();
    mvc.perform(save(token).with(operator())).andExpect(status().isForbidden());
  }

  @Test
  void directExecutionRequiresExplicitRemoteReady(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired BoardMcpAccess mcp) throws Exception {
    settings.saveYolo(board, true, false);
    mvc.perform(register()).andExpect(status().isForbidden());
    mvc.perform(ticketPost(tickets).param("ticketType", "YOLO").with(operator()))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Warning — unrestricted server access")));
    final TicketId key = register(mvc);
    final String detail = tickets + "/" + key;
    mvc.perform(get(detail)).andExpect(status().isForbidden());
    final MvcResult editor = mvc.perform(get(detail).with(operator())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Ready · authorize unrestricted execution")))
        .andReturn();
    final String revision = (String) editor.getModelAndView().getModel().get("childrenRevision");
    mvc.perform(ticketPost(detail + "/edit").param("version", "1")
        .param("childrenRevision", revision)).andExpect(status().isForbidden());
    mvc.perform(ticketPost(tickets + "/todo-actions").param("selected", key + ":1")
        .param("action", "DELETE")).andExpect(status().isForbidden());
    mvc.perform(ticketPost(detail + "/edit").param("ticketType", "YOLO")
        .param("version", "1").param("childrenRevision", revision).param("title", "Edited")
        .param("ready", "true").param("priority", "HIGH").with(operator()))
        .andExpect(status().is3xxRedirection());
    assertThat(store.metadata(key).title()).isEqualTo("Edited");
    assertThat(store.metadata(key).ready()).isFalse();
    mvc.perform(ready(key, false)).andExpect(status().isForbidden());
    mvc.perform(post(detail + "/yolo/ready").param("ticketToken", "expired")
        .param("version", "2").param("planning", "false").with(operator()))
        .andExpect(status().isForbidden()).andExpect(header().doesNotExist(DENIED));
    assertThat(store.metadata(key).status()).isEqualTo(TicketStatus.TODO);
    mvc.perform(ready(key, false).with(operator())).andExpect(status().is3xxRedirection());
    assertThat(store.metadata(key).ticketSubState()).contains(TicketStatus.RUNNING.substate()
        .YOLO_EXECUTE);
    mvc.perform(ticketPost(detail + "/maintenance/review").param("version", "2")
        .param("decision", "APPROVE").param("round", UUID.randomUUID().toString())
        .param("digest", "plan").with(operator())).andExpect(status().isForbidden())
        .andExpect(header().string(DENIED, containsString("local machine")));
    mvc.perform(post("/mcp/boards/" + id).with(operator())
        .header("Authorization", "Bearer " + mcp.issue(id))).andExpect(status().isUnauthorized());
  }

  @Test
  void remoteReviewCanReviseRejectAndApprove(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    settings.saveYolo(board, true, true);
    final TicketId key = register(mvc);
    mvc.perform(ready(key, true).with(operator())).andExpect(status().is3xxRedirection());
    final MockHttpServletRequestBuilder changes = review(key, "REQUEST_CHANGES");
    mvc.perform(changes.param("feedback", "Check both rows").with(operator()))
        .andExpect(flash().attributeExists("ticketFeedbackSaved"));
    mvc.perform(review(key, "REJECT").with(operator())).andExpect(status().is3xxRedirection());
    assertThat(store.metadata(key).status()).isEqualTo(TicketStatus.TODO);
    mvc.perform(ready(key, true).with(operator())).andExpect(status().is3xxRedirection());
    final MockHttpServletRequestBuilder approve = review(key, "APPROVE");
    mvc.perform(approve).andExpect(status().isForbidden());
    assertThat(store.metadata(key).ticketSubState()).contains(TicketStatus.RUNNING.substate()
        .YOLO_PLAN);
    assertThat(store.input().current(key)).isPresent();
    mvc.perform(approve.with(operator())).andExpect(status().is3xxRedirection());
    assertThat(store.metadata(key).ticketSubState()).contains(TicketStatus.RUNNING.substate()
        .YOLO_EXECUTE);
    assertThat(store.input().current(key)).isEmpty();
    mvc.perform(approve).andExpect(flash().attributeExists("ticketActionError"));
    assertThat(store.prompts().history(key)).hasSize(3);
  }

  @Test
  void acceptingFromTestArchivesPrivateRecordsLocally(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    settings.saveYolo(board, true, false);
    final TicketId parent = register(mvc);
    final TicketId key = register(mvc, parent.value());
    mvc.perform(ready(key, false).with(operator())).andExpect(status().is3xxRedirection());
    final TicketDbo running = store.tickets().find(key).orElseThrow();
    store.prompts().create(key, PromptType.YOLO_EXECUTE, running.suggestedImplementationEngine(),
        "Run", Optional.empty());
    final Path workspace = store.yoloWorkspace(key);
    final Path output = Files.writeString(runtime.resolve("output.csv"), "A,B");
    final Path attachment = store.checkout().resolve(
        store.attachments().repositoryPaths(key).getFirst()).normalize();
    assertThat(attachment).exists();
    assertThat(attachment.startsWith(store.checkout())).isFalse();
    final TicketDbo test = store.tickets().saveTicket(running.toBuilder().ready(false)
        .status(TicketStatus.TEST).ticketSubState(Optional.empty()).build());
    final String detail = tickets + "/" + key;
    final UUID goal = store.goals().list(key, false).getFirst().id();
    mvc.perform(ticketPost(tickets + "/approve-all").param("selected", key + ":1"))
        .andExpect(status().isForbidden());
    mvc.perform(ticketPost(detail + "/goals/" + goal + "/verdict").param("result", "PASSED")
        .param("responseVersion", "1").with(operator())).andExpect(status().is3xxRedirection());
    final MockHttpServletRequestBuilder accept = ticketPost(detail + "/yolo/accept")
        .param("version", Long.toString(test.version())).param("responseVersion", "1");
    mvc.perform(accept).andExpect(status().isForbidden());
    assertThat(store.prompts().history(key)).hasSize(1);
    mvc.perform(accept.with(operator())).andExpect(status().is3xxRedirection());
    assertThat(store.tickets().find(key)).isEmpty();
    assertThat(store.dependencies().acceptedParents(key)).contains(List.of(parent));
    assertThat(attachment).doesNotExist();
    final TicketFiles files = new TicketFiles(store.checkout());
    final Path relative = files.privateTickets().resolve(key.value()).relativize(attachment);
    assertThat(files.yoloArchive(key).resolve(relative)).exists();
    assertThat(workspace).isDirectory();
    assertThat(output).hasContent("A,B");
  }

  private MockHttpServletRequestBuilder review(TicketId key, String decision) {
    final TicketDbo ticket = store.tickets().find(key).orElseThrow();
    assertThat(ticket.ticketSubState()).contains(TicketStatus.RUNNING.substate().YOLO_PLAN);
    final TicketPromptRequestDbo request = store.prompts().create(key, PromptType.YOLO_PLAN,
        ticket.suggestedDesignEngine(), "Plan", Optional.empty());
    final String reply = """
        {"outcome":"planned","operations":"Read","resources":"Table",
          "effects":"None","verification":"Check rows"}
        """;
    final String text = new PromptReply.YoloPlan("planned", "Read", "Table", "None",
        "Check rows").review();
    store.promptResponses().record(new TicketPromptResponseDbo(key, request.id(), true, reply,
        request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final TicketInputDbo round =
        store.input().reviewYolo(key, ticket.version(), text, request.id());
    return ticketPost(tickets + "/" + key + "/yolo/review").param("decision", decision)
        .param("version", Long.toString(round.ticketVersion()))
        .param("round", round.id().toString())
        .param("digest", MaintenanceApproval.digest(text));
  }

  private MockHttpServletRequestBuilder save(String value) {
    return post(base + "/settings").session(session).param("section", "DEFAULTS")
        .param("settingsToken", value).param("yoloSettings", "true").param("yoloEnabled", "true");
  }

  private MockHttpServletRequestBuilder prompt(String path) {
    return post(path).session(session).param("type", "YOLO_EXECUTE").param("settingsToken", token)
        .param("choice", "SAVE").param("revision", "stale").param("text", "Updated");
  }

  private MockHttpServletRequestBuilder ready(TicketId key, boolean plan) {
    return ticketPost(tickets + "/" + key + "/yolo/ready")
        .param("version", Long.toString(store.metadata(key).version()))
        .param("planning", Boolean.toString(plan));
  }

  private MockHttpServletRequestBuilder ticketPost(String url) {
    return post(url).session(session).param("ticketToken", token);
  }

  private MockHttpServletRequestBuilder register() {
    return multipart(tickets)
        .file(new MockMultipartFile("attachments", "rows.csv", "text/csv", new byte[]{1}))
        .session(session).param("ticketToken", token).param("priority", "HIGH")
        .param("ticketType", "YOLO").param("title", "Export").param("goals", "Check rows")
        .param("ready", "true").param("skipDesign", "true");
  }

  private TicketId register(MockMvc mvc, String... dependencies) throws Exception {
    final MockHttpServletRequestBuilder form = register().with(operator());
    if (dependencies.length > 0) {
      form.param("dependsOn", dependencies);
    }
    final MvcResult result = mvc.perform(form)
        .andExpect(status().is3xxRedirection()).andReturn();
    final TicketId key = new TicketId((String) result.getFlashMap().get("registeredTicketId"));
    assertThat(store.metadata(key).status()).isEqualTo(TicketStatus.TODO);
    assertThat(store.metadata(key).ready()).isFalse();
    assertThat(store.metadata(key).skipDesign()).isFalse();
    return key;
  }

  private RequestPostProcessor operator() {
    return request -> {
      request.setRemoteAddr("192.0.2.10");
      request.setSecure(true);
      request.setAttribute(CERTIFICATE, new X509Certificate[]{client});
      return request;
    };
  }
}
