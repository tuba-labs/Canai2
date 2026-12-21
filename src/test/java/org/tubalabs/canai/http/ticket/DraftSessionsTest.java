package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

class DraftSessionsTest {
  private static final TicketId CANDIDATE = new TicketId("CA-261219-ABC234");
  private static final TicketId ACTUAL = new TicketId("CA-261219-ABC235");
  private final UUID key = UUID.randomUUID();
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  @TempDir
  Path runtime;

  @Test
  void transfersOnlyTheOwnersDraftsAndReceiptsOnceWithoutSessionCredentials() throws Exception {
    final DraftSessions original = instance();
    final DraftSessions fresh = instance();
    final HttpSession old = open(original);
    final String token = FormToken.forSession(old);
    final Cookie proof = response.getCookie("CanaiDrafts");
    final TicketRewriteDraft rewrite = TicketRewriteDrafts.open(old, "board", key, () -> CANDIDATE);
    record(rewrite, "one");
    record(rewrite, "two");
    TicketRewriteDrafts.open(old, "other", key, () -> CANDIDATE).register(items -> ACTUAL);
    final ReleaseCandidateDraft release = ReleaseCandidateDraft.open(old, "board", CANDIDATE,
        Instant.now(), "testing");
    release.register(() -> ACTUAL);
    original.save();
    original.save();
    try (final Stream<Path> files = Files.walk(runtime)) {
      for (final Path path : files.filter(Files::isRegularFile).toList()) {
        assertThat(Files.readString(path)).doesNotContain(token, proof.getValue());
      }
    }
    assertMissing(open(original, proof), release);
    assertMissing(open(fresh), release);
    final HttpSession restored = open(fresh, proof);
    assertThat(FormToken.forSession(restored)).isNotEqualTo(token);
    final TicketRewriteDraft draft = TicketRewriteDrafts.open(restored, "board", key, () -> ACTUAL);
    assertThat(draft.candidate()).isEqualTo(CANDIDATE);
    assertThat(draft.history()).isEqualTo(rewrite.history());
    assertThat(TicketRewriteDrafts.open(restored, "other", key, () -> CANDIDATE)
        .register(items -> CANDIDATE)).isEqualTo(ACTUAL);
    final ReleaseCandidateDraft recovered =
        ReleaseCandidateDraft.require(restored, "board", release.key());
    assertThat(recovered.sourceBranch()).isEqualTo("testing");
    assertThat(recovered.suggestedTag()).isEqualTo(release.suggestedTag());
    assertThat(recovered.register(() -> CANDIDATE)).isEqualTo(ACTUAL);
    assertMissing(open(fresh, proof), release);
  }

  @Test
  void expiredHandoffIsDiscarded() throws Exception {
    final DraftSessions original = instance();
    final ReleaseCandidateDraft release = ReleaseCandidateDraft.open(open(original), "board",
        CANDIDATE, Instant.now(), "testing");
    original.save();
    final Path path;
    try (final Stream<Path> paths = Files.list(runtime.resolve("restart-drafts"))) {
      path = paths.findFirst().orElseThrow();
    }
    Files.setLastModifiedTime(path, FileTime.from(Instant.EPOCH));
    assertMissing(open(instance(), response.getCookie("CanaiDrafts")), release);
    assertThat(path).doesNotExist();
  }

  private void assertMissing(HttpSession session, ReleaseCandidateDraft draft) {
    assertThatThrownBy(() -> ReleaseCandidateDraft.require(session, "board", draft.key()))
        .isInstanceOf(ResponseStatusException.class);
  }

  private DraftSessions instance() {
    final DraftHandoff handoff = new DraftHandoff(new CanaiRuntimeDirectory("", runtime.toString()),
        new RestartDraftStore(new ObjectMapper().findAndRegisterModules()), new RestartAdmission());
    handoff.expire();
    return new DraftSessions(handoff);
  }

  private HttpSession open(DraftSessions sessions, Cookie... cookies) throws IOException {
    final MockHttpServletRequest request = new MockHttpServletRequest();
    request.setCookies(cookies);
    sessions.preHandle(request, response, this);
    return request.getSession();
  }

  private static void record(TicketRewriteDraft draft, String text) {
    final TicketPromptRequestDbo request = draft.begin(
        new RenderedPrompt(PromptType.TICKET_REWRITE, text, null),
        new EngineChoice("fixture", null, null));
    draft.finish(new TicketPromptResponseDbo(CANDIDATE, request.id(), true, text,
        OffsetDateTime.now(ZoneOffset.UTC), Optional.empty(), Optional.empty(), Optional.empty()));
  }
}
