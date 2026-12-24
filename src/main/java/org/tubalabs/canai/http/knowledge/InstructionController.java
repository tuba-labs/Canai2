package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.InstructionSuggestions;
import org.tubalabs.canai.app.prompts.InstructionSuggestions.Draft;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;

@RestController
@RequestMapping("/r/{id}/knowledge/instructions")
@RequiredArgsConstructor
class InstructionController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;
  private final InstructionSuggestions suggestions;
  private final RestartAdmission admission;
  private final StartupChecks startup;

  @GetMapping("/lessons")
  List<Choice> lessons(@PathVariable String id) throws IOException {
    if (knowledge.disabled(page.board(id))) {
      return List.of();
    }
    return knowledge.lessonsForBoard(page.board(id)).display().stream()
        .map(item -> new Choice(item.entryId(), item.revision(), item.summary(), item.categories()))
        .toList();
  }

  @PostMapping
  ResponseEntity<?> suggest(@PathVariable String id, HttpSession session,
      @RequestHeader("X-Canai-Token") String token, @RequestBody Draft draft) throws IOException {
    FormToken.require(session, token, "Reopen the instruction editor.");
    final BoardBaseDbo board = page.board(id);
    try (final Permit permit = admission.interactive(Operation.INSTRUCTION_DRAFT, board)) {
      if (!startup.ready()) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "Board setup is incomplete.");
      }
      return ResponseEntity.ok(suggestions.suggest(board, draft));
    } catch (final InstructionSuggestions.LessonChanged e) {
      return error(HttpStatus.CONFLICT, "A selected Lesson changed. Select Lessons again.");
    } catch (final InvalidPromptReplyException e) {
      return error(HttpStatus.BAD_GATEWAY, "The AI returned an invalid suggestion. Try again.");
    } catch (final AgentException e) {
      if (e.getCause() instanceof TimeoutException) {
        return error(HttpStatus.GATEWAY_TIMEOUT, "The design engine timed out. Try again.");
      }
      return error(HttpStatus.BAD_GATEWAY,
          "Ask AI is unavailable. Check that the design engine supports text-only requests.");
    } catch (final IllegalArgumentException e) {
      return error(HttpStatus.BAD_REQUEST, "Check the selected entry and instruction prompt.");
    } catch (final IOException | UncheckedIOException e) {
      return error(HttpStatus.SERVICE_UNAVAILABLE, "Could not prepare the suggestion. Try again.");
    }
  }

  private static ResponseEntity<?> error(HttpStatus status, String message) {
    return ResponseEntity.status(status).body(Map.of("error", message));
  }

  record Choice(UUID id, UUID revision, String summary, List<String> categories) {
  }
}
