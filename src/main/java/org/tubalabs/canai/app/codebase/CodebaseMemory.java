package org.tubalabs.canai.app.codebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.TestingSnapshot;

@Service
@RequiredArgsConstructor
@Slf4j
public class CodebaseMemory {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final CodebaseExecutable executable;
  private final TestingSnapshot git;
  private final CodebaseRuntime runtime;
  private final Map<BoardBaseDbo, State> states = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void reset() {
    states.clear();
  }

  public void enable(BoardBaseDbo board, boolean enabled) throws IOException {
    settings.codebaseEnabled(board, enabled);
    states.remove(board);
    runtime.close(board);
  }

  public CodebaseStatus status(BoardBaseDbo board) {
    try {
      final boolean available = executable.find().isPresent();
      if (!settings.codebaseEnabled(board)) {
        return new CodebaseStatus(false, available, "", "Disabled", Optional.empty());
      }
      final String branch = settings.loadBranches(board).testingBranch().orElse("");
      final State state = states.get(board);
      if (available && !branch.isEmpty() && state != null && state.branch.equals(branch)) {
        if (state.revision.isEmpty()) {
          return new CodebaseStatus(true, true, branch, state.message, Optional.empty());
        }
        if (state.project.indexed() && state.revision.equals(
            git.tracked(boards.sourceCheckoutDirectory(board), branch))) {
          return new CodebaseStatus(true, true, branch, "Indexed", Optional.of(state.revision));
        }
      }
      final String message = !available ? "Waiting for installation"
          : branch.isEmpty() ? "Set a testing branch in General." : "Waiting for refresh";
      return new CodebaseStatus(true, available, branch, message, Optional.empty());
    } catch (final IOException | RuntimeException failure) {
      return new CodebaseStatus(false, false, "", "Check board settings and Git access.",
          Optional.empty());
    }
  }

  void refresh(BoardBaseDbo board) {
    String branch = "";
    String advice = "Check the testing branch and repository access.";
    try {
      if (!settings.codebaseEnabled(board) || executable.find().isEmpty()) {
        states.remove(board);
        runtime.close(board);
        return;
      }
      branch = settings.loadBranches(board).testingBranch().orElseThrow();
      final Path source = boards.sourceCheckoutDirectory(board);
      final String tip = git.fetch(source, boards.remote(board), branch);
      final State previous = states.get(board);
      final CodebaseProject project = executable.project(source);
      if (previous != null && previous.matches(branch, tip, project) && project.indexed()) {
        return;
      }
      final State pending = new State(branch, "", project, "Indexing");
      states.put(board, pending);
      advice = "Check disk space and permissions for the local source snapshot.";
      project.prepare();
      runtime.close(board);
      git.export(source, tip, project.snapshot());
      advice = "Check Codebase Memory " + CodebaseExecutable.VERSION
          + ", free space and private cache permissions. Close conflicting native sessions.";
      if (current(board, pending)) {
        runtime.index(board, project);
        if (current(board, pending) && tip.equals(git.tracked(source, branch))) {
          states.replace(board, pending, new State(branch, tip, project, "Indexed"));
          return;
        }
      }
      states.remove(board, pending);
    } catch (final IOException | RuntimeException failure) {
      log.warn("Codebase Memory refresh failed for {}. {}", board.id(), advice, failure);
      states.put(board, new State(branch, "", null, "Refresh failed. " + advice
          + " Canai retries automatically."));
      runtime.close(board);
    }
  }

  private boolean current(BoardBaseDbo board, State state) throws IOException {
    return states.get(board) == state && settings.codebaseEnabled(board)
        && settings.loadBranches(board).testingBranch().filter(state.branch::equals).isPresent();
  }

  private State ready(BoardBaseDbo board) throws IOException {
    final State state = states.get(board);
    if (state == null || state.revision.isEmpty() || !current(board, state)
        || executable.find().isEmpty() || !state.project.indexed()
        || !state.revision.equals(git.tracked(boards.sourceCheckoutDirectory(board),
            state.branch))) {
      throw new IOException("No current index.");
    }
    return state;
  }

  public ObjectNode query(BoardBaseDbo board, GraphQuery query) throws IOException {
    final State state = ready(board);
    final ObjectNode response = JsonNodeFactory.instance.objectNode()
        .put("branch", state.branch).put("revision", state.revision);
    if (!query.mode().equals("status")) {
      final JsonNode result = runtime.query(state.project, query);
      response.set("result", result);
    }
    if (ready(board) != state) {
      throw new IOException("Index changed.");
    }
    return response;
  }

  public JsonNode calls(BoardBaseDbo board, String revision) throws IOException {
    final State state = ready(board);
    if (!state.revision.equals(revision)) {
      throw new IOException("Wrong index revision.");
    }
    final JsonNode result = runtime.calls(state.project);
    if (ready(board) != state) {
      throw new IOException("Index changed.");
    }
    return result;
  }

  public byte[] explore(BoardBaseDbo board, String route, byte[] body) throws IOException {
    final State state = ready(board);
    final byte[] result = runtime.read(board, state.project, route, body);
    if (ready(board) != state) {
      runtime.close(board);
      throw new IOException("Index changed.");
    }
    return result;
  }

  private record State(String branch, String revision, CodebaseProject project, String message) {
    boolean matches(String name, String tip, CodebaseProject next) {
      return revision.equals(tip) && branch.equals(name) && next.equals(project);
    }
  }
}
