package org.tubalabs.canai.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.BoardConnectionFieldException;
import org.tubalabs.canai.app.board.registration.BoardConnectionFieldException.Field;
import org.tubalabs.canai.app.board.registration.BoardConnectionInput;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitCloneUrl;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubRepositoryAccessException;
import org.tubalabs.canai.tools.ProgressReporter;

@Controller
@RequiredArgsConstructor
@Slf4j
class BoardConnectionController {
  private final BoardBaseService boards;
  private final StartupChecks startup;
  private final BoardProjectTrust trust;
  private final GitHubApp githubApp;
  private final ObjectMapper json;

  @GetMapping("/boards/new")
  ModelAndView form(HttpSession session) {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    return form(session, new BoardForm("", ""), HttpStatus.OK);
  }

  @PostMapping(value = "/boards", params = "progress")
  void connectWithProgress(@RequestParam(defaultValue = "") String name,
      @RequestParam(defaultValue = "") String gitPath,
      @RequestParam(defaultValue = "false") boolean trustCodex,
      @RequestParam(defaultValue = "") String connectionToken,
      HttpSession session, HttpServletRequest request, HttpServletResponse response) {
    FormToken.require(session, connectionToken, "Reopen the Add board form.");
    final String context = request.getContextPath();
    final OperationStream stream = new OperationStream(json,
        "Could not confirm the connection. Check the board list before trying again.");
    stream.writeProgress(response, progress -> switch (
        register(name, gitPath, trustCodex, progress)) {
      case Next next -> ResponseEntity.ok(new Next(context + next.path()));
      case Failure failure -> ResponseEntity.status(failure.status()).body(failure.streamBody());
    });
  }

  @PostMapping(value = "/boards", params = "!progress")
  ModelAndView connect(
      @RequestParam(name = "name", defaultValue = "") String name,
      @RequestParam(name = "gitPath", defaultValue = "") String gitPath,
      @RequestParam(defaultValue = "false") boolean trustCodex,
      @RequestParam(name = "connectionToken", defaultValue = "") String token,
      HttpSession session) {
    FormToken.require(session, token, "Reopen the Add board form.");
    return switch (register(name, gitPath, trustCodex, ProgressReporter.NONE)) {
      case Next next -> new ModelAndView("redirect:" + next.path());
      case Failure failure -> form(session, BoardForm.restore(name, gitPath), failure.status())
          .addObject("trustCodex", trustCodex).addObject(failure.field(), failure.message());
    };
  }

  private Outcome register(String name, String gitPath, boolean trustCodex,
      ProgressReporter progress) {
    if (!startup.ready()) {
      return new Next("/setup");
    }
    try {
      final BoardBaseDbo board = boards.connect(name, gitPath, progress);
      if (trustCodex && !trust.change(board, true)) {
        return new Failure(HttpStatus.INTERNAL_SERVER_ERROR, "error",
            "Board connected, but Codex trust could not be applied. " + BoardProjectTrust.HELP);
      }
      return new Next("/r/" + board.id() + "/setup");
    } catch (final FileAlreadyExistsException | DirectoryNotEmptyException e) {
      return new Failure(HttpStatus.CONFLICT, "nameError",
          "That name matches an existing board folder. Choose a different board name.");
    } catch (final BoardConnectionFieldException e) {
      final String fieldError = e.getField() == Field.NAME ? "nameError" : "gitPathError";
      return new Failure(HttpStatus.BAD_REQUEST, fieldError, e.getMessage());
    } catch (final IllegalArgumentException e) {
      return new Failure(HttpStatus.BAD_REQUEST, "error", e.getMessage());
    } catch (final GitHubRepositoryAccessException e) {
      return new Failure(HttpStatus.FORBIDDEN, "githubAccessError", e.getMessage());
    } catch (final GitCheckoutException | GitHubAppException e) {
      return new Failure(HttpStatus.BAD_GATEWAY, "error", e.getMessage());
    } catch (final IOException e) {
      log.error("Could not save the board connection", e);
      return new Failure(HttpStatus.INTERNAL_SERVER_ERROR, "error",
          "Could not save this board in the runtime folder.");
    }
  }

  private ModelAndView form(HttpSession session, BoardForm values, HttpStatus status) {
    final ModelAndView page = new ModelAndView("board/add", status);
    page.addObject("form", values);
    page.addObject("boardNamePattern", BoardConnectionInput.NAME_PATTERN);
    page.addObject("boardNameMaxLength", BoardConnectionInput.MAX_NAME_LENGTH);
    page.addObject("gitUrlPattern", GitCloneUrl.PATTERN);
    page.addObject("gitUrlMaxLength", GitCloneUrl.MAX_LENGTH);
    page.addObject("githubAppConfigured", githubApp.configured());
    page.addObject("connectionToken", FormToken.forSession(session));
    return page;
  }

  private record BoardForm(String name, String gitPath) {
    static BoardForm restore(String name, String gitPath) {
      // A rejected clone URL may contain embedded credentials.
      return new BoardForm(name, GitCloneUrl.isValid(gitPath) ? gitPath : "");
    }
  }

  private sealed interface Outcome {
  }

  private record Next(String path) implements Outcome {
  }

  private record Failure(HttpStatus status, String field, String message) implements Outcome {
    Object streamBody() {
      return switch (field) {
        case "nameError" -> new OperationStream.FieldFailure(message, "name");
        case "gitPathError" -> new OperationStream.FieldFailure(message, "gitPath");
        default -> message;
      };
    }
  }
}
