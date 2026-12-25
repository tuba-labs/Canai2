package org.tubalabs.canai.http.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitSkills;
import org.tubalabs.canai.integration.git.GitSkills.Change;
import org.tubalabs.canai.integration.git.GitSkills.Publication;
import org.tubalabs.canai.integration.git.GitSkills.Snapshot;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
class SkillControllerTest {
  private static final String URL = "/r/team/knowledge/skills";
  private static final String BASE = "a".repeat(40);
  private static final String TEXT = "---\nname: settings-ui\ndescription: When editing\n---\nGo";
  @TempDir
  static Path runtime;
  @MockitoBean
  GitSkills git;
  @MockitoBean
  GitCheckout checkout;
  @MockitoBean
  StartupChecks startup;
  private final MockHttpSession session = new MockHttpSession();
  private final String token = FormToken.forSession(session);
  @Autowired
  BoardSettingsManager settings;
  @Autowired
  BoardBaseService boards;

  private void branch(String name) throws IOException {
    settings.saveBoardSettings(boards.find("team").orElseThrow(),
        BoardSettingsDbo.builder().testingBranch(Optional.of(name)).build());
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @BeforeEach
  void setup() throws IOException {
    when(startup.ready()).thenReturn(true);
    final Path board = Files.createDirectories(runtime.resolve("boards/team"));
    Files.createDirectories(board.resolve("board"));
    Files.writeString(board.resolve("settings.yml"), "id: team\nname: Team\ngitPath: fixture\n");
    Files.createDirectories(board.resolve("checkout"));
    branch("test");
    when(git.read(any())).thenReturn(new Snapshot(BASE, Set.of("ui-design"),
        Map.of("ui-design", TEXT), List.of()));
  }

  @Test
  void opensFromKnowledgeAndUsesOneFormForEmptyAndPopulatedLibraries(@Autowired MockMvc mvc)
      throws Exception {
    mvc.perform(get("/r/team/knowledge")).andExpect(status().isOk())
        .andExpect(content().string(containsString(URL)));
    mvc.perform(get(URL).param("refresh", "true")).andExpect(status().isOk())
        .andExpect(content().string(containsString("settings-ui")))
        .andExpect(content().string(containsString(">Refresh</button>")))
        .andExpect(content().string(containsString("refresh=true&amp;directory=ui-design")))
        .andExpect(content().string(containsString(".agents/skills/ui-design/SKILL.md")))
        .andExpect(content().string(containsString("Ask AI")))
        .andExpect(result -> assertThat(result.getResponse().getContentAsString())
            .containsOnlyOnce(">Review changes</button>")
            .containsOnlyOnce(">Confirm save</button>")
            .containsSubsequence("id=\"skill-editor\"", "name=\"instructions\"", "Review changes",
                "id=\"skill-review\"", "data-before", "data-after", "Cancel", "Confirm save"));
    mvc.perform(get(URL).param("directory", "../private")).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("existing repository skill")));
    when(git.read(any())).thenReturn(new Snapshot(BASE, Set.of(), Map.of(), List.of()));
    mvc.perform(get(URL)).andExpect(content().string(containsString("settings-ui")));
    verify(git).read(any());
    mvc.perform(get(URL).param("refresh", "true").param("directory", "ui-design"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("no longer available")))
        .andExpect(content().string(containsString("No editable skills yet")));
    mvc.perform(get(URL).param("create", "true")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Ask AI")))
        .andExpect(content().string(containsString("id=\"skill-editor\"")));
    verify(git, times(2)).read(any());
    verify(git, never()).publish(any(), any(), any());
  }

  @Test
  void reviewUsesTheCurrentBranchTipEvenWithAWarmCache(@Autowired MockMvc mvc) throws Exception {
    mvc.perform(get(URL).param("refresh", "true")).andExpect(status().isOk());
    when(git.read(any())).thenReturn(new Snapshot("b".repeat(40), Set.of("ui-design"),
        Map.of("ui-design", TEXT + " updated"), List.of()));
    mvc.perform(review("test", BASE).param("directory", "ui-design"))
        .andExpect(status().isConflict());
    mvc.perform(get(URL)).andExpect(content().string(containsString("Go updated")));
    verify(git, times(2)).read(any());
  }

  @Test
  void bindsConfirmationToSessionAndExactPreviewOnce(@Autowired MockMvc mvc) throws Exception {
    final String key = preview(mvc);
    verify(git, never()).publish(any(), any(), any());
    final MockHttpSession other = new MockHttpSession();
    mvc.perform(post(URL + "/confirm").session(other).param("confirmation", key)
        .param("token", FormToken.forSession(other))).andExpect(status().isBadRequest());
    mvc.perform(post(URL + "/confirm").session(session).param("confirmation", key)
        .param("token", "wrong")).andExpect(status().isForbidden());
    final Change change = new Change(BASE, "ui-design", TEXT, TEXT + "\nTest");
    when(git.publish(any(), eq(change), any())).thenReturn(new Publication("b".repeat(40), true));
    mvc.perform(confirm(key).param("instructions", "different"))
        .andExpect(redirectedUrl(URL + "?directory=ui-design"));
    when(git.read(any())).thenReturn(new Snapshot("b".repeat(40), Set.of("ui-design"),
        Map.of("ui-design", change.after()), List.of()));
    mvc.perform(get(URL).param("directory", "ui-design")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Go\nTest")));
    mvc.perform(get(URL)).andExpect(content().string(containsString("b".repeat(40))));
    verify(git, times(2)).read(any());
    mvc.perform(confirm(key)).andExpect(status().isBadRequest());
    verify(git).publish(any(), eq(change), any());
  }

  @Test
  void rejectsChangedBranchOrRevisionAndInvalidDrafts(@Autowired MockMvc mvc) throws Exception {
    final String key = preview(mvc);
    branch("other");
    mvc.perform(confirm(key)).andExpect(status().isConflict())
        .andExpect(content().string(containsString("testing branch changed")));
    mvc.perform(review("other", "stale")).andExpect(status().isConflict());
    mvc.perform(review("other", BASE).param("directory", "../other"))
        .andExpect(status().isBadRequest());
    mvc.perform(review("other", BASE)).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"skillName\"")))
        .andExpect(content().string(containsString("already exists")));
    verify(git, never()).publish(any(), any(), any());
  }

  private String preview(MockMvc mvc) throws Exception {
    final String response = mvc.perform(review("test", BASE).param("directory", "ui-design"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.branch").value("test"))
        .andExpect(jsonPath("$.path").value(".agents/skills/ui-design/SKILL.md"))
        .andExpect(jsonPath("$.before").value(TEXT)).andExpect(jsonPath("$.after")
            .value(TEXT + "\nTest")).andReturn().getResponse().getContentAsString();
    final String key = new ObjectMapper().readTree(response).get("key").asText();
    assertThat(key).isNotBlank();
    return key;
  }

  private MockHttpServletRequestBuilder review(String branch, String revision) {
    return post(URL + "/review").session(session).param("token", token)
        .param("branch", branch).param("revision", revision)
        .param("skillName", "settings-ui").param("description", "When editing")
        .param("instructions", "Go\r\nTest");
  }

  private MockHttpServletRequestBuilder confirm(String key) {
    return post(URL + "/confirm").session(session).param("token", token)
        .param("confirmation", key);
  }
}
